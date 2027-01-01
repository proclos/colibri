package com.proclos.colibriweb.util.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/**
 * A stored time element in the legacy format with "Past to Current" selected: from a fixed date to today. From
 * 2026-04-13 to 2026-11-30 the start date was not read and the span was today only (stored elements of exports and dashboards).
 */
class CalendarLegacyPastToCurrentTest {

	/** As stored for "D*[01.01.2023 - today]". */
	private static final String STORED = """
			<calendar>
			  <dateOption selected="false" label="Date">
			    <fromOption type="date" selected="true" label="from" date="17.03.2023" />
			    <toOption type="date" selected="false" label="to" date="17.03.2023" />
			    <beforeOption type="time" selected="false" label="Before that" field="6" value="7" full="false" />
			    <afterOption type="time" selected="false" label="After that" field="6" value="7" full="false" />
			  </dateOption>
			  <monthOption type="month" selected="false" label="Month">
			    <fromOption type="month" selected="true" label="from" month="2" year="2023" />
			    <toOption type="month" selected="false" label="to" month="2" year="2023" />
			  </monthOption>
			  <yearOption selected="false" label="Year">
			    <fromOption type="year" selected="true" label="from" year="2023" />
			    <toOption type="year" selected="false" label="to" year="2023" />
			  </yearOption>
			  <currentDateOption selected="false" label="Current Date">
			    <fromOption type="date" selected="true" label="today" date="17.03.2023" />
			    <toOption type="date" selected="false" label="to" date="17.03.2023" />
			    <beforeOption type="time" selected="false" label="before that" field="6" value="7" full="false" />
			    <afterOption type="time" selected="true" label="after that" field="1" value="2" full="false" />
			  </currentDateOption>
			  <currentPastOption selected="true" label="Past to Current">
			    <fromOption type="date" selected="true" label="from" date="01.01.2023" />
			    <toOption type="date" selected="true" label="until today" date="17.03.2023" />
			  </currentPastOption>
			</calendar>
			""";

	private static CalendarCalculator span(String xml) throws Exception {
		Element config = XMLUtil.stringTojdom(xml);
		return new CalendarEdit(null, config).calculate(CalendarLegacyConfigTest.MONDAY);
	}

	@Test
	void pastToCurrentRunsFromTheStoredDateToToday() throws Exception {
		CalendarCalculator span = span(STORED);
		assertEquals(LocalDate.of(2023, 1, 1), span.getStart());
		assertEquals(CalendarLegacyConfigTest.MONDAY, span.getEnd());
		assertEquals("D[01.01.2023 - today]", span.getName());
	}
}
