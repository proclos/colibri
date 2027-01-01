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

import org.junit.jupiter.api.Test;

/**
 * The automatic name of a time span says what the span is: the direction from the side and the sign, a full 0 as the
 * current period, the shift of today. Until 2026-11-30: "next -1 Years", "last -2 Years", "today" for "full 0 Years
 * back" (1 January), no shift.
 */
class CalendarNameTest {

	private static final int YEARS = CalendarTimeItem.FIELD.YEARS.getValue(), MONTHS = CalendarTimeItem.FIELD.MONTHS.getValue(),
			WEEKS = CalendarTimeItem.FIELD.WEEKS.getValue(), DAYS = CalendarTimeItem.FIELD.DAYS.getValue();

	private static CalendarTimeItem item(int value, int field, boolean full) {
		CalendarTimeItem item = new CalendarTimeItem(value, field);
		item.setFull(full);
		return item;
	}

	private static String name(CalendarSelector start, CalendarSelector end, CalendarTimeItem shift) {
		return new CalendarCalculator(start, end, shift).getName();
	}

	private static final CalendarTimeItem TODAY = item(0, DAYS, false), NO_SHIFT = item(0, DAYS, false);

	@Test
	void plainSpans() {
		assertEquals("D[last 7 Days - today]", name(item(7, DAYS, false), TODAY, NO_SHIFT));
		assertEquals("D[today]", name(TODAY, TODAY, NO_SHIFT));
		assertEquals("D[today - next 3 Years]", name(TODAY, item(3, YEARS, false), null));
		assertEquals("D[last full Month]", name(item(1, MONTHS, true), item(-1, MONTHS, true), NO_SHIFT));
	}

	@Test
	void theDirectionComesFromSideAndSign() {
		// stage's "YTD Vorjahr": full 1 Year back to -1 Year
		assertEquals("D[last full Year - last Year] (today -1 Day)", name(item(1, YEARS, true), item(-1, YEARS, false), item(-1, DAYS, false)));
		// a negative start counts forward
		assertEquals("D[next 2 Years - last 7 Years]", name(item(-2, YEARS, false), item(-7, YEARS, false), NO_SHIFT));
	}

	@Test
	void aFullZeroIsTheCurrentPeriod() {
		// stage's rewritten "Jahr aktuell": the current year until yesterday
		assertEquals("D[current Year - today] (today -1 Day)", name(item(0, YEARS, true), item(0, YEARS, false), item(-1, DAYS, false)));
		assertEquals("D[current Month]", name(item(0, MONTHS, true), item(0, MONTHS, true), NO_SHIFT));
		assertEquals("D[current Week - today]", name(item(0, WEEKS, true), TODAY, NO_SHIFT));
		assertEquals("D[today]", name(item(0, DAYS, true), TODAY, NO_SHIFT)); // full days are days
	}

	@Test
	void completeDaysAreNamedAsSuch() {
		assertEquals("D[last full 7 Days]", name(CalendarEdit.completeDays(7), TODAY, NO_SHIFT));
		assertEquals("D[last full 365 Days]", name(item(365, DAYS, true), TODAY, NO_SHIFT));
		assertEquals("D[last full Day - yesterday]", name(item(1, DAYS, true), item(-1, DAYS, true), NO_SHIFT));
		assertEquals("D[last 7 Days - today]", name(item(7, DAYS, false), TODAY, NO_SHIFT));
	}

	@Test
	void theShiftOfTodayIsNamed() {
		// stage's rewritten "VJW (VJ-KW)": the 7 days before today, a year back
		assertEquals("D[last 7 Days - yesterday] (today -1 Year)", name(item(7, DAYS, false), item(-1, DAYS, false), item(-1, YEARS, false)));
		assertEquals("D[current Year - today] (today -1 full Month)", name(item(0, YEARS, true), TODAY, item(-1, MONTHS, true)));
		assertEquals("D[today] (today +2 Days)", name(TODAY, TODAY, item(2, DAYS, false)));
		assertEquals("D[yesterday - tomorrow]", name(item(1, DAYS, false), item(1, DAYS, false), NO_SHIFT));
	}

	@Test
	void fixedSpansKeepTheirNames() {
		CalendarDateItem from = new CalendarDateItem(LocalDate.of(2023, 1, 1));
		assertEquals("[01.01.2023 - 31.12.2023]", name(from, new CalendarDateItem(LocalDate.of(2023, 12, 31)), null));
		assertEquals("D[01.01.2023 - today]", name(from, TODAY, NO_SHIFT));
		assertEquals("[Mar.2024]", name(new CalendarMonthItem(2024, 2), new CalendarMonthItem(2024, 2), null));
	}

	@Test
	void aNameTheUserGaveStaysWhenTheSpanChanges() throws Exception {
		CalendarEdit edit = new CalendarEdit(null, com.proclos.etl.core.util.XMLUtil.stringTojdom("<timespan><start type=\"Dynamic\" field=\"1\" "
				+ "value=\"0\" full=\"true\" /><end type=\"Dynamic\" field=\"1\" value=\"0\" full=\"false\" /><offset type=\"Dynamic\" "
				+ "field=\"6\" value=\"-1\" full=\"false\" /></timespan>"));
		// opening it (the editor refreshes at once) and changing the span keep "Jahr aktuell"
		assertEquals("Jahr aktuell", edit.followingName("Jahr aktuell"));
		edit.getStartOption().setSelector(item(0, MONTHS, true));
		assertEquals("Jahr aktuell", edit.followingName("Jahr aktuell"));
	}

	@Test
	void aGeneratedNameFollowsTheSpan() {
		CalendarEdit edit = new CalendarEdit(null); // a new element: no name yet
		edit.getStartOption().setSelector(item(7, DAYS, false));
		edit.getEndOption().setSelector(TODAY);
		assertEquals("D[last 7 Days - today]", edit.followingName(null));
		edit.getStartOption().setSelector(item(30, DAYS, false));
		assertEquals("D[last 30 Days - today]", edit.followingName("D[last 7 Days - today]"));
		// renamed by the user: stays
		edit.getStartOption().setSelector(item(14, DAYS, false));
		assertEquals("Zwei Wochen", edit.followingName("Zwei Wochen"));
	}
}
