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

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.util.calendar.CalendarEdit.CalendarItem;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Time elements in the current format (<timespan>): the spans of elements stored on stage, the shift of today, and
 * saving and reading again.
 */
class CalendarTimespanConfigTest {

	static String dynamic(String name, int field, int value, boolean full) {
		return "<" + name + " type=\"Dynamic\" field=\"" + field + "\" value=\"" + value + "\" full=\"" + full + "\" />";
	}

	static String timespan(String start, String end, String offset) {
		return "<timespan>" + start + end + offset + "</timespan>";
	}

	static final String NO_OFFSET = dynamic("offset", 6, 0, false);

	static void assertSpan(String xml, LocalDate today, LocalDate start, LocalDate end) throws Exception {
		CalendarLegacyConfigTest.assertSpan(xml, today, start, end);
	}

	@Test
	void currentMonth() throws Exception { // "Aktueller Monat"
		assertSpan(timespan(dynamic("start", 2, 0, true), dynamic("end", 2, 0, true), NO_OFFSET), MONDAY, d(2026, 11, 1), d(2026, 11, 30));
	}

	@Test
	void currentYear() throws Exception { // "Aktuelles Jahr"
		assertSpan(timespan(dynamic("start", 1, 0, true), dynamic("end", 1, 0, true), NO_OFFSET), MONDAY, d(2026, 1, 1), d(2026, 12, 31));
	}

	@Test
	void lastMonth() throws Exception { // "Letzter Monat"
		String xml = timespan(dynamic("start", 2, 1, true), dynamic("end", 2, -1, true), NO_OFFSET);
		assertSpan(xml, MONDAY, d(2026, 10, 1), d(2026, 10, 31));
		assertSpan(xml, d(2026, 3, 31), d(2026, 2, 1), d(2026, 2, 28));
		assertSpan(xml, d(2026, 1, 1), d(2025, 12, 1), d(2025, 12, 31));
	}

	@Test
	void yesterday() throws Exception { // "gestern"
		String xml = timespan(dynamic("start", 6, 0, false), dynamic("end", 6, 0, false), dynamic("offset", 6, -1, false));
		assertSpan(xml, MONDAY, d(2026, 11, 29), d(2026, 11, 29));
		assertSpan(xml, d(2026, 1, 1), d(2025, 12, 31), d(2025, 12, 31));
	}

	@Test
	void currentYearToOneDayBackEndsYesterday() throws Exception { // "AktuellesJahrBisGestern"
		// each side is made full before the dates are put in order; until 2026-11-30 the order came first and the span
		// ended today
		assertSpan(timespan(dynamic("start", 1, 0, true), dynamic("end", 6, -1, false), NO_OFFSET), MONDAY, d(2026, 1, 1),
				d(2026, 11, 29));
	}

	@Test
	void fullTwoYearsBackToYesterday() throws Exception { // stage's "Heuer" as rewritten 2026-11-30
		String xml = timespan(dynamic("start", 1, 2, true), dynamic("end", 1, 0, false), dynamic("offset", 6, -1, false));
		assertSpan(xml, MONDAY, d(2024, 1, 1), d(2026, 11, 29));
		assertSpan(xml, d(2027, 1, 1), d(2024, 1, 1), d(2026, 12, 31));
	}

	@Test
	void sameMonthLastYearUntilYesterday() throws Exception { // stage's "Monat Vorjahr" as rewritten 2026-11-30
		String xml = timespan(dynamic("start", 2, 12, true), dynamic("end", 2, -12, false), dynamic("offset", 6, -1, false));
		assertSpan(xml, MONDAY, d(2025, 11, 1), d(2025, 11, 29));
		assertSpan(xml, d(2026, 12, 1), d(2025, 11, 1), d(2025, 11, 30));
		assertSpan(xml, d(2024, 3, 1), d(2023, 2, 1), d(2023, 2, 28));
	}

	@Test
	void anEndBeforeAFullStartIsSwappedAfterTheStartIsMadeFull() throws Exception {
		// stage's legacy "Heuer" before the rewrite: it relied on the old order (01.01.2024 - 29.11.2026)
		String xml = CalendarLegacyConfigTest.currentDate(CalendarLegacyConfigTest.item("beforeOption", 0, 1, true),
				CalendarLegacyConfigTest.item("afterOption", -2, 1, false), CalendarLegacyConfigTest.item("offsetOption", -1, 6, false));
		assertSpan(xml, MONDAY, d(2024, 11, 29), d(2026, 1, 1));
	}

	@Test
	void previousYearToDate() throws Exception { // "Vorjahr"
		assertSpan(timespan(dynamic("start", 1, 0, true), dynamic("end", 6, 0, false), dynamic("offset", 1, -1, false)), MONDAY,
				d(2025, 1, 1), d(2025, 11, 30));
	}

	@Test
	void lastFullWeekRunsMondayToSunday() throws Exception {
		String xml = timespan(dynamic("start", 3, 1, true), dynamic("end", 3, -1, true), NO_OFFSET);
		assertSpan(xml, MONDAY, d(2026, 11, 23), d(2026, 11, 29));
		assertSpan(xml, d(2026, 12, 6), d(2026, 11, 23), d(2026, 11, 29));
	}

