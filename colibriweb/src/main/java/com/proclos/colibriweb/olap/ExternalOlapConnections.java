/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.colibriweb.olap;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IOLAPConnection;

/**
 * The open connections of KJUB to external OLAP servers (ETL types such as {@code Palo} and {@code OlapXmla}, plan
 * {@code olap-connector-spi.md} step 10): one ETL connection component per KJUB connection and configuration, shared
 * by every user and page, since the credentials belong to the connection. The installation's own engine ({@code Olap})
 * is not held here: its connection is shared by {@code ConnectionManager}.
 *
 * <p><b>Lifecycle</b>: created on first use ({@link #get}); pages hold leases ({@link #acquire}, {@link #release}) while
 * they show something of the connection. {@link #sweep()} closes a connection that no page holds and that has not been
 * used for {@code colibri.olap.external.idle-close} seconds (default {@value #DEFAULT_IDLE_SECONDS}), and one whose
 * configuration has changed once no page holds it. So moving between Views, or reopening one, doesn't reconnect.
 */
public final class ExternalOlapConnections {

	private static final Logger log = LogManager.getLogger(ExternalOlapConnections.class);

	static final long DEFAULT_IDLE_SECONDS = 120;
	static final String IDLE_PROPERTY = "colibri.olap.external.idle-close";

	private static final ExternalOlapConnections INSTANCE = new ExternalOlapConnections(System::currentTimeMillis);

	/** A KJUB connection in one configuration: its entity id and its XML. */
	public record Key(Long id, String xml) {
	}

	/** Creates the ETL connection component of a key (a KJUB connection's {@code createEtlOlapConnection}). */
	@FunctionalInterface
	public interface Factory {
		IOLAPConnection create() throws ComponentRuntimeException;
	}

	private static final class Entry {
		final IOLAPConnection connection;
		/** Order of creation: of two configurations of one connection, the later one is current. */
		final long sequence;
		final Set<Object> holders = new HashSet<>();
		long lastUsed;

		Entry(IOLAPConnection connection, long sequence, long now) {
			this.connection = connection;
			this.sequence = sequence;
			this.lastUsed = now;
		}
	}

	private final Map<Key, Entry> entries = new HashMap<>();
	private long sequence;
	private final LongSupplier clock;

	ExternalOlapConnections(LongSupplier clock) {
		this.clock = clock;
	}

	public static ExternalOlapConnections getInstance() {
		return INSTANCE;
	}

	/** The connection component of the key, created by {@code factory} on first use; each call counts as use. */
	public IOLAPConnection get(Key key, Factory factory) throws ComponentRuntimeException {
		synchronized (this) {
			Entry e = entries.get(key);
			if (e != null) {
				e.lastUsed = clock.getAsLong();
				return e.connection;
			}
		}
		IOLAPConnection created = factory.create(); // outside the lock: building the component reads the project
		synchronized (this) {
			Entry e = entries.get(key);
			if (e != null) { // created meanwhile by another thread
				e.lastUsed = clock.getAsLong();
				closeQuietly(created);
				return e.connection;
			}
			entries.put(key, new Entry(created, ++sequence, clock.getAsLong()));
			return created;
		}
	}

	/** {@code holder} (a page) keeps the key's connection open until it releases it. Does nothing for an unknown key. */
	public synchronized void acquire(Key key, Object holder) {
		Entry e = entries.get(key);
		if (e != null) {
			e.holders.add(holder);
			e.lastUsed = clock.getAsLong();
		}
	}

	/** Returns every lease of {@code holder}; the connections close later, once idle ({@link #sweep()}). */
	public synchronized void release(Object holder) {
		long now = clock.getAsLong();
		for (Entry e : entries.values()) {
			if (e.holders.remove(holder)) {
				e.lastUsed = now;
			}
		}
	}

	/**
	 * Closes the connections no page holds that are idle longer than the setting, or whose KJUB connection has a newer
	 * configuration in use. Run every minute.
	 */
	public void sweep() {
		long now = clock.getAsLong();
		long idle = idleMillis();
		List<IOLAPConnection> toClose = new ArrayList<>();
		synchronized (this) {
			Map<Long, Long> newest = new HashMap<>();
			for (Map.Entry<Key, Entry> e : entries.entrySet()) {
				newest.merge(e.getKey().id(), e.getValue().sequence, Math::max);
			}
			for (Iterator<Map.Entry<Key, Entry>> it = entries.entrySet().iterator(); it.hasNext();) {
				Map.Entry<Key, Entry> e = it.next();
				Entry entry = e.getValue();
				if (!entry.holders.isEmpty()) {
					continue;
				}
				boolean superseded = entry.sequence < newest.get(e.getKey().id());
				if (superseded || now - entry.lastUsed >= idle) {
					toClose.add(entry.connection);
					it.remove();
				}
			}
		}
		toClose.forEach(ExternalOlapConnections::closeQuietly);
	}

	/** Closes every connection (the application stops). */
	public void closeAll() {
		List<IOLAPConnection> toClose;
		synchronized (this) {
			toClose = entries.values().stream().map(e -> e.connection).toList();
			entries.clear();
		}
		toClose.forEach(ExternalOlapConnections::closeQuietly);
	}

	/** Open entries (for tests and the system page). */
	public synchronized int size() {
		return entries.size();
	}

	/** Leases of the key's connection (for tests). */
	synchronized int holders(Key key) {
		Entry e = entries.get(key);
		return e == null ? 0 : e.holders.size();
	}

	private long idleMillis() {
		try {
			String value = Settings.getInstance().getExternalProperties().getProperty(IDLE_PROPERTY, String.valueOf(DEFAULT_IDLE_SECONDS));
			return Long.parseLong(Objects.requireNonNull(value).trim()) * 1000L;
		} catch (RuntimeException e) {
			return DEFAULT_IDLE_SECONDS * 1000L;
		}
	}

	private static void closeQuietly(IOLAPConnection c) {
		try {
			c.keep(false);
			c.close();
		} catch (RuntimeException e) {
			log.warn("Closing an external OLAP connection failed: " + Errors.describe(e), Errors.internal(e));
		}
	}
}
