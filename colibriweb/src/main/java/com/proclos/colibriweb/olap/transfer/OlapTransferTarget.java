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

package com.proclos.colibriweb.olap.transfer;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.jboss.logging.Logger;

import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.olap.transfer.OlapTransfer.State;
import com.proclos.colibriweb.olap.transfer.TransferClient.SourceException;
import com.proclos.etl.components.scriptapi.OlapAPI;
import com.proclos.etl.core.config.Settings;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * The target side of OLAP database transfers (plan {@code olap-transfer.md}): take a copy of a source database, refresh it, detach
 * it. A copy keeps the source's name, is read-only, and has a row in {@code olaptransfer}. Transfers run one at a time on a
 * background thread; their state is in the copy's row, each change committed at once so the OLAP explorer sees it.
 * <p>
 * A copy that is read ({@link #accessed}) and whose cooldown has passed asks the source, on a thread of its own, whether a newer
 * settled version is there, and takes it in the background; the read itself never waits. The next check times are kept in
 * memory ({@link #nextCheck}, loaded from the rows once), so a read costs a map lookup.
 */
@ApplicationScoped
public class OlapTransferTarget {

	private static final Logger log = Logger.getLogger(OlapTransferTarget.class);

	@Inject
	EntityManager em;

	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "olap-transfer");
		t.setDaemon(true);
		return t;
	});

	/** Databases with a transfer requested or running. */
	private final Set<String> pending = ConcurrentHashMap.newKeySet();

	private volatile TransferClient client;

	/** A check found the source loading into the database: ask again after this, not after the full cooldown. */
	static final Duration RETRY = Duration.ofMinutes(5);

	private final ExecutorService checker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "olap-transfer-check");
		t.setDaemon(true);
		return t;
	});

	/** When each copy that is checked on access is due next; copies no longer shared are not in it. Null until loaded. */
	private volatile Map<String, Instant> nextCheck;

	/** A database of the source with what this installation has of it. */
	public record SourceDatabase(String name, boolean loaded, Long cells, String here, OlapTransfer copy) {
	}

	@PreDestroy
	void stop() {
		worker.shutdownNow();
		checker.shutdownNow();
	}

	/** The default cooldown, {@code colibri.olap.transfer.cooldown} (1 hour). */
	static Duration defaultCooldown() {
		String value = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.transfer.cooldown", "1h");
		Duration d = value == null || value.isBlank() ? null : OlapReadRegistry.parseDuration(value);
		return d == null || d.isNegative() ? Duration.ofHours(1) : d;
	}

	static Duration cooldown(OlapTransfer copy) {
		return copy.getCooldownMinutes() != null && copy.getCooldownMinutes() >= 0 ? Duration.ofMinutes(copy.getCooldownMinutes()) : defaultCooldown();
	}

	private Map<String, Instant> nextCheck() {
		Map<String, Instant> m = nextCheck;
		if (m == null) {
			synchronized (this) {
				if (nextCheck == null) {
					Map<String, Instant> loaded = new ConcurrentHashMap<>();
					for (OlapTransfer c : copies()) {
						if (checkedOnAccess(c)) {
							loaded.put(c.getDatabaseName(), due(c));
						}
					}
					nextCheck = loaded;
				}
				m = nextCheck;
			}
		}
		return m;
	}

	private static boolean checkedOnAccess(OlapTransfer c) {
		return c.getState() != State.NOT_SHARED && c.getState() != State.GONE;
	}

	private static Instant due(OlapTransfer c) {
		Instant last = c.getCheckedAt() != null ? c.getCheckedAt() : c.getTransferredAt() != null ? c.getTransferredAt() : Instant.EPOCH;
		return last.plus(cooldown(c));
	}

	private void schedule(String name, Instant when) {
		if (nextCheck != null) {
			if (when == null) {
				nextCheck.remove(name);
			} else {
				nextCheck.put(name, when);
			}
		}
	}

	/**
	 * A read of database {@code name} is starting. If it is a copy whose cooldown has passed, a check of the source starts in the
	 * background (at most one per copy at a time). Cheap: a map lookup; nothing for own databases or without a source.
	 */
	public void accessed(String name) {
		if (name == null || !isConfigured()) {
			return;
		}
		Map<String, Instant> m = nextCheck();
		Instant due = m.get(name);
		Instant now = Instant.now();
		if (due == null || now.isBefore(due) || pending.contains(name)) {
			return;
		}
		if (m.replace(name, due, now.plus(RETRY))) { // nobody else starts this check; an answer reschedules it
			checker.submit(() -> check(name));
		}
	}

	/** {@link #accessed} for the database of a cube that is read; never throws (a read must not fail over this). */
	public static void noteAccess(com.proclos.joc.ICube cube) {
		try {
			if (cube != null && cube.getDatabase() != null) {
				io.quarkus.arc.Arc.container().instance(OlapTransferTarget.class).get().accessed(cube.getDatabase().getName());
			}
		} catch (Exception e) {
			log.debugf("OLAP transfer: no check on access: %s", e.getMessage());
		}
	}

	/** Asks the source whether it has a newer settled version of the copy {@code name}, and takes it if so. */
	void check(String name) {
		TransferClient c = client();
		OlapTransfer copy = QuarkusTransaction.requiringNew().call(() -> row(name));
		if (c == null || copy == null || !checkedOnAccess(copy)) {
			schedule(name, null);
			return;
		}
		Instant now = Instant.now();
		TransferClient.Description d;
		try {
			d = c.describe(name);
		} catch (SourceException e) {
			if (e.getStatus() == 404) {
				log.infof("OLAP copy %s: %s no longer offers it (private or gone); the copy stays as it is", name, c.getSource().name());
				update(name, false, r -> {
					r.setState(State.NOT_SHARED);
					r.setError(e.getMessage());
					r.setCheckedAt(now);
				});
				schedule(name, null);
			} else {
				log.warnf("OLAP copy %s: check failed: %s", name, e.getMessage());
				update(name, false, r -> {
					r.setError(e.getMessage());
					r.setCheckedAt(now);
				});
				schedule(name, now.plus(cooldown(copy)));
			}
			return;
		}
		boolean newer = d.modified() != null && (copy.getSourceModified() == null || d.modified() > copy.getSourceModified());
		if (newer && d.settled()) {
			log.infof("OLAP copy %s: %s has a newer version (source time %s, the copy's %s): refreshing", name, c.getSource().name(), d.modified(),
					copy.getSourceModified());
			requestTransfer(name, "the check on access");
			return;
		}
		update(name, false, r -> {
			r.setCheckedAt(now);
			if (!newer) {
				r.setState(State.CURRENT);
				r.setError(null);
			}
		});
		schedule(name, now.plus(newer ? RETRY : cooldown(copy)));
	}

	/** The client for the configured source, or null when none is configured. */
	public TransferClient client() {
		TransferClient.Source source = TransferClient.Source.configured();
		if (source == null) {
			return null;
		}
		TransferClient c = client;
		if (c == null || !c.getSource().equals(source)) {
			c = new TransferClient(source);
			client = c;
		}
		return c;
	}

	/** A source is configured and this installation can take copies ({@link OlapTransferService#available()}). */
	public boolean isConfigured() {
		return TransferClient.Source.configured() != null && OlapTransferService.available();
	}

	private TransferClient requireClient() {
		TransferClient c = client();
		if (c == null) {
			throw new IllegalStateException("No transfer source is configured (colibri.olap.transfer.source.url)");
		}
		if (!OlapTransferService.available()) {
			throw new IllegalStateException(OlapTransferService.NEEDS_EMBEDDED);
		}
		return c;
	}

	/** The source's shareable databases, each with this installation's copy or own database of that name. */
	public List<SourceDatabase> sourceDatabases() {
		TransferClient.Catalog catalog = requireClient().catalog();
		Map<String, OlapTransfer> copies = copiesByName();
		IConnection connection = OlapTransferService.connection();
		List<SourceDatabase> result = new ArrayList<>();
		for (TransferClient.CatalogEntry e : catalog.databases()) {
			OlapTransfer copy = copies.get(e.name());
			String here = copy != null ? "copy" : connection.getDatabaseByName(e.name()) != null ? "own database of this name" : "not here";
			result.add(new SourceDatabase(e.name(), e.loaded(), e.cells(), here, copy));
		}
		return result;
	}

	public List<OlapTransfer> copies() {
		return QuarkusTransaction.joiningExisting().call(() -> em.createQuery("from OlapTransfer order by databaseName", OlapTransfer.class).getResultList());
	}

	private Map<String, OlapTransfer> copiesByName() {
		Map<String, OlapTransfer> result = new ConcurrentHashMap<>();
		copies().forEach(c -> result.put(c.getDatabaseName(), c));
		return result;
	}

	private OlapTransfer row(String name) {
		return em.createQuery("from OlapTransfer where databaseName = :name", OlapTransfer.class).setParameter("name", name).getResultStream().findFirst()
				.orElse(null);
	}

	/** Changes a copy's row in a transaction of its own (creating it when {@code create}); false when there is no row. */
	private boolean update(String name, boolean create, Consumer<OlapTransfer> change) {
		return QuarkusTransaction.requiringNew().call(() -> {
			OlapTransfer r = row(name);
			if (r == null) {
				if (!create) {
					return false;
				}
				r = new OlapTransfer();
				r.setDatabaseName(name);
			}
			change.accept(r);
			em.persist(r);
			return true;
		});
	}

	private void removeRow(String name) {
		QuarkusTransaction.requiringNew().run(() -> {
			OlapTransfer r = row(name);
			if (r != null) {
				em.remove(r);
			}
		});
	}

	/** Whether a transfer of the database is requested or running. */
	public boolean isPending(String name) {
		return pending.contains(name);
	}

	/**
	 * Requests a transfer of a source database (its first copy, or a refresh): it runs in the background, one at a time. An own
	 * database of the same name here is backed up first and then replaced. False when one is already requested for it.
	 */
	public boolean requestTransfer(String name, String requestedBy) {
		TransferClient c = requireClient();
		if (!pending.add(name)) {
			return false;
		}
		boolean wasCopy;
		try {
			wasCopy = QuarkusTransaction.requiringNew().call(() -> row(name) != null);
			update(name, true, r -> {
				r.setSource(c.getSource().name());
				r.setState(State.TRANSFERRING);
				r.setError(null);
			});
		} catch (RuntimeException e) {
			pending.remove(name); // not started: the next request may try again
			throw e;
		}
		log.infof("OLAP transfer of %s from %s requested by %s", name, c.getSource().name(), requestedBy);
		worker.submit(() -> {
			try {
				transfer(c, name, wasCopy);
			} finally {
				pending.remove(name);
			}
		});
		return true;
	}

	private void transfer(TransferClient c, String name, boolean wasCopy) {
		File download = null;
		try {
			TransferClient.Description description = c.describe(name);
			if (!description.settled()) {
				throw new SourceException(409, "The source is loading into " + name + " (unsaved changes); try again later");
			}
			download = Files.createTempFile("olap-transfer-", ".zip").toFile();
			TransferClient.Download d = c.download(name, download);
			String sha256 = OlapTransferService.sha256(download);
			if (d.sha256() != null && !d.sha256().equalsIgnoreCase(sha256)) {
				throw new IllegalStateException("The download of " + name + " is damaged (sha-256 " + sha256 + ", the source sent " + d.sha256() + ")");
			}
			IConnection connection = OlapTransferService.connection();
			String shared = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared");
			if (!wasCopy && connection.getDatabaseByName(name) != null) {
				File backup = OlapAPI.prepareOlapBackup(name, connection, shared);
				log.infof("OLAP transfer of %s: the own database of that name is backed up to %s before it is replaced", name, backup.getAbsolutePath());
			}
			try (InputStream in = new FileInputStream(download)) {
				OlapAPI.restoreOlapBackup(name, connection, in, shared);
			}
			IDatabase db = connection.getDatabaseByName(name);
			if (db == null) {
				throw new IllegalStateException("The restored database " + name + " is not there");
			}
			db.setReadOnly(true);
			Long modified = d.modified() != null ? d.modified() : description.modified();
			long size = download.length();
			Instant now = Instant.now();
			update(name, true, r -> {
				r.setSource(c.getSource().name());
				r.setSourceModified(modified);
				r.setTransferredAt(now);
				r.setCheckedAt(now);
				r.setSize(size);
				r.setSha256(sha256);
				r.setState(State.CURRENT);
				r.setError(null);
			});
			log.infof("OLAP transfer of %s from %s done: %d bytes, source time %s", name, c.getSource().name(), size, modified);
			QuarkusTransaction.requiringNew().run(() -> {
				OlapTransfer r = row(name);
				if (r != null) {
					schedule(name, now.plus(cooldown(r)));
				}
			});
		} catch (Exception e) {
			log.warnf("OLAP transfer of %s from %s failed: %s", name, c.getSource().name(), e.getMessage());
			if (wasCopy) {
				Instant now = Instant.now();
				update(name, false, r -> {
					r.setState(State.FAILED);
					r.setError(e.getMessage());
					r.setCheckedAt(now);
				});
				schedule(name, now.plus(defaultCooldown()));
			} else {
				// nothing was copied: an own database of that name stays what it was
				removeRow(name);
				lastFailure.put(name, e.getMessage());
			}
		} finally {
			if (download != null) {
				download.delete();
			}
		}
	}

	/** The error of the last failed first transfer per database (no row is kept for those). */
	private final Map<String, String> lastFailure = new ConcurrentHashMap<>();

	public String lastFailure(String name) {
		return lastFailure.get(name);
	}

	/** Makes a copy an own database again: writable, no more checks; its contents stay as they are. */
	public void detach(String name) {
		IDatabase db = OlapTransferService.connection().getDatabaseByName(name);
		if (db != null) {
			db.setReadOnly(false);
		}
		removeRow(name);
		schedule(name, null);
		log.infof("OLAP database %s detached from its source: an own database now", name);
	}
}
