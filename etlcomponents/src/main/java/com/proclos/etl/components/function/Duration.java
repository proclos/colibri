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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalUnit;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class Duration extends Function {

	private static enum Units {
		SECONDS, MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS
	}

	private String sourceformat;
	private Units unit;

	private ZonedDateTime getDateTime(IColumn column) throws FunctionException {
		Object value = column.getValue();
		if (value instanceof ZonedDateTime) {
			return (ZonedDateTime) value;
		}
		if (value instanceof java.sql.Timestamp) {
			return ((java.sql.Timestamp) value).toLocalDateTime().atZone(ZoneOffset.UTC);
		}
		if (value instanceof java.sql.Date) {
			return ((java.sql.Date) value).toLocalDate().atStartOfDay(ZoneOffset.UTC);
		}
		if (value instanceof LocalDateTime) {
			return ((LocalDateTime) value).atZone(ZoneOffset.UTC);
		}
		if (value instanceof LocalDate) {
			return ((LocalDate) value).atStartOfDay(ZoneOffset.UTC);
		}
		DateTimeFormatter dtf = DateTimeFormatter.ofPattern(sourceformat);
		String s = column.getValueAsString();
		try {
			return LocalDateTime.parse(s, dtf).atZone(ZoneOffset.UTC);
		} catch (DateTimeParseException e) {
			try {
				return LocalDate.parse(s, dtf).atStartOfDay(ZoneOffset.UTC);
			} catch (DateTimeParseException ex) {
				throw new FunctionException(column.getName(), s, ex.getMessage());
			}
		}
	}

	private TemporalUnit getTemporalUnit() {
		switch (unit) {
		case SECONDS:
			return ChronoUnit.SECONDS;
		case MINUTES:
			return ChronoUnit.MINUTES;
		case HOURS:
			return ChronoUnit.HOURS;
		case DAYS:
			return ChronoUnit.DAYS;
		case WEEKS:
			return ChronoUnit.WEEKS;
		case MONTHS:
			return ChronoUnit.MONTHS;
		case YEARS:
			return ChronoUnit.YEARS;
		default:
			return ChronoUnit.DAYS;
		}
	}

	private long calculateDuration(ZonedDateTime start, ZonedDateTime end) {
		return getTemporalUnit().between(start, end);
	}

	private String calculateNewDate(ZonedDateTime zdt, int amount) {
		ZonedDateTime result = zdt.plus(amount, getTemporalUnit());
		return result.format(DateTimeFormatter.ofPattern(sourceformat));
	}

	protected Object transform(Row values) throws FunctionException {
		ZonedDateTime s = getDateTime(values.getColumn(0));
		ZonedDateTime toCal = null;
		boolean isAdd = false;
		try {
			toCal = getDateTime(values.getColumn(1));
		} catch (FunctionException fex) {
			isAdd = true;
		}

		if (isAdd) {
			int amount;
			try {
				amount = Integer.parseInt(values.getColumn(1).getValueAsString());
			} catch (NumberFormatException e) {
				throw new FunctionException("Value " + values.getColumn(1).getValueAsString() + " is not a valid date nor a numerical value.");
			}
			return calculateNewDate(s, amount);
		} else {
			return calculateDuration(s, toCal);
		}
	}

	public Class<?> getValueType() {
		return String.class;
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(2, false);
	}

	protected void validateParameters() throws ConfigurationException {
		sourceformat = getParameter("sourceformat", getParameter("format", "yyyy-MM-dd"));
		String unitString = getParameter("unit", "seconds");
		try {
			unit = Units.valueOf(unitString.toUpperCase());
		} catch (Exception e) {
			throw new ConfigurationException("Parameter unit has to be set to either SECONDS, MINUTES, HOURS, DAYS or YEARS", e);
		}
	}

}
