package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.client.ClientOlapService.Child;
import com.proclos.colibriweb.rest.client.ClientOlapService.ElementItem;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/** The pure parts of the reads without a View: search text, top elements, the description of a cube. */
class CubeReadsTest {

	@Test
	void searchIgnoresCaseAndKindsOfSpace() {
		assertEquals("holiday on ice 2027", CubeReads.normalize("  Holiday on   Ice 2027 "));
		assertTrue(CubeReads.normalize("Holiday on Ice 2027 - Buskarte").contains(CubeReads.normalize("holiday ON ice")));
		assertEquals("", CubeReads.normalize(null));
	}

	@Test
	void topsIgnoreKjubsDynamicParents() {
		// Alle Produkte is a top although the dynamic element *Products*All lists it as a child; *Abos itself is no top
		ElementItem all = item(1, "Alle Produkte", List.of(9L));
		ElementItem abo = item(2, "Abo", List.of(1L, 8L));
		ElementItem dynAbos = item(8, "*Abos", List.of());
		ElementItem dynAll = item(9, "*Products*All", List.of());
		assertEquals(List.of("Alle Produkte"), ElementRanking.tops(List.of(all, abo, dynAbos, dynAll)));
	}

	@Test
	void severalTopsAreAllReturned() {
		assertEquals(List.of("Rechnungssaldo", "SaldoCorona"),
				ElementRanking.tops(List.of(item(1, "Rechnungssaldo", List.of()), item(2, "SaldoCorona", List.of()), item(3, "Rechnung", List.of(1L, 2L)))));
	}

	@Test
	void suggestedTotalOnlyWhenOneTopClearlyCoversMost() {
		// Producer-like: one top over all bases, other tops over a few of them
		ElementItem all = withChildren(1, "Alle Producer", List.of(), List.of(3L, 4L, 5L));
		ElementItem part = withChildren(2, "Gruppe", List.of(), List.of(3L));
		ElementItem a = item(3, "a", List.of(1L, 2L));
		ElementItem b = item(4, "b", List.of(1L));
		ElementItem c = item(5, "c", List.of(1L));
		List<ElementItem> items = List.of(all, part, a, b, c);
		java.util.Map<Long, ElementItem> byId = new java.util.HashMap<>();
		items.forEach(e -> byId.put(e.id(), e));
		assertEquals("Alle Producer", CubeProfile.suggestedTotal(items, byId));
		// Rechnungen-like: two alternative totals over the same bases: no suggestion
		ElementItem t1 = withChildren(1, "Saldo", List.of(), List.of(3L, 4L));
		ElementItem t2 = withChildren(2, "Summe", List.of(), List.of(3L, 4L));
		List<ElementItem> alt = List.of(t1, t2, item(3, "x", List.of(1L, 2L)), item(4, "y", List.of(1L, 2L)));
		java.util.Map<Long, ElementItem> altById = new java.util.HashMap<>();
		alt.forEach(e -> altById.put(e.id(), e));
		assertEquals(null, CubeProfile.suggestedTotal(alt, altById));
	}

	@Test
	void dataUpToIsTheLastDateWithAValue() {
		// Alle Jahre > 2025, 2026 > 11.2026 > 25.11., 26.11., 27.11. (27.11. empty, 2026's December empty)
		ElementItem all = withChildren(1, "Alle Jahre", List.of(), List.of(2L, 3L));
		ElementItem y25 = withChildren(2, "2025", List.of(1L), List.of());
		ElementItem y26 = withChildren(3, "2026", List.of(1L), List.of(4L, 5L));
		ElementItem m11 = withChildren(4, "11.2026", List.of(3L), List.of(6L, 7L, 8L));
		ElementItem m12 = withChildren(5, "12.2026", List.of(3L), List.of());
		List<ElementItem> dates = List.of(all, y25, y26, m11, m12, item(6, "25.11.2026", List.of(4L)), item(7, "26.11.2026", List.of(4L)),
				item(8, "27.11.2026", List.of(4L)));
		java.util.Map<Long, ElementItem> byId = new java.util.HashMap<>();
		dates.forEach(e -> byId.put(e.id(), e));
		java.util.Set<String> filled = java.util.Set.of("Alle Jahre", "2025", "2026", "11.2026", "25.11.2026", "26.11.2026");
		CubeProfile.Cells cells = paths -> paths.stream().map(p -> (Object) (filled.contains(p.get(0)) && "Anzahl".equals(p.get(1)) ? 5.0 : null)).toList();
		List<CubeProfile.Shape> shapes = List.of(new CubeProfile.Shape("Datum", DimensionMetadataUtil.DimensionTypes.TIME, "Alle Jahre", dates, byId),
				new CubeProfile.Shape("Kennzahlen", DimensionMetadataUtil.DimensionTypes.MEASURE, "Anzahl", List.of(), java.util.Map.of()));
		assertTrue(CubeProfile.dataUpTo(shapes, cells).startsWith("Data up to: Datum 26.11.2026 (the latest date with a value of Anzahl"));
		// a dimension without a clear total: no line, rather than a guess
		List<CubeProfile.Shape> unclear = List.of(shapes.get(0), new CubeProfile.Shape("Rechnungen", DimensionMetadataUtil.DimensionTypes.NORMAL, null,
				List.of(), java.util.Map.of()));
		assertEquals(null, CubeProfile.dataUpTo(unclear, cells));
	}

	@Test
	void localDynamicsGroupElementsWithTheSameOwners() {
		Map<String, Map<String, SortedSet<String>>> owners = new TreeMap<>();
		Map<String, SortedSet<String>> customers = new TreeMap<>();
		for (String name : List.of("·David", "·Garrett")) {
			customers.put(name, new TreeSet<>(List.of("View HR", "dashboard #SB6 HR")));
		}
		customers.put("·Core", new TreeSet<>(List.of("View HR")));
		owners.put("Customers", customers);
		assertEquals(List.of("- ·Core: View HR", "- ·David, ·Garrett: View HR, dashboard #SB6 HR"),
				CubeProfile.localDynamicLines(owners).get("Customers"));
	}

	private static ElementItem item(long id, String name, List<Long> parents) {
		return new ElementItem(id, name, "ELEMENT_NUMERIC", 0, 0, parents, List.<Child>of());
	}

	private static ElementItem withChildren(long id, String name, List<Long> parents, List<Long> children) {
		return new ElementItem(id, name, "ELEMENT_CONSOLIDATED", 0, 1, parents, children.stream().map(ch -> new Child(ch, 1.0)).toList());
	}
}
