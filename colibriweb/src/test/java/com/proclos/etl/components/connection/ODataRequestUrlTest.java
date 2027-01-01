package com.proclos.etl.components.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ODataRequestUrlTest {

	@Test
	void queryOptionsStayQueryOptions() throws Exception {
		assertEquals("https://services.example.com/odata/Products?$select=ID,Name&$top=5",
				ODataConnection.requestUrl("https://services.example.com/odata/", "Products?$select=ID,Name&$top=5"));
	}

	@Test
	void spacesAreQuoted() throws Exception {
		assertEquals("https://services.example.com/odata/Products?$filter=Discontinued%20eq%20false",
				ODataConnection.requestUrl("https://services.example.com/odata/", "Products?$filter=Discontinued eq false"));
	}

	@Test
	void aSlashBetweenServiceAndOperation() throws Exception {
		assertEquals("https://services.example.com/odata/Products",
				ODataConnection.requestUrl("https://services.example.com/odata", "Products"));
		assertEquals("https://services.example.com:8443/odata/Products('A%20B')",
				ODataConnection.requestUrl("https://services.example.com:8443/odata/", "Products('A B')"));
	}
}
