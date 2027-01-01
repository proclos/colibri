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

package com.proclos.etl.core.util;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.proclos.etl.core.component.ConfigurationException;

public class DateFormatUtil {

	private static enum Weekdays {
		sunday, monday, tuesday, wednesday, thursday, friday, saturday
	}

	private Pattern substringInSingleQuotesPattern = Pattern.compile("'.+?'");

	private record FormatterKey(String format, Locale locale) {
	}

	/** The formatters of the formats without symbols of our own; one of these formats holds for many values. */
	private final Map<FormatterKey, DateTimeFormatter> formatters = new ConcurrentHashMap<>();

	public DateFormatUtil() {
	}

	// Returns the custom "week zero" number: maps year-boundary week edge cases to
	// a continuous numbering where late-December W1/W2 days become 53/54,
	// and early-January days belonging to the prior year's last week become 0.
	private int getWeekZero(ZonedDateTime zdt, WeekFields weekFields) {
		int weekOfYear = zdt.get(weekFields.weekOfWeekBasedYear());
		int month = zdt.getMonthValue();
		if (month == 12 && weekOfYear <= 2) {
			return (zdt.getDayOfYear() == 366 ? 53 : 52) + weekOfYear;
		}
		if (month == 1 && weekOfYear >= 52) {
			return 0;
		}
		return weekOfYear;
	}

	/** Replaces searchSymbol (regex) with targetSymbol in source, skipping single-quoted literals. */
	public String replaceSymbol(String searchSymbol, String targetSymbol, String source) {
		Matcher matcher = substringInSingleQuotesPattern.matcher(source);
		StringBuilder sb = new StringBuilder();
		int pos = 0;
		while (matcher.find(pos)) {
			String substring = source.substring(pos, matcher.start());
			sb.append(substring.replaceAll(searchSymbol, targetSymbol));
			sb.append(matcher.group());
			pos = matcher.end();
		}
		String substring = source.substring(pos);
		sb.append(substring.replaceAll(searchSymbol, targetSymbol));
		return sb.toString();
	}

	public boolean containsSymbol(String searchSymbol, String source) {
		return (!source.equals(replaceSymbol(searchSymbol, "", source)));
	}

	/**
	 * Formats zdt using custom pre-processing for q/Q/v/w/W/Y before delegating to DateTimeFormatter: q=half-year, Q=quarter, v=week-zero, w=week-of-year, W=week-of-month,
	 * Y=week-based-year — all computed via the given weekFields.
	 */
	public String format(ZonedDateTime zdt, String format, Locale locale, WeekFields weekFields) {
		FormatterKey key = new FormatterKey(format, locale);
		DateTimeFormatter kept = formatters.get(key);
		if (kept != null) {
			return kept.format(zdt);
		}
		if (!containsSymbol("[qQvwWY]", format)) {
			DateTimeFormatter formatter = DateTimeFormatter.ofPattern(format, locale);
			formatters.put(key, formatter);
			return formatter.format(zdt);
		}
		if (containsSymbol("q", format)) {
			int halfYear = (zdt.getMonthValue() - 1) / 6 + 1;
			format = replaceSymbol("qq", halfYear < 10 ? "0" + halfYear : String.valueOf(halfYear), format);
			format = replaceSymbol("q", String.valueOf(halfYear), format);
		}
		if (containsSymbol("Q", format)) {
			int quarter = (zdt.getMonthValue() - 1) / 3 + 1;
			format = replaceSymbol("QQ", quarter < 10 ? "0" + quarter : String.valueOf(quarter), format);
			format = replaceSymbol("Q", String.valueOf(quarter), format);
		}
		if (containsSymbol("v", format)) {
			int wz = getWeekZero(zdt, weekFields);
			format = replaceSymbol("vv", wz < 10 ? "0" + wz : String.valueOf(wz), format);
			format = replaceSymbol("v", String.valueOf(wz), format);
		}
		if (containsSymbol("W", format)) {
			int weekOfMonth = zdt.get(weekFields.weekOfMonth());
			format = replaceSymbol("W", String.valueOf(weekOfMonth), format);
		}
		if (containsSymbol("w", format)) {
			int weekOfYear = zdt.get(weekFields.weekOfWeekBasedYear());
			format = replaceSymbol("ww", weekOfYear < 10 ? "0" + weekOfYear : String.valueOf(weekOfYear), format);
			format = replaceSymbol("w", String.valueOf(weekOfYear), format);
		}
		if (containsSymbol("Y", format)) {
			int weekYear = zdt.get(weekFields.weekBasedYear());
			format = replaceSymbol("YYYY", String.format("%04d", weekYear), format);
			format = replaceSymbol("YYY", String.format("%03d", weekYear % 1000), format);
			format = replaceSymbol("YY", String.format("%02d", weekYear % 100), format);
			format = replaceSymbol("Y", String.valueOf(weekYear), format);
		}
		return DateTimeFormatter.ofPattern(format, locale).format(zdt);
	}

	public String format(ZonedDateTime zdt, String format, Locale locale) {
		return format(zdt, format, locale, WeekFields.of(locale));
	}

	public WeekFields getWeekFields(DayOfWeek firstDayOfWeek, int minimalDaysInFirstWeek) {
		return WeekFields.of(firstDayOfWeek, minimalDaysInFirstWeek);
	}

	/** Maps a day-of-week name (e.g. "monday") to a DayOfWeek. */
	public DayOfWeek getWeekday(String day) throws ConfigurationException {
		try {
			switch (Weekdays.valueOf(day)) {
			case sunday:
				return DayOfWeek.SUNDAY;
			case monday:
				return DayOfWeek.MONDAY;
			case tuesday:
				return DayOfWeek.TUESDAY;
			case wednesday:
				return DayOfWeek.WEDNESDAY;
			case thursday:
				return DayOfWeek.THURSDAY;
			case friday:
				return DayOfWeek.FRIDAY;
			case saturday:
				return DayOfWeek.SATURDAY;
			default:
				return DayOfWeek.MONDAY;
			}
		} catch (IllegalArgumentException e) {
			throw new ConfigurationException("Illegal day of week " + day, e);
		}
	}

	/** Returns the lowercase English name for a 1-based Weekdays ordinal index. */
	public String getWeekdayName(int dayIndex) throws ConfigurationException {
		try {
			return Weekdays.values()[dayIndex - 1].toString();
		} catch (Exception e) {
			throw new ConfigurationException("Illegal day of week " + dayIndex, e);
		}
	}

}
