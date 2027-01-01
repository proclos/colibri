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

import java.time.LocalDate;

import org.jdom2.Element;

import com.proclos.etl.components.calendar.CalendarModel;
import com.proclos.etl.core.util.Tuple;

public abstract class CalendarSelector {

	/**
	 * Reads the selector from a stored time span. Throws an {@link IllegalArgumentException} naming what is missing
	 * or wrong; {@link CalendarEdit} then warns and uses today.
	 */
	public abstract void loadConfig(Element config);

	/** A whole-number attribute that must be there. */
	protected static int intAttribute(Element config, String name) {
		String text = config.getAttributeValue(name);
		if (text == null || text.isBlank()) {
			throw new IllegalArgumentException("no " + name);
		}
		try {
			return Integer.parseInt(text.trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(name + " '" + text + "' is not a number");
		}
	}

	public abstract Element getConfig(String name);

	/** The span's start; dynamic selectors count from {@code today} (shifted by {@code offset}). */
	public abstract LocalDate calculateStart(CalendarTimeItem offset, LocalDate today);

	/** The span's end; dynamic selectors count from {@code today} (shifted by {@code offset}). */
	public abstract LocalDate calculateEnd(CalendarTimeItem offset, LocalDate today);

	public abstract String getName();

	public Integer getField() {
		return null;
	}

	public Boolean getFull() {
		return false;
	}

	public Boolean isDynamic() {
		return false;
	}

	/**
	 * The calendar full periods follow: the time dimension's ({@code CalendarModel.forTimeSpans}: fiscal years, weeks from
	 * the calendar's first day or else Monday), or without a dimension calendar years and weeks from Monday.
	 */
	protected CalendarModel calendar = CalendarModel.iso();

	public void setCalendar(CalendarModel calendar) {
		this.calendar = calendar != null ? calendar : CalendarModel.iso();
	}

	/** The period unit of a stored field (1 years, 2 months, 3 weeks), or null for days. */
	static CalendarModel.Unit unit(Integer field) {
		if (field == null) {
			return null;
		}
		return switch (field) {
			case 1 -> CalendarModel.Unit.YEARS;
			case 2 -> CalendarModel.Unit.MONTHS;
			case 3 -> CalendarModel.Unit.WEEKS;
			default -> null;
		};
	}

	/**
	 * The full period around {@code date} for a start: first the period's first day, second the last day of the period
	 * before {@code today}'s. Periods as the calendar has them (fiscal years; weeks Monday to Sunday unless the calendar
	 * sets its first day; until 2026-11-30 Sunday to Saturday).
	 */
	protected Tuple<LocalDate, LocalDate> applyFullBeforeOption(LocalDate date, Integer field, LocalDate today) {
		CalendarModel.Unit unit = unit(field);
		if (unit == null) {
			return new Tuple<>(date, today);
		}
		return new Tuple<>(calendar.period(unit, date).first(), calendar.period(unit, today).first().minusDays(1));
	}

	/**
	 * The full period around {@code date} for an end: first the first day of {@code today}'s period, second the
	 * period's last day (periods as in {@link #applyFullBeforeOption}).
	 */
	protected Tuple<LocalDate, LocalDate> applyFullAfterOption(LocalDate date, Integer field, LocalDate today) {
		CalendarModel.Unit unit = unit(field);
		if (unit == null) {
			return new Tuple<>(today, date);
		}
		return new Tuple<>(calendar.period(unit, today).first(), calendar.period(unit, date).last());
	}

	protected LocalDate calculateTodayWithOffset(CalendarTimeItem offset, LocalDate today) {
		if (offset != null) {
			today = today.plus(offset.getValue(), offset.toChronoUnit());
			if (Boolean.TRUE.equals(offset.getFull())) {
				today = offset.getValue() < 0
						? applyFullBeforeOption(today, offset.getField(), today).getFirst()
						: applyFullAfterOption(today, offset.getField(), today).getFirst();
			}
		}
		return today;
	}

}
