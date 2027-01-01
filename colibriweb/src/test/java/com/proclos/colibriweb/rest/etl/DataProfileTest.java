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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import com.proclos.colibriweb.util.NumberText;

class DataProfileTest {

	private static final String[] CITIES = { "Wien", "Graz", "Linz", "Salzburg" };
	private static final String[] STATES = { "W", "St", "OÖ", "S" };

	/** Orders: id (unique), customer e-mail (many), city → state (hierarchy), state code ↔ name, amount, date. */
	private static DataProfile orders(int n, int allValues, int topValues) {
		DataProfile p = new DataProfile(List.of("id", "email", "city", "state", "stateName", "amount", "day"), allValues, topValues);
		for (int i = 0; i < n; i++) {
			int c = i % 4;
			p.add(Arrays.asList(i + 1, "kunde" + i + "@example.at", CITIES[c], STATES[c], "Land " + STATES[c], new BigDecimal(i % 10 == 0 ? "-5.50" : "12.25"),
					java.sql.Date.valueOf(java.time.LocalDate.of(2024, 1 + i % 3, 1))));
		}
		return p;
	}

	@Test
	void valuesByCardinality() {
		String out = orders(20_000, 50, 1000).render(true, null);
		// few values: listed
		assertTrue(out.contains("Wien (5000)"), out);
		// many values: no values, only the shape
		assertFalse(out.contains("kunde1@"), out);
		assertTrue(out.contains("`a+9+@a+.a+`"), out);
		// a key
		assertTrue(out.contains("## id\n- type: number\n- distinct: more than 10000, every value different"), out);
	}

	@Test
	void lowerLimitsHideMore() {
		String out = orders(100, 0, 0).render(true, null);
		assertFalse(out.contains("Wien ("), out);
	}

	@Test
	void limitsCannotBeRaised() {
		DataProfile p = new DataProfile(List.of("n"), 500, 50_000);
		for (int i = 0; i < 60; i++) {
			p.add(List.of("v" + i));
		}
		String out = p.render(true, null);
		assertTrue(out.contains("most frequent"), out); // 60 > 50: not every value
	}

	@Test
	void numbersAndDates() {
		String out = orders(100, 50, 1000).render(true, null);
		assertTrue(out.contains("range: -5.5 … 12.25"), out);
		assertTrue(out.contains("negative 10"), out);
		assertTrue(out.contains("range: 2024-01-01 … 2024-03-01, granularity month"), out);
	}

	@Test
	void hierarchiesAndPairs() {
		String out = orders(100, 50, 1000).render(true, null);
		assertTrue(out.contains("One to one"), out);
		assertTrue(out.contains("city ↔ state"), out);
		DataProfile p = new DataProfile(List.of("city", "state", "country"), 50, 1000);
		String[][] rows = { { "Wien", "W", "AT" }, { "Graz", "St", "AT" }, { "Leoben", "St", "AT" }, { "München", "BY", "DE" }, { "Nürnberg", "BY", "DE" } };
		for (String[] r : rows) {
			p.add(List.of((Object[]) r));
		}
		out = p.render(true, null);
		assertTrue(out.contains("city → state (5 → 3)"), out);
		assertTrue(out.contains("state → country (3 → 2)"), out);
		// not the indirect step
		assertFalse(out.contains("city → country"), out);
	}

	@Test
	void decimalValuesAreNoLevels() {
		// a product's size in kWp: few values, each product has one, but it is a value, not a parent level
		DataProfile p = new DataProfile(List.of("product", "family", "kwp", "year"), 50, 1000);
		Object[][] rows = { { "Solar S", "Solar", new BigDecimal("6.5"), 2024 }, { "Solar M", "Solar", new BigDecimal("9.8"), 2024 },
				{ "Solar L", "Solar", new BigDecimal("14.2"), 2025 }, { "Battery", "Storage", new BigDecimal("0"), 2025 },
				{ "Heat pump", "Heat", new BigDecimal("0"), 2025 } };
		for (Object[] r : rows) {
			p.add(List.of(r));
		}
		String out = p.render(true, null);
		assertTrue(out.contains("product → family (5 → 3)"), out);
		assertFalse(out.contains("→ kwp"), out);
		assertFalse(out.contains("kwp →"), out);
		assertTrue(out.contains("Left out: kwp"), out);
		// whole numbers (years, codes) stay candidates
		assertFalse(out.contains("Left out: kwp, year"), out);
		// the orders' amount (-5.50, 12.25) is no level either
		assertFalse(orders(100, 50, 1000).render(true, null).contains("→ amount"));
	}

	@Test
	void truncatedReadSaysSo() {
		String out = orders(10, 50, 1000).render(false, "stopped after 60 s");
		assertTrue(out.startsWith("10 rows read (stopped after 60 s"), out);
	}

	@Test
	void parsing() {
		assertEquals(new BigDecimal("1234.5"), NumberText.parse("1.234,5"));
		assertEquals(new BigDecimal("1234.5"), NumberText.parse("1,234.5"));
		assertEquals(new BigDecimal("3.5"), NumberText.parse("3,5"));
		assertNull(NumberText.parse("A-12"));
		assertEquals(java.time.LocalDate.of(2024, 3, 1), DataProfile.parseDate("01.03.2024").toLocalDate());
		assertNull(DataProfile.parseDate("Wien"));
		assertEquals("A+-9+", DataProfile.pattern("ABC-1234"));
		String codes = profileOf("0012", "0013", "0014");
		assertTrue(codes.contains("leading zeros"), codes);
	}

	private static String profileOf(String... values) {
		DataProfile p = new DataProfile(List.of("c"), 50, 1000);
		for (String v : values) {
			p.add(List.of(v));
		}
		return p.render(true, null);
	}
}
