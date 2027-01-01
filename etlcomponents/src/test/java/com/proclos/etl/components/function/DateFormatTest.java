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

package com.proclos.etl.components.function;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The function DateFormat: the patterns, languages and week rules, texts and date values. */
class DateFormatTest {

	private static String function(String name, String source, String target, String more) {
		return "<function name=\"f" + name + "\" type=\"DateFormat\"><inputs><input nameref=\"d\"/></inputs><parameters>" + (source.isEmpty() ? "" : "<sourceformat>" + source + "</sourceformat>")
				+ (target.isEmpty() ? "" : "<targetformat>" + target + "</targetformat>") + more + "</parameters></function>";
	}

	private static String transform(String... functions) {
		return "<transform name=\"T\" type=\"FieldTransform\"><sources><source nameref=\"S\"/></sources><functions>" + String.join("", functions) + "</functions></transform>";
	}

	private static List<String> values(String name, String date, String... functions) throws Exception {
		String row = new TestProject("date-" + name, table("S", "d", date), transform(functions)).rows("transforms.T").get(1);
		return List.of(row.split("\\|", -1)).subList(1, functions.length + 1);
	}

	@Test
	void patterns() throws Exception {
		assertEquals(List.of("2026-12-30", "30.12.26", "20261230", "2026-Q4", "2026-H2", "2026-04", "Q 2026", "0"),
				values("patterns", "2026-12-30", function("a", "", "", ""), function("b", "", "dd.MM.yy", ""), function("c", "", "yyyyMMdd", ""), function("d", "", "yyyy-'Q'Q", ""),
						function("e", "", "yyyy-'H'q", ""), function("f", "", "yyyy-QQ", ""), function("g", "", "'Q' yyyy", ""), function("h", "", "H", "")));
		assertEquals(List.of("14:05", "2026-12-30 14:05:09", "30.12.2026"), values("time", "30.12.2026 14:05:09", function("a", "dd.MM.yyyy HH:mm:ss", "HH:mm", ""),
				function("b", "dd.MM.yyyy HH:mm:ss", "yyyy-MM-dd HH:mm:ss", ""), function("c", "dd.MM.yyyy HH:mm:ss", "dd.MM.yyyy", "")));
		assertEquals(List.of("14:05"), values("iso", "2026-12-30T14:05", function("a", "yyyy-MM-dd'T'HH:mm", "HH:mm", "")));
	}

	/** A text with a year, or a year and a month, only: the first day of it. */
	@Test
	void partsOfADate() throws Exception {
		assertEquals(List.of("01.01.2026 00:00"), values("year", "2026", function("a", "yyyy", "dd.MM.yyyy HH:mm", "")));
		assertEquals(List.of("2026-Q2"), values("month", "2026-05", function("a", "yyyy-MM", "yyyy-'Q'Q", "")));
		assertEquals(List.of("Mar 2026"), values("monthname", "March 2026", function("a", "MMMM yyyy", "MMM yyyy", "<language>en</language>")));
	}

	/** What the date can't be found from is refused, not guessed. */
	@Test
	void tooLittleOfADate() throws Exception {
		for (String[] d : new String[][] { { "14:05", "HH:mm" }, { "05.03.", "dd.MM." }, { "2026-2", "yyyy-Q" }, { "2026 12", "yyyy ww" }, { "2026 12", "yyyy dd" } }) {
			TestProject p = new TestProject("date-part" + d[1].hashCode(), table("S", "d", d[0]), transform(function("a", d[1], "dd.MM.yyyy", "")));
			assertEquals(d[0] + "|", p.rows("transforms.T").get(1), d[1]);
			assertEquals(1, p.warnings("transforms.T").size(), d[1]);
		}
	}

	@Test
	void languages() throws Exception {
		assertEquals(List.of("Mar", "March", "Thu", "März", "Donnerstag"),
				values("languages", "2026-03-05", function("a", "", "MMM", "<language>en</language>"), function("b", "", "MMMM", "<language>en</language>"), function("c", "", "EEE", "<language>en</language>"),
						function("d", "", "MMMM", "<language>de</language>"), function("e", "", "EEEE", "<language>de</language>")));
	}

	/** The turn of the year: the week, its year, and the week counted on within the calendar year. */
	@Test
	void weeks() throws Exception {
		String iso = "<firstDayOfWeek>monday</firstDayOfWeek><minimalDaysInWeek>4</minimalDaysInWeek>";
		String[] functions = { function("a", "", "YYYY-ww", iso), function("b", "", "yyyy-vv", iso), function("c", "", "ww", "<firstDayOfWeek>sunday</firstDayOfWeek><minimalDaysInWeek>1</minimalDaysInWeek>") };
		assertEquals(List.of("2026-53", "2026-53", "01"), values("week-1", "2026-12-31", functions));
		assertEquals(List.of("2026-53", "2027-00", "01"), values("week-2", "2027-01-01", functions));
		assertEquals(List.of("2027-01", "2027-01", "02"), values("week-3", "2027-01-04", functions));
		assertEquals(List.of("2025-01", "2024-53", "01"), values("week-4", "2024-12-30", functions));
	}

	@Test
	void unreadableDates() throws Exception {
		String rows = table("S", "d", "2026-02-30", "", "tomorrow", "2026-03-01");
		TestProject p = new TestProject("date-errors", rows, transform(function("a", "", "dd.MM.yyyy", "")));
		p.assertRows("transforms.T", "d|fa", "2026-02-30|28.02.2026", "|", "tomorrow|", "2026-03-01|01.03.2026");
		int warnings = p.warnings("transforms.T").size();
		assertEquals(2, warnings); // the empty text and "tomorrow"; 30 February is taken as the month's last day
		TestProject quiet = new TestProject("date-quiet", rows, transform(function("a", "", "dd.MM.yyyy", "<ignoreErrors>true</ignoreErrors>")));
		assertEquals(0, quiet.warnings("transforms.T").size());
		for (String[] wrong : new String[][] { { "yyyy-bb", "" }, { "", "yyyy-bb" } }) {
			String reason = new TestProject("date-pattern" + wrong[0].length(), table("S", "d", "2026-03-01"), transform(function("a", wrong[0], wrong[1], ""))).fails("transforms.T");
			assertTrue(reason.contains("yyyy-bb"), reason);
		}
	}

	/** Dates as the database has them; the source format isn't used. */
	@Test
	void valuesOfADatabase() throws Exception {
		String[] columns = { "date '1931-05-01'", "timestamp '2026-03-29 02:30:00'", "timestamp '2026-12-20 14:30:15.5'", "time '08:15:00'", "timestamp with time zone '2026-07-01 12:00:00+02:00'" };
		String[] targets = { "dd.MM.yyyy HH:mm", "yyyy-MM-dd", "HH:mm:ss", "HH:mm", "yyyy-MM-dd" };
		String[] expected = { "01.05.1931 00:00", "2026-03-29", "14:30:15", "08:15", "2026-07-01" };
		for (int i = 0; i < columns.length; i++) {
			TestProject p = new TestProject("date-db" + i, h2("db", "date-db"), "<extract name=\"S\" type=\"Relational\"><connection nameref=\"db\"/><query>select " + columns[i] + " as \"d\"</query></extract>",
					transform(function("a", "dd/MM", targets[i], "")));
			assertTrue(p.rows("transforms.T").get(1).endsWith("|" + expected[i]), columns[i] + ": " + p.rows("transforms.T"));
		}
	}
}
