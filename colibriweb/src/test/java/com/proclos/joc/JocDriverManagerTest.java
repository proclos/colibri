package com.proclos.joc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Map;

import org.junit.jupiter.api.Test;


/** The JOC driver SPI: URLs, properties, registration and lookup. Discovery is covered by the flux driver's test. */
class JocDriverManagerTest {

	private static IConnection dummyConnection() {
		return (IConnection) Proxy.newProxyInstance(IConnection.class.getClassLoader(), new Class<?>[] { IConnection.class }, 
				(p, m, a) -> switch (m.getName()) {
					case "equals" -> p == a[0];
					case "hashCode" -> System.identityHashCode(p);
					default -> null;
				});
	}

	private record TestDriver(String name, IConnection connection) implements JocDriver {
		@Override
		public IConnection connect(String url, JocConnectionProperties properties) {
			return connection;
		}
	}

	@Test
	void urlParts() {
		assertEquals("flux", JocUrl.driverName("joc:flux:"));
		assertEquals("", JocUrl.rest("joc:flux:"));
		assertEquals("palo", JocUrl.driverName("joc:palo://host:7777"));
		assertEquals("//host:7777", JocUrl.rest("joc:palo://host:7777"));
		assertEquals("flux", JocUrl.driverName("joc:flux"));
		assertNull(JocUrl.driverName("jdbc:postgresql://x"));
		assertNull(JocUrl.driverName("joc:"));
		assertEquals("joc:flux:", JocUrl.of("flux"));
		assertEquals("joc:palo://h:1", JocUrl.of("palo", "//h:1"));
	}

	@Test
	void propertiesAreImmutableAndHideThePassword() {
		JocConnectionProperties p = JocConnectionProperties.of(Map.of(JocConnectionProperties.USER, "u"));
		JocConnectionProperties q = p.with(JocConnectionProperties.PASSWORD, "secret");
		assertNull(p.get(JocConnectionProperties.PASSWORD));
		assertEquals("secret", q.get(JocConnectionProperties.PASSWORD));
		assertTrue(!q.toString().contains("secret"));
		assertEquals("d", q.get("missing", "d"));
		assertEquals("d", q.with("blank", " ").get("blank", "d"));
		assertNull(q.with(JocConnectionProperties.USER, null).get(JocConnectionProperties.USER));
	}

	@Test
	void registeredDriverServesItsUrls() {
		IConnection connection = dummyConnection();
		JocDriver driver = new TestDriver("jocunittest", connection);
		JocDriverManager.register(driver);
		try {
			assertSame(driver, JocDriverManager.getDriver("joc:jocunittest:x"));
			assertSame(connection, JocDriverManager.getConnection("joc:jocunittest:", null));
			assertTrue(JocDriverManager.drivers().contains(driver));
		} finally {
			JocDriverManager.deregister(driver);
		}
		JocException e = assertThrows(JocException.class, () -> JocDriverManager.getDriver("joc:jocunittest:"));
		assertTrue(e.getMessage().startsWith("No OLAP driver for joc:jocunittest:"), e.getMessage());
	}

	@Test
	void laterRegistrationWins() {
		JocDriver first = new TestDriver("jocunittest", dummyConnection());
		JocDriver second = new TestDriver("jocunittest", dummyConnection());
		JocDriverManager.register(first);
		JocDriverManager.register(second);
		try {
			assertSame(second, JocDriverManager.getDriver("joc:jocunittest:"));
		} finally {
			JocDriverManager.deregister(first);
			JocDriverManager.deregister(second);
		}
	}
}
