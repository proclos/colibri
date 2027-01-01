package com.proclos.colibriweb.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;

/** Messages name entities in the UI's words (error-handling-and-messages.md step 3). */
class UiNamesTest {

	@Test
	void termsOfThePages() {
		assertEquals("Attribute", UiNames.entity(ManagedAttribute.class));
		assertEquals("Dynamic element", UiNames.entity(DynamicElement.class));
	}

	@Test
	void classNamesInWords() {
		assertEquals("Revenue system", UiNames.words("RevenueSystem"));
		assertEquals("SQL extract", UiNames.words("SQLExtract"));
		assertEquals("Project", UiNames.words("Project"));
		assertEquals("OLAP", UiNames.words("OLAP"));
	}
}
