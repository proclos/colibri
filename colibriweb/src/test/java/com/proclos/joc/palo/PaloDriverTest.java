package com.proclos.joc.palo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

import com.proclos.joc.JocConnectionProperties;
import com.proclos.joc.JocDriverManager;
import com.proclos.joc.JocException;
import com.proclos.joc.IConnection;
import com.proclos.joc.IConnectionConfiguration.ConnectionType;
import com.proclos.joc.palo.PaloDriver;

/**
 * Palo as a JOC driver: discovery and the URL without a server; one unopened connection per server and user with one
 * (PALO_TEST_HOST, PALO_TEST_PORT; the client asks the server for its version when the connection is created).
 */
class PaloDriverTest {

	@Test
	void discoveryFindsThePublicDriversAndTheEmbeddedOneWhereItIsBuiltIn() {
		assertInstanceOf(PaloDriver.class, JocDriverManager.getDriver("joc:palo://localhost:7777"));
		assertEquals("joc:palo://h:1", PaloDriver.url("h", "1"));
		java.util.Set<String> names = new java.util.HashSet<>(JocDriverManager.drivers().stream().map(d -> d.name()).toList());
		// flux: the embedded engine, premium (profile flux-embedded; not in a -Dpublic build)
		names.remove("flux");
		assertEquals(java.util.Set.of("flux-http", "palo", "xmla"), names);
	}

	@Test
	void aNewUnopenedConnectionOnEveryConnectClosedByItsCaller() {
		String host = System.getenv("PALO_TEST_HOST");
		String port = System.getenv("PALO_TEST_PORT");
		assumeTrue(host != null && port != null, "no Palo server (PALO_TEST_HOST, PALO_TEST_PORT)");
		String url = PaloDriver.url(host, port);
		PaloDriver driver = new PaloDriver();
		JocConnectionProperties admin = JocConnectionProperties.empty().with(JocConnectionProperties.USER, System.getenv().getOrDefault("PALO_TEST_USER", "admin"))
				.with(JocConnectionProperties.PASSWORD, System.getenv().getOrDefault("PALO_TEST_PASSWORD", "admin"))
				.with(JocConnectionProperties.TIMEOUT, "5000");
		IConnection a = driver.connect(url, admin);
		assertFalse(a.isConnected(), "the caller opens it");
		assertEquals(ConnectionType.PALO, a.getConnectionConfiguration().getConnectionType());
		assertEquals(host, a.getConnectionConfiguration().getHost());
		assertEquals(5000, a.getConnectionConfiguration().getTimeout());
		assertNotSame(a, driver.connect(url, admin), "no pooling: the caller keeps and closes its connection");
		a.open();
		assertTrue(a.isConnected());
		a.close();
		assertFalse(a.isConnected(), "close logs out");
		assertThrows(JocException.class, () -> driver.connect("joc:palo:localhost", admin));
	}
}
