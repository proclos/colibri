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
package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** A time-to-date hierarchy whose reference level is not in the calendar: before, it was left out, and only the log said so. */
class CalendarTimeToDateTest {

	private static TestProject calendar(String name, String reference) throws Exception {
		return new TestProject(name, "<extract name=\"C\" type=\"Calendar\"><options><language>en</language></options><levels><years><start>2026</start><end>2026</end><pattern>yyyy</pattern></years>"
				+ "<months><start>1</start><end>3</end><pattern>yyyy-MM</pattern><timetodate><pattern>yyyy-MM 'YTD'</pattern><referenceLevel>" + reference
				+ "</referenceLevel><mode>timeToDate</mode></timetodate></months></levels></extract>");
	}

	@Test
	void timeToDateWithinALevelTheCalendarHas() throws Exception {
		List<String> rows = calendar("calendar-ttd", "years").rows("extracts.C");
		assertTrue(rows.stream().anyMatch(r -> r.contains("2026-03 YTD") && r.contains("2026-01")), rows.toString());
	}

	@Test
	void timeToDateWithinALevelItDoesNotHave() throws Exception {
		String reason = calendar("calendar-ttd-error", "quarters").fails("extracts.C");
		assertTrue(reason.contains("reference level quarters"), reason);
	}
}
