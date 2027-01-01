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

package com.proclos.etl.components.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.proclos.etl.components.config.extract.CalendarExtractConfigurator;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.LevelDescriptor;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Levels;
import com.proclos.etl.components.config.extract.CalendarExtractConfigurator.Options;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.util.DateFormatUtil;

/**
 * The rules of one calendar, as a {@code Calendar} extract configures it: its week rules, the names its elements get, the
 * date an element name stands for, and the periods (year, half-year, quarter, month, week) that contain a date. The one
 * place for these rules: the {@code Calendar} extract builds its tree with it, and KJUB's time elements choose their
 * elements with it from the configuration the dimension load stored ({@code resource/doc-internal/plans/calendar-core.md}).
 * <p>
 * <b>Fiscal years.</b> {@code monthsOffset} shifts the year by that many months, but only through the level
 * {@code months}: the generator places the month {@code m + offset} under the year that starts with month {@code m}.
 * A year, half-year or quarter element is named from its unshifted first day (the fiscal year 2026 with offset 3 runs
 * from April 2026 to March 2027 and is named "2026"). Without a months level the offset has no effect on the tree, and
 * so none here ({@link #fiscalOffset()}).
 * <p>
 * Immutable; safe to share between threads.
 */
public final class CalendarModel {

	/** The units of {@link #period}. */
	public enum Unit {
		YEARS, HALFYEARS, QUARTERS, MONTHS, WEEKS, DAYS
	}

	/** The first and the last day of a period, both included. */
	public record Period(LocalDate first, LocalDate last) {
		public boolean contains(LocalDate date) {
			return !date.isBefore(first) && !date.isAfter(last);
		}
	}

	/** The pattern symbols {@code O<symbol>}: the symbol of the date shifted back by the months offset. */
	private static final String[] OFFSET_SYMBOLS = { "yyyy", "yy", "Q", "q", "MM", "M" };

	private final DateFormatUtil formatter = new DateFormatUtil();
	private final Locale locale;
	private final ZoneId zone;
	private final WeekFields weekFields;
	private final int monthsOffset;
	private final int fiscalOffset;
	/** Whether the calendar's XML sets {@code firstDayOfWeek} (the configurator fills in the language's default otherwise). */
	private final boolean firstDayConfigured;
	private final Integer minDaysInWeek;
	private final List<LevelDescriptor> levels;
	private final Map<Levels, LevelDescriptor> byName = new EnumMap<>(Levels.class);
	private Map<Levels, Map<String, LocalDate>> dates; // lazily, see dateOf

	private CalendarModel(Locale locale, ZoneId zone, DayOfWeek firstDayOfWeek, boolean firstDayConfigured, Integer minDaysInWeek, int monthsOffset,
			List<LevelDescriptor> levels) {
		this.locale = locale;
		this.zone = zone;
		this.firstDayConfigured = firstDayConfigured;
		this.minDaysInWeek = minDaysInWeek;
		this.weekFields = WeekFields.of(firstDayOfWeek != null ? firstDayOfWeek : WeekFields.of(locale).getFirstDayOfWeek(),
				minDaysInWeek != null ? minDaysInWeek : WeekFields.of(locale).getMinimalDaysInFirstWeek());
		this.monthsOffset = monthsOffset;
		this.levels = Collections.unmodifiableList(levels);
		for (LevelDescriptor level : levels) {
			byName.putIfAbsent(level.getName(), level);
		}
		this.fiscalOffset = byName.containsKey(Levels.months) ? monthsOffset : 0;
	}

	/** The model of a configured {@code Calendar} extract (or of the configuration a time dimension's metadata holds). */
	public static CalendarModel of(CalendarExtractConfigurator configurator) throws ConfigurationException {
		Options options = configurator.getOptions();
		org.jdom2.Element o = configurator.getXML().getChild("options");
		String firstDay = o != null ? o.getChildTextTrim("firstDayOfWeek") : null;
		return of(options, configurator.getLevels(options), firstDay != null && !firstDay.isEmpty() && !firstDay.equalsIgnoreCase("Standard"));
	}

	/**
	 * The model of options and levels as the configurator gives them ({@code getOptions} fills in the language's first day
	 * of the week where the calendar sets none: say with {@code firstDayConfigured} whether it did).
	 */
	public static CalendarModel of(Options options, List<LevelDescriptor> levels, boolean firstDayConfigured) {
		return new CalendarModel(options.getLocale(), options.getZoneId(), options.getFirstDayOfWeek(), firstDayConfigured, options.getMinDaysInWeek(),
				options.getMonthsOffset() != null ? options.getMonthsOffset() : 0, levels);
	}

