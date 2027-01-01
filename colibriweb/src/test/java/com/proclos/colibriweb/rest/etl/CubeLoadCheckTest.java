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

package com.proclos.colibriweb.rest.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CubeLoadCheckTest {

	private static final String LOAD = """
			<load name="L_Sales" type="Cube">
			  <connection nameref="olap" />
			  <source nameref="E_Sales" />
			  <cube name="Sales" />
			</load>""";

	private static Map<String, CubeLoadCheck.Target> targets() {
		Map<String, CubeLoadCheck.Target> t = new HashMap<>();
		Map<String, Boolean> days = new LinkedHashMap<>();
		days.put("2024", true);
		days.put("15.03.2024", false);
		days.put("16.03.2024", false);
		t.put("date", new CubeLoadCheck.Target("Date", days, "TIME", List.of("15.03.2024", "16.03.2024")));
		t.put("product", new CubeLoadCheck.Target("Product", Map.of("All", true, "Bike", false, "Helmet", false), "NORMAL", List.of("Bike", "Helmet")));
		t.put("measures", new CubeLoadCheck.Target("Measures", Map.of("Units", false, "Revenue", false), "MEASURE", List.of("Units", "Revenue")));
		return t;
	}

	@Test
	void specDefaults() {
		CubeLoadSpec s = CubeLoadSpec.parse(LOAD);
		assertEquals("update", s.mode());
		assertEquals("Sales", s.cube());
		assertEquals("warning", s.defaultType());
		assertEquals("disabled", s.splash());
		assertFalse(s.drillthrough());
		assertThrows(IllegalArgumentException.class, () -> CubeLoadSpec.parse("<load name=\"x\" type=\"Dimension\"/>"));
	}

	@Test
	void cleanLoad() {
		CubeLoadCheck c = new CubeLoadCheck(CubeLoadSpec.parse(LOAD), List.of("Date", "Product", "Measures", "Value"));
		c.add(List.of("15.03.2024", "Bike", "Units", 2));
		c.add(List.of("15.03.2024", "Bike", "Units", 3));
		c.add(List.of("16.03.2024", "Helmet", "Revenue", new BigDecimal("49.90")));
		String out = c.report(targets(), new CubeLoadCheck.Cube("Sales", List.of("Date", "Product", "Measures")), true, null);
		assertTrue(out.contains("**No problems found.**"), out);
		assertTrue(out.contains("3 rows (all there are), 2 cells (1 rows share coordinates"), out);
		assertTrue(out.contains("total 54.9"), out);
	}

	@Test
	void wrongDateFormatAndConsolidated() {
		CubeLoadCheck c = new CubeLoadCheck(CubeLoadSpec.parse(LOAD), List.of("Date", "Product", "Measures", "Value"));
		c.add(List.of("2024-03-15", "Bike", "Units", 2));
		c.add(List.of("2024", "All", "Units", 2));
		String out = c.report(targets(), null, true, null);
		assertTrue(out.contains("not elements: 1 values in 1 rows: 2024-03-15 (1)"), out);
		assertTrue(out.contains("base elements look like: 15.03.2024, 16.03.2024"), out);
		assertTrue(out.contains("with splash disabled they are not written"), out);
		assertTrue(out.contains("doesn't exist: the load creates it with the dimensions [Date, Product, Measures]"), out);
	}

	@Test
	void extraColumnsNeedMappingAndDrillIds() {
		// without mapping, the extra column is taken as a dimension
		CubeLoadCheck c = new CubeLoadCheck(CubeLoadSpec.parse(LOAD), List.of("Date", "Product", "Measures", "OrderNo", "Value"));
		c.add(List.of("15.03.2024", "Bike", "Units", "A-1", 1));
		String out = c.report(targets(), null, true, null);
		assertTrue(out.contains("dimension OrderNo doesn't exist"), out);
		// with mapping and drill-through by names
		String mapped = LOAD.replace("<cube name=\"Sales\" />", """
				<cube name="Sales"><dimensions><dimension input="Date" name="Date"/><dimension input="Product" name="Product"/>\
				<dimension input="Measures" name="Measures"/></dimensions><drillthrough/></cube>""");
		c = new CubeLoadCheck(CubeLoadSpec.parse(mapped), List.of("Date", "Product", "Measures", "OrderNo", "Value"));
		c.add(List.of("15.03.2024", "Bike", "Units", "A-1", 1));
		out = c.report(targets(), null, true, null);
		assertTrue(out.contains("stored with the drill-through rows: [OrderNo]"), out);
		assertTrue(out.contains("drill-through without ids=\"true\""), out);
		// without drill-through: a candidate
		c = new CubeLoadCheck(CubeLoadSpec.parse(mapped.replace("<drillthrough/>", "")), List.of("Date", "Product", "Measures", "OrderNo", "Value"));
		c.add(List.of("15.03.2024", "Bike", "Units", "A-1", 1));
		out = c.report(targets(), null, true, null);
		assertTrue(out.contains("candidates for drill-through"), out);
	}

	@Test
	void cubeWithOtherDimensions() {
		CubeLoadCheck c = new CubeLoadCheck(CubeLoadSpec.parse(LOAD), List.of("Date", "Product", "Value"));
		c.add(List.of("15.03.2024", "Bike", 1));
		String out = c.report(targets(), new CubeLoadCheck.Cube("Sales", List.of("Date", "Product", "Measures")), true, null);
		assertTrue(out.contains("switches to mode create"), out);
	}

	@Test
	void reconcileTable() {
		Map<List<String>, BigDecimal> source = new HashMap<>();
		source.put(List.of("Units", "2024"), new BigDecimal("10"));
		source.put(List.of("Units", "2025"), new BigDecimal("7"));
		Map<List<String>, BigDecimal> cube = new HashMap<>();
		cube.put(List.of("Units", "2024"), new BigDecimal("10"));
		cube.put(List.of("Units", "2025"), new BigDecimal("5"));
		cube.put(List.of("Units", "2023"), new BigDecimal("3"));
		String out = CubeReconcile.table(CubeReconciliation.compare(source, cube), List.of("Measures", "Years"));
		assertTrue(out.startsWith("**1 of 2 groups differ**: source total 17, cube 15"), out);
		assertTrue(out.contains("Units | 2025 | 7 | 5 | -2"), out);
		assertTrue(out.contains("Only in the cube (other loads, older data): 1 groups, total 3"), out);
	}

	@Test
	void profileFindsNonUniqueNames() {
		DataProfile p = new DataProfile(List.of("Ort", "Bezirk", "Land"), 50, 1000);
		String[][] rows = { { "Neustift", "Innsbruck-Land", "Tirol" }, { "Neustift", "Krems", "Niederösterreich" }, { "Wien", "Wien", "Wien" },
				{ "Graz", "Graz", "Steiermark" }, { "Leoben", "Leoben", "Steiermark" }, { "Krems", "Krems", "Niederösterreich" },
				{ "Hall", "Innsbruck-Land", "Tirol" }, { "Baden", "Baden", "Niederösterreich" }, { "Mödling", "Mödling", "Niederösterreich" } };
		for (String[] r : rows) {
			p.add(List.of((Object[]) r));
		}
		String out = p.render(true, null);
		assertTrue(out.contains("Ort → Bezirk except 1 of 8 values (Neustift with Innsbruck-Land and Krems)"), out);
		assertTrue(out.contains("## Values in two columns"), out);
		assertTrue(out.contains("Ort and Bezirk:"), out);
		assertTrue(out.contains("Bezirk and Land: 1 (Wien)"), out);
	}
}
