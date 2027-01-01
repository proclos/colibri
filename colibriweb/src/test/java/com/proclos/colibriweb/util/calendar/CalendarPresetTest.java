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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/**
 * The time selection's presets. Those for closed periods end with the period, not today: "-1 Day" is yesterday, "-1
 * FM" the previous month.
 */
class CalendarPresetTest {

	private static CalendarCalculator preset(String preset, LocalDate today) {
		CalendarEdit edit = new CalendarEdit(null);
		assertTrue(edit.setPreset(preset));
		return edit.calculate(today);
	}

	private static void assertPreset(String preset, LocalDate today, LocalDate start, LocalDate end) {
		CalendarCalculator span = preset(preset, today);
		assertEquals(start, span.getStart(), preset + " start");
		assertEquals(end, span.getEnd(), preset + " end");
	}

	@Test
	void lastDayIsYesterday() {
		assertPreset(CalendarEdit.PRESET1D, MONDAY, d(2026, 11, 29), d(2026, 11, 29));
		assertPreset(CalendarEdit.PRESET1D, d(2026, 1, 1), d(2025, 12, 31), d(2025, 12, 31));
	}

	@Test
	void last7DaysAreTheSevenDaysUpToYesterday() {
		// until 2026-11-30: 23.11. - 30.11., 8 days
		assertPreset(CalendarEdit.PRESET7D, MONDAY, d(2026, 11, 23), d(2026, 11, 29));
		assertPreset(CalendarEdit.PRESET7D, d(2027, 1, 1), d(2026, 12, 25), d(2026, 12, 31));
	}

	@Test
	void last30DaysAreThirtyDaysUpToYesterday() {
		assertPreset(CalendarEdit.PRESET30D, MONDAY, d(2026, 10, 31), d(2026, 11, 29));
		assertPreset(CalendarEdit.PRESET30D, d(2024, 3, 1), d(2024, 1, 31), d(2024, 2, 29));
	}

	@Test
	void lastFullMonthIsTheClosedPreviousMonth() {
		assertPreset(CalendarEdit.PRESET1FM, MONDAY, d(2026, 10, 1), d(2026, 10, 31));
		assertPreset(CalendarEdit.PRESET1FM, d(2026, 3, 31), d(2026, 2, 1), d(2026, 2, 28));
		assertPreset(CalendarEdit.PRESET1FM, d(2024, 3, 31), d(2024, 2, 1), d(2024, 2, 29));
		assertPreset(CalendarEdit.PRESET1FM, d(2026, 1, 15), d(2025, 12, 1), d(2025, 12, 31));
	}

	@Test
	void anUnknownPresetIsRefused() {
		assertFalse(new CalendarEdit(null).setPreset("last week"));
	}

	@Test
	void theCurrentDayIsTheDefault() {
		CalendarCalculator calculator = new CalendarCalculator(CalendarEdit.yesterdayStart(), CalendarEdit.yesterdayEnd(), null);
		calculator.calculate();
		assertEquals(LocalDate.now().minusDays(1), calculator.getStart());
	}
}
