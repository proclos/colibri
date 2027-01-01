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

package com.proclos.colibriweb.util.calendar;

import static com.proclos.colibriweb.util.calendar.CalendarLegacyConfigTest.MONDAY;
import static com.proclos.colibriweb.util.calendar.CalendarLegacyConfigTest.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/**
 * A stored time span that cannot be read in full: the part that cannot be read is today (no shift for the shift of
 * today), with a warning that says what and why. Until 2026-11-30 a side without type failed the whole View (NPE), and
 * a missing date, side or value was today without a word.
 */
class CalendarBrokenConfigTest {

	private static void assertFallback(String xml, LocalDate start, LocalDate end, String... warnings) throws Exception {
		CalendarEdit edit = new CalendarEdit(null, XMLUtil.stringTojdom(xml));
		assertEquals(List.of(warnings), edit.getWarnings());
		CalendarCalculator span = edit.calculate(MONDAY);
		assertEquals(start, span.getStart(), "start");
		assertEquals(end, span.getEnd(), "end");
	}

	private static final String TODAY_END = "<end type=\"Dynamic\" field=\"6\" value=\"0\" full=\"false\" />";

	// --- <timespan> ----------------------------------------------------------------------------------------

	@Test
	void aSideWithoutTypeIsToday() throws Exception {
		assertFallback("<timespan><start field=\"1\" value=\"0\" full=\"true\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY,
				"start without type, today used");
	}

	@Test
	void aSideOfUnknownTypeIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Weeks\" value=\"1\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY,
				"start of unknown type 'Weeks', today used");
	}

	@Test
	void aMissingSideIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Days\" date=\"01.01.2023\" /></timespan>", d(2023, 1, 1), MONDAY, "end missing, today used");
	}

	@Test
	void anUnreadableDateIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Days\" date=\"2023-01-01\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY,
				"start not read (date '2023-01-01' is not a day as dd.MM.yyyy), today used");
		assertFallback("<timespan><start type=\"Days\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY, "start not read (no date), today used");
	}

	@Test
	void aDynamicSideWithoutValueIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Dynamic\" field=\"2\" full=\"true\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY,
				"start not read (no value), today used");
	}

	@Test
	void aDynamicSideOfUnknownUnitIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Dynamic\" field=\"9\" value=\"1\" />" + TODAY_END + "</timespan>", MONDAY, MONDAY,
				"start not read (unit field 9 is not 1 (years), 2 (months), 3 (weeks) or 6 (days)), today used");
	}

	@Test
	void anImpossibleMonthIsToday() throws Exception {
		assertFallback("<timespan><start type=\"Months\" month=\"12\" year=\"2024\" /><end type=\"Years\" year=\"x\" /></timespan>", MONDAY,
				MONDAY, "start not read (month 12 is not 0 (January) to 11 (December)), today used",
				"end not read (year 'x' is not a number), today used");
	}

	@Test
	void anUnreadableShiftIsNoShift() throws Exception {
		assertFallback("<timespan><start type=\"Days\" date=\"01.01.2023\" />" + TODAY_END
				+ "<offset type=\"Dynamic\" field=\"6\" value=\"-x\" /></timespan>", d(2023, 1, 1), MONDAY,
				"shift of today not read (value '-x' is not a number), no shift");
	}

	@Test
	void anotherRootIsToday() throws Exception {
		assertFallback("<script>sum()</script>", MONDAY, MONDAY, "<script> is no time span, today used");
	}

	// --- the stored script ----------------------------------------------------------------------------------

	private static void assertScript(String script, LocalDate start, LocalDate end, String... warnings) {
		CalendarEdit edit = CalendarEdit.fromScript(null, script);
		assertEquals(List.of(warnings), edit.getWarnings());
		CalendarCalculator span = edit.calculate(MONDAY);
		assertEquals(start, span.getStart(), "start");
		assertEquals(end, span.getEnd(), "end");
	}

	@Test
	void aScriptThatIsNoValidXmlIsToday() {
		CalendarEdit edit = CalendarEdit.fromScript(null, "<timespan><start type=\"Days\" date=\"01.01.2023\"></timespan>");
		assertEquals(1, edit.getWarnings().size());
		String warning = edit.getWarnings().get(0);
		assertTrue(warning.startsWith("stored settings are no valid XML ("), warning);
		assertTrue(warning.endsWith("), today used"), warning);
		CalendarCalculator span = edit.calculate(MONDAY);
		assertEquals(MONDAY, span.getStart());
		assertEquals(MONDAY, span.getEnd());
		// a name where the script belongs: no XML at all
		List<String> warnings = CalendarEdit.fromScript(null, "D[last 7 Days]").getWarnings();
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).startsWith("stored settings are no valid XML ("), warnings.get(0));
	}

	@Test
	void noScriptGivesTheDefaultsWithoutWarning() {
		assertEquals(List.of(), CalendarEdit.fromScript(null, null).getWarnings());
		assertEquals(List.of(), CalendarEdit.fromScript(null, "  ").getWarnings());
	}

	@Test
	void aStoredScriptAsSaved() {
		// as saved since 2026-03: XML declaration, CRLF line ends
		assertScript("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n<timespan>\r\n  <start type=\"Days\" date=\"01.01.2023\" />\r\n"
				+ "  <end type=\"Dynamic\" field=\"6\" value=\"0\" full=\"false\" />\r\n</timespan>\r\n", d(2023, 1, 1), MONDAY);
	}

	// --- legacy <calendar> -----------------------------------------------------------------------------------

	@Test
	void legacyWithoutSelectedOptionIsToday() throws Exception {
		assertFallback("<calendar><dateOption selected=\"false\" /></calendar>", MONDAY, MONDAY, "no option selected, today used");
	}

	@Test
	void legacyPastToCurrentWithoutFromIsToday() throws Exception {
		assertFallback("<calendar><currentPastOption selected=\"true\" /></calendar>", MONDAY, MONDAY,
				"Past to Current from missing, today used");
	}

	@Test
	void legacyDateWithAnUnreadableToUsesFrom() throws Exception {
		assertFallback("<calendar><dateOption selected=\"true\"><fromOption date=\"17.03.2023\" /><toOption selected=\"true\" date=\"x\" />"
				+ "</dateOption></calendar>", d(2023, 3, 17), d(2023, 3, 17), "Date to not read (date 'x' is not a day as dd.MM.yyyy), the from date used");
	}

	@Test
	void legacyMonthWithoutFromIsToday() throws Exception {
		assertFallback("<calendar><monthOption selected=\"true\"><fromOption year=\"2024\" /></monthOption></calendar>", MONDAY, MONDAY,
				"Month from not read (no month), today used");
	}

	@Test
	void legacyCurrentDateWithAnUnreadableSideIsToday() throws Exception {
		assertFallback("<calendar><currentDateOption selected=\"true\"><beforeOption selected=\"true\" field=\"6\" />"
				+ "<afterOption selected=\"false\" field=\"6\" value=\"7\" /></currentDateOption></calendar>", MONDAY, MONDAY,
				"Current Date before not read (no value), today used");
	}

	@Test
	void legacyDateReadsAnUnselectedFrom() throws Exception {
		// the old option class forced "from" selected
		assertFallback("<calendar><dateOption selected=\"true\"><fromOption selected=\"false\" date=\"17.03.2023\" /></dateOption></calendar>",
				d(2023, 3, 17), d(2023, 3, 17));
	}
}
