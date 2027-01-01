/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQueries;
import java.time.temporal.WeekFields;
import java.util.Locale;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.DateFormatUtil;

public class DateFormat extends Function {

	private String sourceformat;
	private String targetformat;
	private Locale locale = Locale.getDefault();
	private DateFormatUtil formater = new DateFormatUtil();
	private DateTimeFormatter sourceFormatter; // built with the first text to read
	private WeekFields weekFields;
	private ZoneId zoneId = ZoneId.systemDefault();
	private boolean ignoreErrors;

	@SuppressWarnings("unused")
	private static final Logger log = LogManager.getLogger(DateFormat.class);

	public Object transform(Row input) throws FunctionException {
		try {
			Object dateValue = input.getColumn(0).getValue();
			if (dateValue != null) {
				ZonedDateTime zdt;
				if (dateValue instanceof java.sql.Date) { // before java.util.Date: it has no time, its toInstant() fails
					zdt = ((java.sql.Date) dateValue).toLocalDate().atStartOfDay(zoneId);
				} else if (dateValue instanceof java.sql.Time) {
					zdt = ((java.sql.Time) dateValue).toLocalTime().atDate(LocalDate.now()).atZone(zoneId);
				} else if (dateValue instanceof java.util.Date) { // with java.sql.Timestamp
					zdt = ((java.util.Date) dateValue).toInstant().atZone(zoneId);
				} else if (dateValue instanceof java.util.Calendar) {
					zdt = ((java.util.Calendar) dateValue).toInstant().atZone(zoneId);
				} else if (dateValue instanceof java.time.Instant) {
					zdt = ((java.time.Instant) dateValue).atZone(zoneId);
				} else if (dateValue instanceof ZonedDateTime) {
					zdt = (ZonedDateTime) dateValue;
				} else if (dateValue instanceof OffsetDateTime) {
					zdt = ((OffsetDateTime) dateValue).atZoneSameInstant(zoneId);
				} else if (dateValue instanceof LocalDateTime) {
					zdt = ((LocalDateTime) dateValue).atZone(zoneId);
				} else if (dateValue instanceof LocalDate) {
					zdt = ((LocalDate) dateValue).atStartOfDay(zoneId);
				} else {
					if (sourceFormatter == null) {
						sourceFormatter = DateTimeFormatter.ofPattern(sourceformat, locale);
					}
					zdt = parse(dateValue.toString());
				}
				return formater.format(zdt, targetformat, locale, weekFields);
			}
			return dateValue;
		} catch (Exception e) {
			if (!ignoreErrors) {
				throw new FunctionException(input.getColumn(0).getName(), input.getColumn(0).getValueAsString(), e.getMessage());
			} else {
				return null;
			}
		}
	}

	/** A date and time, a date, or only its year or year and month: then the first day of it. */
	private ZonedDateTime parse(String text) {
		TemporalAccessor parsed = sourceFormatter.parse(text);
		LocalDate date = parsed.query(TemporalQueries.localDate());
		if (date == null && parsed.isSupported(ChronoField.YEAR) && !formater.containsSymbol("[dDEecFwWYQqgG]", sourceformat)) { // no part of the date is ignored
			date = LocalDate.of(parsed.get(ChronoField.YEAR), parsed.isSupported(ChronoField.MONTH_OF_YEAR) ? parsed.get(ChronoField.MONTH_OF_YEAR) : 1, 1);
		}
		if (date == null) {
			date = LocalDate.from(parsed); // says what is missing
		}
		LocalTime time = parsed.query(TemporalQueries.localTime());
		return (time == null ? date.atStartOfDay() : date.atTime(time)).atZone(zoneId);
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

	protected void validateParameters() throws ConfigurationException {
		sourceformat = getParameter("sourceformat", "yyyy-MM-dd");
		sourceFormatter = null;
		targetformat = getParameter("targetformat", "yyyy-MM-dd");
		String language = getParameter("language", null);
		if (language != null) {
			locale = new Locale(language);
		}
		weekFields = WeekFields.of(locale);
		DayOfWeek defaultFirstDay = weekFields.getFirstDayOfWeek();
		int defaultMinDays = weekFields.getMinimalDaysInFirstWeek();

		String firstDayString = getParameter("firstDayOfWeek", "");
		DayOfWeek firstDay = defaultFirstDay;
		if (!firstDayString.isEmpty() && !firstDayString.equalsIgnoreCase("Standard")) {
			try {
				// Integer values only allowed for 5.0 backwards compatibility
				int idx = Integer.parseInt(firstDayString);
				// Calendar-style: 1=Sunday,2=Monday,...,7=Saturday → DayOfWeek
				firstDay = DayOfWeek.of(idx == 1 ? 7 : idx - 1);
			} catch (NumberFormatException e) {
				firstDay = new DateFormatUtil().getWeekday(firstDayString);
			}
		}
		int minDays = Integer.parseInt(getParameter("minimalDaysInWeek", String.valueOf(defaultMinDays)));
		weekFields = WeekFields.of(firstDay, minDays);
		ignoreErrors = getParameter("ignoreErrors", "false").equalsIgnoreCase("true");
		checkPattern("sourceformat", () -> DateTimeFormatter.ofPattern(sourceformat, locale));
		checkPattern("targetformat", () -> formater.format(ZonedDateTime.now(), targetformat, locale, weekFields));
	}

	/** An invalid pattern is refused at the start: it would empty every row. */
	private void checkPattern(String option, Runnable use) throws ConfigurationException {
		try {
			use.run();
		} catch (RuntimeException e) {
			throw new ConfigurationException("Invalid " + option + " " + ("sourceformat".equals(option) ? sourceformat : targetformat) + " in function " + getName() + ": " + e.getMessage(), e);
		}
	}

}
