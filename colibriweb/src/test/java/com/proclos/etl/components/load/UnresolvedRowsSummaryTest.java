package com.proclos.etl.components.load;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.config.load.CubeConfigurator.DefaultType;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.TypeConversionUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * A cube load leaves out rows whose value is not an element of its dimension. The log names each value only once per
 * execution (DuplicateMessageFilter), so before 2026-12-22 nobody could tell how many rows were lost (13 codes
 * every night, no count). Now each dimension counts the rows per value and the load writes one summary.
 */
class UnresolvedRowsSummaryTest {

	private static IElement element(String name) {
		return (IElement) Proxy.newProxyInstance(UnresolvedRowsSummaryTest.class.getClassLoader(), new Class<?>[] { IElement.class },
				(p, m, a) -> m.getName().equals("getName") || m.getName().equals("toString") ? name : null);
	}

	/** A dimension that has the given elements and no others. */
	private static IDimension dimension(String name, Set<String> elements) {
		return (IDimension) Proxy.newProxyInstance(UnresolvedRowsSummaryTest.class.getClassLoader(), new Class<?>[] { IDimension.class },
				(p, m, a) -> switch (m.getName()) {
				case "getName" -> name;
				case "getElementByName" -> elements.contains(a[0]) ? element((String) a[0]) : null;
				default -> null;
				});
	}

	/** A dimension node of a load without a default element (the WARNING default), fed with the given values. */
	private static DimensionNode node(String name, Set<String> elements, String... values) {
		DimensionNode node = new DimensionNode(name, 0, dimension(name, elements), DefaultType.WARNING, null, null,
				LogManager.getLogger(UnresolvedRowsSummaryTest.class));
		Column input = new Column(name);
		node.setInput(input);
		for (String v : values) {
			input.setValue(v);
			CubeLoad.getCoordinateElements(row(node));
		}
		return node;
	}

	private static Row row(DimensionNode node) {
		Row row = new Row();
		row.addColumn(node);
		return row;
	}

	/** The drillthrough table resolves the same value again while it writes the row: the NIGHTLY of 2026-12-24 logged three times the rows. */
	@Test
	void aRowIsCountedOnceWithADrillthroughTable() throws Exception {
		DimensionNode affiliate = node("Affiliate", Set.of("36037"));
		affiliate.setValueType(String.class);
		Column input = new Column("Affiliate");
		affiliate.setInput(input);
		for (String v : List.of("wtClub", "36037", "wtClub")) {
			input.setValue(v);
			TypeConversionUtil.convert(affiliate); // what the drillthrough persistence does with each column
			CubeLoad.getCoordinateElements(row(affiliate));
		}
		assertEquals(Map.of("wtClub", 2L), affiliate.getUnresolved());
	}

	@Test
	void eachUnknownValueIsCountedPerRow() {
		DimensionNode affiliate = node("Affiliate", Set.of("36037", "wtAktion"), "36037", "wtClub", "wtClub", "wtAktion", "Club", "wtClub", "");
		assertEquals(Map.of("wtClub", 3L, "Club", 1L, "", 1L), affiliate.getUnresolved());
	}

	@Test
	void aKnownValueResolvesAndIsNotCounted() {
		DimensionNode affiliate = node("Affiliate", Set.of("36037"));
		Column input = new Column("Affiliate");
		affiliate.setInput(input);
		input.setValue("36037");
		assertNotNull(affiliate.getValue());
		input.setValue("wtClub");
		assertNull(CubeLoad.getCoordinateElements(row(affiliate)));
		assertEquals(Map.of("wtClub", 1L), affiliate.getUnresolved());
	}

	@Test
	void theSummaryNamesRowsAndValuesTheMostFrequentFirst() {
		DimensionNode affiliate = node("Affiliate", Set.of("36037"), "wtClub", "wtClub", "Club", "wtClub", "", "36037");
		DimensionNode voucher = node("Gutscheine", Set.of("1"), "96");
		String summary = CubeLoad.unresolvedSummary("Affiliate", 5, 6, List.of(affiliate, voucher));
		assertEquals("Rows not written to Cube Affiliate: 5 of 6, their element is not in the dimension."
				+ " Dimension Affiliate (5 rows, 3 values): wtClub 3, (empty) 1, Club 1."
				+ " Dimension Gutscheine (1 row, 1 value): 96 1.", summary);
	}

	@Test
	void theSummaryNamesAtMostTwentyValuesPerDimension() {
		String[] values = new String[25];
		for (int i = 0; i < values.length; i++) {
			values[i] = "code" + (100 + i);
		}
		DimensionNode affiliate = node("Affiliate", Set.of(), values);
		String summary = CubeLoad.unresolvedSummary("Affiliate", 25, 25, List.of(affiliate));
		assertTrue(summary.endsWith(", … (5 more)."), summary);
		assertTrue(summary.contains("(25 rows, 25 values): code100 1, "), summary);
	}
}