	/**
	 * A model without a calendar: calendar years, weeks from Monday (ISO), the JVM's zone, no levels. For a time span that
	 * is calculated without a dimension (the editor before one is chosen, tests).
	 */
	public static CalendarModel iso() {
		return new CalendarModel(Locale.ROOT, ZoneId.systemDefault(), DayOfWeek.MONDAY, true, 4, 0, List.of());
	}

	/**
	 * The model KJUB's time spans count full weeks with: this one where the calendar sets {@code firstDayOfWeek}, else the
	 * same with weeks from Monday, as KJUB always counted them (the language's default week starts on Sunday, see
	 * {@code extracts.md}; 2026-12-03, plan calendar-core §10 (a)).
	 */
	public CalendarModel forTimeSpans() {
		return firstDayConfigured ? this : new CalendarModel(locale, zone, DayOfWeek.MONDAY, true, minDaysInWeek, monthsOffset, levels);
	}

	/** Whether the calendar sets the first day of the week itself (option {@code firstDayOfWeek}). */
	public boolean hasFirstDayOfWeek() {
		return firstDayConfigured;
	}

	public Locale locale() {
		return locale;
	}

	/** The zone the calendar's elements are generated in (option {@code timezone}, default UTC); not the zone of "today". */
	public ZoneId zone() {
		return zone;
	}

	/** The week rules: first day of the week and minimal days in week 1, from the options or the language's convention. */
	public WeekFields weekFields() {
		return weekFields;
	}

	/** The option {@code monthsOffset} as configured. */
	public int monthsOffset() {
		return monthsOffset;
	}

	/** The months offset the tree follows: {@link #monthsOffset()} with a months level, else 0 (see the class comment). */
	public int fiscalOffset() {
		return fiscalOffset;
	}

	/** The configured levels, from the root down. */
	public List<LevelDescriptor> levels() {
		return levels;
	}

	/** The level of this name, or null if the calendar has none. */
	public LevelDescriptor level(Levels name) {
		return byName.get(name);
	}

	/**
	 * The level time spans are built from: days if the calendar has them, else the deepest level above days; a calendar
	 * whose first level below days comes before any days level returns that level (as {@code OlapTimeUtil} always did).
	 */
	public LevelDescriptor deepest() {
		if (levels.isEmpty()) {
			return null;
		}
		LevelDescriptor target = levels.get(0);
		for (LevelDescriptor d : levels) {
			if (d.getName().ordinal() > target.getName().ordinal()) {
				target = d;
			}
			if (d.getName().equals(Levels.days)) {
				return d;
			}
			if (d.getName().ordinal() > Levels.days.ordinal()) {
				return target;
			}
		}
		return target;
	}

	/** The first day of the calendar: the first year's first (fiscal) day; without a years level the current year's. */
	public LocalDate firstDay() {
		LevelDescriptor years = byName.get(Levels.years);
		int year = years != null ? years.getStart() : ZonedDateTime.now(zone).getYear();
		return LocalDate.of(year, 1, 1).plusMonths(fiscalOffset);
	}

	/** The last day of the calendar: the last year's last (fiscal) day; without a years level the current year's. */
	public LocalDate lastDay() {
		LevelDescriptor years = byName.get(Levels.years);
		int year = years != null ? years.getEnd() : ZonedDateTime.now(zone).getYear();
		return LocalDate.of(year + 1, 1, 1).plusMonths(fiscalOffset).minusDays(1);
	}

	/**
	 * Formats a point in time with a calendar pattern: the symbols of {@link DateFormatUtil} with this calendar's week rules,
	 * and the fiscal symbols {@code Oyyyy}, {@code Oyy}, {@code OQ}, {@code Oq}, {@code OMM}, {@code OM} (the date shifted
	 * back by {@link #monthsOffset()}). A pattern that can't format gives "invalid". The names and attribute values of the
	 * calendar's elements are made with it.
	 */
	public String format(ZonedDateTime zdt, String pattern, Locale patternLocale) {
		if (monthsOffset != 0) {
			ZonedDateTime shifted = zdt.plusMonths(-monthsOffset);
			for (String symbol : OFFSET_SYMBOLS) {
				pattern = formatter.replaceSymbol("O" + symbol, formatter.format(shifted, symbol, patternLocale, weekFields), pattern);
			}
		}
		try {
			return formatter.format(zdt, pattern, patternLocale, weekFields);
		} catch (Exception e) {
			return "invalid";
		}
	}

