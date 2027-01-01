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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/**
 * Stored time elements in the legacy format (<calendar>) give the span the old option classes gave. The cases are the
 * patterns stored on stage (2026-11-30: 1473 legacy elements, all of them compared with the old classes), each on a
 * fixed day. {@link #MONDAY} is Monday 30.11.2026.
 */
class CalendarLegacyConfigTest {

	static final LocalDate MONDAY = LocalDate.of(2026, 11, 30);

	static CalendarCalculator span(String xml, LocalDate today) throws Exception {
		Element config = XMLUtil.stringTojdom(xml);
		CalendarEdit edit = new CalendarEdit(null, config);
		assertEquals(List.of(), edit.getWarnings(), "a valid time span reads without warnings");
		return edit.calculate(today);
	}

	static void assertSpan(String xml, LocalDate today, LocalDate start, LocalDate end) throws Exception {
		CalendarCalculator span = span(xml, today);
		assertEquals(start, span.getStart(), "start");
		assertEquals(end, span.getEnd(), "end");
	}

	static LocalDate d(int year, int month, int day) {
		return LocalDate.of(year, month, day);
	}

	/** A time item of the Current Date option; null leaves it unselected. Fields: 1 year, 2 month, 3 week, 6 day. */
	static String item(String name, Integer value, int field, boolean full) {
		boolean selected = value != null;
		return "<" + name + " type=\"time\" selected=\"" + selected + "\" field=\"" + field + "\" value=\"" + (selected ? value : 7)
				+ "\" full=\"" + full + "\" />";
	}

	static String currentDate(String before, String after, String offset) {
		return "<calendar><dateOption selected=\"false\" /><currentDateOption selected=\"true\" label=\"Current Date\">"
				+ "<fromOption type=\"date\" selected=\"true\" label=\"today\" date=\"17.03.2023\" />" + before + after
				+ (offset != null ? offset : "") + "</currentDateOption></calendar>";
	}

	static String currentDate(String before, String after) {
		return currentDate(before, after, null);
	}

	static final String NO_BEFORE = item("beforeOption", null, 6, false);
	static final String NO_AFTER = item("afterOption", null, 6, false);

	// --- Current Date: plain ----------------------------------------------------------------------------------

	@Test
	void nothingSelectedIsToday() throws Exception {
		assertSpan(currentDate(NO_BEFORE, NO_AFTER), MONDAY, MONDAY, MONDAY);
	}

	@Test
	void last7Days() throws Exception {
		assertSpan(currentDate(item("beforeOption", 7, 6, false), NO_AFTER), MONDAY, d(2026, 11, 23), MONDAY);
	}

	@Test
	void next3Years() throws Exception {
		assertSpan(currentDate(NO_BEFORE, item("afterOption", 3, 1, false)), MONDAY, MONDAY, d(2029, 11, 30));
	}

	@Test
	void last365FullDaysAreTheCompleteDaysUpToYesterday() throws Exception {
		// "full" on days: complete days only, today left out (until 2026-11-30 full had no effect: 30.11.25 - 30.11.26)
		assertSpan(currentDate(item("beforeOption", 365, 6, true), NO_AFTER), MONDAY, d(2025, 11, 30), d(2026, 11, 29));
	}

	@Test
	void lastFullDayToOneDayBackIsYesterday() throws Exception { // stage's "D*[last full Day & next full -1 Days]"
		assertSpan(currentDate(item("beforeOption", 1, 6, true), item("afterOption", -1, 6, true)), MONDAY, d(2026, 11, 29), d(2026, 11, 29));
	}

	// --- Current Date: one side a full period, the other side not selected ----------------------------------

	@Test
	void lastFullMonthAloneIsThePreviousMonth() throws Exception {
		String xml = currentDate(item("beforeOption", 1, 2, true), NO_AFTER);
		assertSpan(xml, MONDAY, d(2026, 10, 1), d(2026, 10, 31));
		assertSpan(xml, d(2026, 3, 31), d(2026, 2, 1), d(2026, 2, 28));
		assertSpan(xml, d(2024, 3, 31), d(2024, 2, 1), d(2024, 2, 29));
		assertSpan(xml, d(2026, 1, 15), d(2025, 12, 1), d(2025, 12, 31));
		assertSpan(xml, d(2026, 12, 31), d(2026, 11, 1), d(2026, 11, 30));
	}

