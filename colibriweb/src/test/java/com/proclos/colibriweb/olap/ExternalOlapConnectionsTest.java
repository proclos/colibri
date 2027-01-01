package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IOLAPConnection;

/** The holder of KJUB's external OLAP connections: shared, kept while a page holds it, closed once idle or replaced. */
class ExternalOlapConnectionsTest {

	private final AtomicLong now = new AtomicLong(1_000_000);
	private final ExternalOlapConnections holder = new ExternalOlapConnections(now::get);
	private final AtomicInteger created = new AtomicInteger();
	private final AtomicInteger closed = new AtomicInteger();

	@BeforeAll
	static void defaultSettings() {
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			public String getProperty(String key) {
				return null;
			}

			public String getProperty(String key, String defaultValue) {
				return defaultValue;
			}
		});
	}

	private IOLAPConnection connection() {
		created.incrementAndGet();
		return (IOLAPConnection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { IOLAPConnection.class }, (p, m, a) -> {
			if (m.getName().equals("close")) {
				closed.incrementAndGet();
			}
			return m.getName().equals("hashCode") ? System.identityHashCode(p) : m.getName().equals("equals") ? p == a[0] : null;
		});
	}

	private void minutes(long m) {
		now.addAndGet(m * 60_000);
	}

	@Test
	void sharedAndKeptWhilePagesHoldIt() throws Exception {
		ExternalOlapConnections.Key key = new ExternalOlapConnections.Key(1L, "<connection type=\"Palo\"/>");
		IOLAPConnection a = holder.get(key, this::connection);
		assertSame(a, holder.get(key, this::connection), "one connection for every user and page");
		holder.acquire(key, "page 1");
		holder.acquire(key, "page 2");
		minutes(60);
		holder.sweep();
		assertEquals(0, closed.get(), "an open View keeps it open however long it is idle");
		holder.release("page 1");
		holder.sweep();
		assertEquals(0, closed.get());
		holder.release("page 2");
		minutes(1);
		holder.sweep();
		assertEquals(0, closed.get(), "not closed at once: the next View may need it");
		assertSame(a, holder.get(key, this::connection), "reopening a View within the idle time reuses it");
		minutes(2);
		holder.sweep();
		assertEquals(1, closed.get(), "closed after the idle time with no page left");
		assertEquals(0, holder.size());
		holder.get(key, this::connection);
		assertEquals(2, created.get(), "the next use opens a new one");
	}

	@Test
	void aChangedConfigurationReplacesTheConnectionOnceNoPageHoldsTheOldOne() throws Exception {
		ExternalOlapConnections.Key old = new ExternalOlapConnections.Key(7L, "<connection><host>a</host></connection>");
		ExternalOlapConnections.Key changed = new ExternalOlapConnections.Key(7L, "<connection><host>b</host></connection>");
		holder.get(old, this::connection);
		holder.acquire(old, "page");
		minutes(1);
		holder.get(changed, this::connection);
		holder.sweep();
		assertEquals(0, closed.get(), "the open page still uses the old configuration");
		holder.release("page");
		holder.sweep();
		assertEquals(1, closed.get(), "the old one goes without waiting for the idle time");
		assertEquals(1, holder.size());
	}

	@Test
	void closeAllAtShutdown() throws Exception {
		holder.get(new ExternalOlapConnections.Key(1L, "x"), this::connection);
		holder.get(new ExternalOlapConnections.Key(2L, "y"), this::connection);
		holder.acquire(new ExternalOlapConnections.Key(1L, "x"), "page");
		holder.closeAll();
		assertEquals(2, closed.get());
		assertEquals(0, holder.size());
		assertFalse(holder.holders(new ExternalOlapConnections.Key(1L, "x")) > 0);
		assertTrue(created.get() == 2);
	}
}