	/**
	 * The name of the element of {@code level} that holds {@code date}, as the generator names it (without the renaming of a
	 * name that is taken already, which a sound pattern never needs). Levels root to days.
	 */
	public String nameOf(LevelDescriptor level, LocalDate date) {
		return format(nodeDate(level.getName(), date).atStartOfDay(zone), level.getPattern(), level.getLocale());
	}

	/** The date the generator gives the element of {@code level} that holds {@code date}: the date its name is formatted from. */
	LocalDate nodeDate(Levels level, LocalDate date) {
		switch (level) {
		case years:
			return period(Unit.YEARS, date).first().minusMonths(fiscalOffset);
		case halfyears:
			return period(Unit.HALFYEARS, date).first().minusMonths(fiscalOffset);
		case quarters:
			return period(Unit.QUARTERS, date).first().minusMonths(fiscalOffset);
		case months:
			return date.withDayOfMonth(1);
		case weeks: {
			// a week starts on the first day of the week, but not before the period above it starts
			LocalDate start = period(Unit.WEEKS, date).first();
			LocalDate above = aboveWeeks(date);
			return above != null && start.isBefore(above) ? above : start;
		}
		case days:
			return date;
		default:
			throw new IllegalArgumentException("Level " + level + " has no date of its own here (levels root to days)");
		}
	}

	/** The first day of the period above the weeks level that holds {@code date}, or null without one (weeks below the root). */
	private LocalDate aboveWeeks(LocalDate date) {
		if (byName.containsKey(Levels.months)) {
			return date.withDayOfMonth(1);
		}
		if (byName.containsKey(Levels.quarters)) {
			return period(Unit.QUARTERS, date).first();
		}
		if (byName.containsKey(Levels.halfyears)) {
			return period(Unit.HALFYEARS, date).first();
		}
		if (byName.containsKey(Levels.years)) {
			return period(Unit.YEARS, date).first();
		}
		return null;
	}

	/**
	 * The first day an element name of {@code level} stands for, for the days from {@link #firstDay()} to {@link #lastDay()};
	 * empty for a name the calendar does not make. The inverse of {@link #nameOf}, whatever the pattern.
	 */
	public Optional<LocalDate> dateOf(LevelDescriptor level, String name) {
		Map<String, LocalDate> names = dates().get(level.getName());
		return names == null ? Optional.empty() : Optional.ofNullable(names.get(name));
	}

	private synchronized Map<Levels, Map<String, LocalDate>> dates() {
		if (dates == null) {
			Map<Levels, Map<String, LocalDate>> result = new EnumMap<>(Levels.class);
			LocalDate last = lastDay();
			for (LevelDescriptor level : levels) {
				if (level.getName() == Levels.root || level.getName().ordinal() > Levels.days.ordinal()) {
					continue;
				}
				Map<String, LocalDate> names = new HashMap<>();
				for (LocalDate day = firstDay(); !day.isAfter(last); day = day.plusDays(1)) {
					names.putIfAbsent(nameOf(level, day), day);
				}
				result.put(level.getName(), names);
			}
			dates = result;
		}
		return dates;
	}

	/**
	 * The period of {@code unit} that contains {@code date}: years, half-years and quarters follow the fiscal year
	 * ({@link #fiscalOffset()}), weeks the calendar's first day of the week.
	 */
	public Period period(Unit unit, LocalDate date) {
		switch (unit) {
		case YEARS: {
			LocalDate shifted = date.minusMonths(fiscalOffset);
			LocalDate first = LocalDate.of(shifted.getYear(), 1, 1).plusMonths(fiscalOffset);
			return new Period(first, first.plusYears(1).minusDays(1));
		}
		case HALFYEARS:
			return months(date, 6);
		case QUARTERS:
			return months(date, 3);
		case MONTHS:
			return new Period(date.withDayOfMonth(1), date.with(TemporalAdjusters.lastDayOfMonth()));
		case WEEKS: {
			LocalDate first = date.with(TemporalAdjusters.previousOrSame(weekFields.getFirstDayOfWeek()));
			return new Period(first, first.plusDays(6));
		}
		case DAYS:
			return new Period(date, date);
		default:
			throw new IllegalArgumentException(String.valueOf(unit));
		}
	}

	private Period months(LocalDate date, int length) {
		LocalDate shifted = date.minusMonths(fiscalOffset);
		int firstMonth = (shifted.getMonthValue() - 1) / length * length + 1;
		LocalDate first = LocalDate.of(shifted.getYear(), firstMonth, 1).plusMonths(fiscalOffset);
		return new Period(first, first.plusMonths(length).minusDays(1));
	}
}