	@Test
	void last12FullMonthsAloneEndWithThePreviousMonth() throws Exception {
		assertSpan(currentDate(item("beforeOption", 12, 2, true), NO_AFTER), MONDAY, d(2025, 11, 1), d(2026, 10, 31));
	}

	@Test
	void lastFullYearAloneIsThePreviousYear() throws Exception {
		assertSpan(currentDate(item("beforeOption", 1, 1, true), NO_AFTER), MONDAY, d(2025, 1, 1), d(2025, 12, 31));
	}

	@Test
	void lastFullWeekAloneIsThePreviousMondayToSunday() throws Exception {
		String xml = currentDate(item("beforeOption", 1, 3, true), NO_AFTER);
		assertSpan(xml, MONDAY, d(2026, 11, 23), d(2026, 11, 29));
		assertSpan(xml, d(2026, 12, 2), d(2026, 11, 23), d(2026, 11, 29));
		assertSpan(xml, d(2026, 12, 6), d(2026, 11, 23), d(2026, 11, 29));
	}

	@Test
	void nextFull0YearsAloneIsTheCurrentYear() throws Exception {
		String xml = currentDate(NO_BEFORE, item("afterOption", 0, 1, true));
		assertSpan(xml, MONDAY, d(2026, 1, 1), d(2026, 12, 31));
		assertSpan(xml, d(2026, 1, 1), d(2026, 1, 1), d(2026, 12, 31));
		assertSpan(xml, d(2026, 12, 31), d(2026, 1, 1), d(2026, 12, 31));
	}

	@Test
	void nextFull2YearsAloneStartWithTheCurrentYear() throws Exception {
		assertSpan(currentDate(NO_BEFORE, item("afterOption", 2, 1, true)), MONDAY, d(2026, 1, 1), d(2028, 12, 31));
	}

	@Test
	void nextFull0MonthsAloneIsTheCurrentMonth() throws Exception {
		assertSpan(currentDate(NO_BEFORE, item("afterOption", 0, 2, true)), MONDAY, d(2026, 11, 1), d(2026, 11, 30));
	}

	@Test
	void nextFull0WeeksAloneIsTheCurrentMondayToSunday() throws Exception {
		String xml = currentDate(NO_BEFORE, item("afterOption", 0, 3, true));
		assertSpan(xml, d(2026, 12, 2), d(2026, 11, 30), d(2026, 12, 6));
		assertSpan(xml, d(2026, 12, 6), d(2026, 11, 30), d(2026, 12, 6));
	}

	// --- Current Date: both sides --------------------------------------------------------------------------

	@Test
	void lastFullMonthToNextMinus1FullMonthIsThePreviousMonth() throws Exception {
		assertSpan(currentDate(item("beforeOption", 1, 2, true), item("afterOption", -1, 2, true)), MONDAY, d(2026, 10, 1),
				d(2026, 10, 31));
	}

	@Test
	void previousYearToDate() throws Exception {
		String xml = currentDate(item("beforeOption", 1, 1, true), item("afterOption", -1, 1, false));
		assertSpan(xml, MONDAY, d(2025, 1, 1), d(2025, 11, 30));
		assertSpan(xml, d(2024, 2, 29), d(2023, 1, 1), d(2023, 2, 28));
	}

	@Test
	void previousYearToYesterday() throws Exception {
		String xml = currentDate(item("beforeOption", 1, 1, true), item("afterOption", -1, 1, false), item("offsetOption", -1, 6, false));
		assertSpan(xml, MONDAY, d(2025, 1, 1), d(2025, 11, 29));
	}

	@Test
	void anUnselectedOffsetIsIgnored() throws Exception {
		String xml = currentDate(item("beforeOption", 7, 6, false), NO_AFTER, "<offsetOption type=\"time\" selected=\"false\" field=\"6\" value=\"-1\" full=\"false\" />");
		assertSpan(xml, MONDAY, d(2026, 11, 23), MONDAY);
	}

	@Test
	void sevenYearsBackOnBothSidesIsSwapped() throws Exception {
		// "next -7 Years" ends before the start: the dates are swapped, then the start is made full
		CalendarCalculator span = span(currentDate(item("beforeOption", 1, 1, false), item("afterOption", -7, 1, false)), MONDAY);
		assertEquals(d(2019, 11, 30), span.getStart());
		assertEquals(d(2025, 11, 30), span.getEnd());
	}

	// --- Past to Current ----------------------------------------------------------------------------------