	@Test
	void aFullShiftForwardStartsTheShiftedPeriod() throws Exception {
		// today shifted by one full month: the first day of the next month (until 2026-11-30 of the current month)
		String xml = timespan(dynamic("start", 6, 0, false), dynamic("end", 6, 0, false), dynamic("offset", 2, 1, true));
		assertSpan(xml, MONDAY, d(2026, 12, 1), d(2026, 12, 1));
	}

	@Test
	void aFullShiftBackStartsTheShiftedPeriod() throws Exception {
		String xml = timespan(dynamic("start", 6, 0, false), dynamic("end", 6, 0, false), dynamic("offset", 2, -1, true));
		assertSpan(xml, MONDAY, d(2026, 10, 1), d(2026, 10, 1));
	}

	@Test
	void fixedDateToToday() throws Exception {
		String xml = timespan("<start type=\"Days\" date=\"01.01.2023\" />", dynamic("end", 6, 0, false), NO_OFFSET);
		assertSpan(xml, MONDAY, d(2023, 1, 1), MONDAY);
	}

	@Test
	void fixedMonthsAndYears() throws Exception {
		assertSpan(timespan("<start type=\"Months\" month=\"1\" year=\"2024\" />", "<end type=\"Months\" month=\"1\" year=\"2024\" />",
				NO_OFFSET), MONDAY, d(2024, 2, 1), d(2024, 2, 29));
		assertSpan(timespan("<start type=\"Years\" year=\"2022\" />", "<end type=\"Years\" year=\"2023\" />", NO_OFFSET), MONDAY,
				d(2022, 1, 1), d(2023, 12, 31));
	}

	@Test
	void fullDaysAreCompleteDaysOnlyWithAnEndOfToday() throws Exception {
		String fullDays = dynamic("start", 6, 365, true);
		// "Letzte 12 Monate" on stage: 365 complete days
		assertSpan(timespan(fullDays, dynamic("end", 6, 0, false), NO_OFFSET), MONDAY, d(2025, 11, 30), d(2026, 11, 29));
		// with a shift of today: up to the day before the shifted today
		assertSpan(timespan(fullDays, dynamic("end", 6, 0, false), dynamic("offset", 1, -1, false)), MONDAY, d(2024, 11, 30),
				d(2025, 11, 29));
		// an end other than today stays as it is
		assertSpan(timespan(fullDays, dynamic("end", 6, 3, false), NO_OFFSET), MONDAY, d(2025, 11, 30), d(2026, 12, 3));
		assertSpan(timespan(fullDays, dynamic("end", 1, 0, true), NO_OFFSET), MONDAY, d(2025, 11, 30), d(2026, 12, 31));
		// full 0 days is today
		assertSpan(timespan(dynamic("start", 6, 0, true), dynamic("end", 6, 0, false), NO_OFFSET), MONDAY, MONDAY, MONDAY);
	}

	@Test
	void anEndBeforeTheStartIsSwapped() {
		CalendarCalculator span = new CalendarCalculator(new CalendarDateItem(d(2023, 5, 1)), new CalendarDateItem(d(2023, 1, 1)), null);
		span.calculate(MONDAY);
		assertEquals(d(2023, 1, 1), span.getStart());
		assertEquals(d(2023, 5, 1), span.getEnd());
		assertTrue(span.isSwapped());
	}

	@Test
	void savedAndReadAgainGivesTheSameSpan() throws Exception {
		CalendarSelector[][] cases = { //
				{ new CalendarDateItem(d(2023, 3, 17)), new CalendarDateItem(d(2023, 4, 20)) },
				{ new CalendarMonthItem(2023, 10), new CalendarMonthItem(2024, 2) },
				{ new CalendarYearItem(2022), new CalendarYearItem(2024) },
				{ CalendarEdit.lastFullMonthStart(), CalendarEdit.lastFullMonthEnd() },
				{ new CalendarDateItem(d(2023, 1, 1)), new CalendarTimeItem(0, CalendarTimeItem.FIELD.DAYS.getValue()) } };
		for (CalendarSelector[] c : cases) {
			CalendarEdit edit = new CalendarEdit(null);
			edit.setStartOption(new CalendarItem(mode(c[0]), c[0]));
			edit.setEndOption(new CalendarItem(mode(c[1]), c[1]));
			edit.setShiftOption(new CalendarTimeItem(-1, CalendarTimeItem.FIELD.DAYS.getValue()));
			CalendarCalculator before = edit.calculate(MONDAY);

			String saved = XMLUtil.jdomToString(edit.getConfig());
			Element config = XMLUtil.stringTojdom(saved);
			CalendarEdit read = new CalendarEdit(null, config);
			CalendarCalculator after = read.calculate(MONDAY);

			assertEquals(before.getStart(), after.getStart(), saved);
			assertEquals(before.getEnd(), after.getEnd(), saved);
			assertEquals(before.getName(), after.getName(), saved);
			assertEquals(saved, XMLUtil.jdomToString(read.getConfig()));
		}
	}

	private static String mode(CalendarSelector selector) {
		if (selector instanceof CalendarTimeItem)
			return CalendarEdit.DYNAMIC;
		if (selector instanceof CalendarMonthItem)
			return CalendarEdit.MONTHS;
		if (selector instanceof CalendarYearItem)
			return CalendarEdit.YEARS;
		return CalendarEdit.DAYS;
	}
}
