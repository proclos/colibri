package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The URL templates of the external OLAP connections' registrations (component.xml). */
class OLAPDriverConnectionTest {

	@Test
	void paloHostAndPort() {
		assertEquals("//olap.example:7777", OLAPDriverConnection.endpoint("//${host}${:port}", "olap.example", "7777", "Sales", false));
		assertEquals("//olap.example", OLAPDriverConnection.endpoint("//${host}${:port}", "olap.example", null, "Sales", false),
				"the driver's default port then");
	}

	@Test
	void jedoxXmlaBuildsItsUrlUnlessTheHostIsOne() {
		String template = "http://${host}${:port}/xmla";
		assertEquals("http://jedox:7775/xmla", OLAPDriverConnection.endpoint(template, "jedox", "7775", "Demo", false));
		assertEquals("https://jedox.example/xmla", OLAPDriverConnection.endpoint(template, "https://jedox.example/xmla", "7775", "Demo", false));
	}

	@Test
	void lucanetPutsTheDatabaseIntoTheUrlAndFollowsSsl() {
		String template = "${scheme}://${host}${:port}/xmla/database=${database}";
		assertEquals("https://luca:8080/xmla/database=Group", OLAPDriverConnection.endpoint(template, "luca", "8080", "Group", false));
		assertEquals("http://luca/xmla/database=Group", OLAPDriverConnection.endpoint(template, "luca", " ", "Group", true));
	}

	@Test
	void olapXmlaTakesTheHostAsTheEndpoint() {
		assertEquals("http://localhost:8080/emondrian/xmla",
				OLAPDriverConnection.endpoint("${host}", "http://localhost:8080/emondrian/xmla", null, null, false));
	}
}