	@Test
	void pastToCurrentWithAShiftedToday() throws Exception {
		String xml = "<calendar><currentPastOption selected=\"true\" label=\"Past to Current\">"
				+ "<fromOption type=\"date\" selected=\"true\" label=\"from\" date=\"01.01.2023\" />"
				+ "<offsetOption type=\"time\" selected=\"true\" field=\"6\" value=\"-1\" full=\"false\" />"
				+ "</currentPastOption></calendar>";
		assertSpan(xml, MONDAY, d(2023, 1, 1), d(2026, 11, 29));
	}

	@Test
	void pastToCurrentReadsAnUnselectedFromDate() throws Exception {
		String xml = "<calendar><currentPastOption selected=\"true\" label=\"Past to Current\">"
				+ "<fromOption type=\"date\" selected=\"false\" label=\"from\" date=\"01.01.2023\" />"
				+ "</currentPastOption></calendar>";
		assertSpan(xml, MONDAY, d(2023, 1, 1), MONDAY);
	}

	// --- Date, Month, Year ----------------------------------------------------------------------------------

	@Test
	void dateFromTo() throws Exception {
		String xml = "<calendar><dateOption selected=\"true\" label=\"Date\">"
				+ "<fromOption type=\"date\" selected=\"true\" label=\"from\" date=\"17.03.2023\" />"
				+ "<toOption type=\"date\" selected=\"true\" label=\"to\" date=\"20.04.2023\" />"
				+ "</dateOption></calendar>";
		assertSpan(xml, MONDAY, d(2023, 3, 17), d(2023, 4, 20));
	}

	@Test
	void dateAloneIsThatDay() throws Exception {
		String xml = "<calendar><dateOption selected=\"true\" label=\"Date\">"
				+ "<fromOption type=\"date\" selected=\"true\" label=\"from\" date=\"17.03.2023\" />"
				+ "<toOption type=\"date\" selected=\"false\" label=\"to\" date=\"20.04.2023\" />"
				+ "</dateOption></calendar>";
		assertSpan(xml, MONDAY, d(2023, 3, 17), d(2023, 3, 17));
	}

	@Test
	void monthAloneIsThatMonth() throws Exception {
		// legacy months count from 0: 1 is February
		String xml = "<calendar><monthOption type=\"month\" selected=\"true\" label=\"Month\">"
				+ "<fromOption type=\"month\" selected=\"true\" label=\"from\" month=\"1\" year=\"2024\" />"
				+ "<toOption type=\"month\" selected=\"false\" label=\"to\" month=\"1\" year=\"2024\" />"
				+ "</monthOption></calendar>";
		assertSpan(xml, MONDAY, d(2024, 2, 1), d(2024, 2, 29));
	}

	@Test
	void monthFromToAcrossAYear() throws Exception {
		String xml = "<calendar><monthOption type=\"month\" selected=\"true\" label=\"Month\">"
				+ "<fromOption type=\"month\" selected=\"true\" label=\"from\" month=\"10\" year=\"2023\" />"
				+ "<toOption type=\"month\" selected=\"true\" label=\"to\" month=\"2\" year=\"2024\" />"
				+ "</monthOption></calendar>";
		assertSpan(xml, MONDAY, d(2023, 11, 1), d(2024, 3, 31));
	}

	@Test
	void yearAloneAndYearFromTo() throws Exception {
		String alone = "<calendar><yearOption selected=\"true\" label=\"Year\">"
				+ "<fromOption type=\"year\" selected=\"true\" label=\"from\" year=\"2023\" />"
				+ "<toOption type=\"year\" selected=\"false\" label=\"to\" year=\"2023\" />" + "</yearOption></calendar>";
		assertSpan(alone, MONDAY, d(2023, 1, 1), d(2023, 12, 31));
		String fromTo = alone.replace("selected=\"false\" label=\"to\" year=\"2023\"", "selected=\"true\" label=\"to\" year=\"2025\"");
		assertSpan(fromTo, MONDAY, d(2023, 1, 1), d(2025, 12, 31));
	}

	@Test
	void theLastSelectedOptionWins() throws Exception {
		String xml = "<calendar><dateOption selected=\"true\" label=\"Date\">"
				+ "<fromOption type=\"date\" selected=\"true\" label=\"from\" date=\"17.03.2023\" /></dateOption>"
				+ "<yearOption selected=\"true\" label=\"Year\"><fromOption type=\"year\" selected=\"true\" label=\"from\" year=\"2021\" />"
				+ "</yearOption></calendar>";
		assertSpan(xml, MONDAY, d(2021, 1, 1), d(2021, 12, 31));
	}
}
