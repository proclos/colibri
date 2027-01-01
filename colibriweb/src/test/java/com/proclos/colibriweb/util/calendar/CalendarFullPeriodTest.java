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

import static com.proclos.colibriweb.util.calendar.CalendarLegacyConfigTest.d;
import static com.proclos.colibriweb.util.calendar.CalendarTimespanConfigTest.NO_OFFSET;
import static com.proclos.colibriweb.util.calendar.CalendarTimespanConfigTest.dynamic;
import static com.proclos.colibriweb.util.calendar.CalendarTimespanConfigTest.timespan;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Full periods of time spans follow the time dimension's calendar (plan calendar-core §5): years and quarters its fiscal
 * year, weeks its first day of the week where it sets one, else Monday as always.
 */
class CalendarFullPeriodTest {

	static CalendarModel calendar(String options, String levels) throws Exception {
		CalendarExtractConfigurator c = new CalendarExtractConfigurator();
		c.setXML(XMLUtil.stringTojdom("<extract name=\"T\" type=\"Calendar\"><options><language>de</language>" + options + "</options><levels>"
				+ levels + "</levels></extract>"), new ArrayList<>());
		c.configure();
		return CalendarModel.of(c).forTimeSpans();
	}

	static final String DAYS = "<years><start>2024</start><end>2028</end><pattern>yyyy</pattern></years><months><pattern>MM.yyyy</pattern></months>"
			+ "<days><pattern>dd.MM.yyyy</pattern></days>";

	static void assertSpan(String xml, LocalDate today, CalendarModel calendar, LocalDate start, LocalDate end) throws Exception {
		CalendarEdit edit = new CalendarEdit(null, XMLUtil.stringTojdom(xml));
		assertEquals(List.of(), edit.getWarnings());
		CalendarCalculator span = edit.calculate(today, calendar);
		assertEquals(start, span.getStart(), "start");
		assertEquals(end, span.getEnd(), "end");
	}

	static final LocalDate TODAY = d(2026, 11, 30); // a Monday

	@Test
	void stageCalendarsChangeNothing() throws Exception {
		// as on stage: no week start, no offset; the same spans as without a dimension
		CalendarModel stage = calendar("", DAYS);
		String lastFullWeek = timespan(dynamic("start", 3, 1, true), dynamic("end", 3, -1, true), NO_OFFSET);
		assertSpan(lastFullWeek, TODAY, stage, d(2026, 11, 23), d(2026, 11, 29));
		assertSpan(lastFullWeek, TODAY, CalendarModel.iso(), d(2026, 11, 23), d(2026, 11, 29));
		String currentYear = timespan(dynamic("start", 1, 0, true), dynamic("end", 1, 0, true), NO_OFFSET);
		assertSpan(currentYear, TODAY, stage, d(2026, 1, 1), d(2026, 12, 31));
		String lastFullMonth = timespan(dynamic("start", 2, 1, true), dynamic("end", 2, -1, true), NO_OFFSET);
		assertSpan(lastFullMonth, TODAY, stage, d(2026, 10, 1), d(2026, 10, 31));
	}

	@Test
	void weeksFromTheCalendarsFirstDay() throws Exception {
		String lastFullWeek = timespan(dynamic("start", 3, 1, true), dynamic("end", 3, -1, true), NO_OFFSET);
		assertSpan(lastFullWeek, TODAY, calendar("<firstDayOfWeek>sunday</firstDayOfWeek>", DAYS), d(2026, 11, 22), d(2026, 11, 28));
		String thisWeek = timespan(dynamic("start", 3, 0, true), dynamic("end", 3, 0, true), NO_OFFSET);
		assertSpan(thisWeek, TODAY, calendar("<firstDayOfWeek>sunday</firstDayOfWeek>", DAYS), d(2026, 11, 29), d(2026, 12, 5));
		assertSpan(thisWeek, TODAY, calendar("", DAYS), d(2026, 11, 30), d(2026, 12, 6));
	}

	@Test
	void fiscalYears() throws Exception {
		CalendarModel fy = calendar("<monthsOffset>3</monthsOffset>", DAYS); // the year 2026 runs April 2026 to March 2027
		String currentYear = timespan(dynamic("start", 1, 0, true), dynamic("end", 1, 0, true), NO_OFFSET);
		assertSpan(currentYear, TODAY, fy, d(2026, 4, 1), d(2027, 3, 31));
		assertSpan(currentYear, d(2027, 2, 10), fy, d(2026, 4, 1), d(2027, 3, 31));
		String lastFullYear = timespan(dynamic("start", 1, 1, true), dynamic("end", 1, -1, true), NO_OFFSET);
		assertSpan(lastFullYear, TODAY, fy, d(2025, 4, 1), d(2026, 3, 31));
		String yearToYesterday = timespan(dynamic("start", 1, 0, true), dynamic("end", 1, 0, false), dynamic("offset", 6, -1, false));
		assertSpan(yearToYesterday, TODAY, fy, d(2026, 4, 1), d(2026, 11, 29));
		String fixedYear = timespan("<start type=\"Years\" year=\"2025\" />", "<end type=\"Years\" year=\"2025\" />", NO_OFFSET);
		assertSpan(fixedYear, TODAY, fy, d(2025, 4, 1), d(2026, 3, 31));
		assertSpan(fixedYear, TODAY, calendar("", DAYS), d(2025, 1, 1), d(2025, 12, 31));
		// months are not shifted
		String lastFullMonth = timespan(dynamic("start", 2, 1, true), dynamic("end", 2, -1, true), NO_OFFSET);
		assertSpan(lastFullMonth, TODAY, fy, d(2026, 10, 1), d(2026, 10, 31));
	}
}
