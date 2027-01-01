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


import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import org.jdom2.Element;

public class CalendarTimeItem extends CalendarSelector {



	public static enum FIELD {
		DAYS, WEEKS, MONTHS, YEARS;

		public String getLabel() {
			switch (this) {
				case DAYS:
					return "Days";
				case WEEKS:
					return "Weeks";
				case MONTHS:
					return "Months";
				case YEARS:
					return "Years";
				default:
					return null;
			}
		}

		public Integer getValue() {
			switch (this) {
				case DAYS:
					return 6;
				case WEEKS:
					return 3;
				case MONTHS:
					return 2;
				case YEARS:
					return 1;
				default:
					return -1;
			}
		}
	}

	private Integer value;
	private Integer field;
	private Boolean full = false;

	// maps stored Calendar field constant to ChronoUnit for java.time arithmetic
	public ChronoUnit toChronoUnit() {
		if (field == null)
			return ChronoUnit.DAYS;
		switch (field) {
			case 1:
				return ChronoUnit.YEARS;
			case 2:
				return ChronoUnit.MONTHS;
			case 3:
				return ChronoUnit.WEEKS;
			default:
				return ChronoUnit.DAYS;
		}
	}

	// ---------------------------------------------------------------
	// begin - constructors
	// ---------------------------------------------------------------
	public CalendarTimeItem() {
	}

	public CalendarTimeItem(Integer value, Integer field) {
		this.value = value;
		this.field = field;
	}

	public CalendarTimeItem(Element config) {
		loadConfig(config);
	}

	public void loadConfig(Element config) {
		// the value is required: without it the item was 0, today, without a word (until 2026-11-30); the unit defaults to days
		int value = intAttribute(config, "value");
		int field = config.getAttributeValue("field") == null ? FIELD.DAYS.getValue() : intAttribute(config, "field");
		if (field < 1 || field > 6 || field == 4) { // java.util.Calendar's YEAR, MONTH, WEEK_OF_YEAR, DATE, DAY_OF_YEAR
			throw new IllegalArgumentException("unit field " + field + " is not 1 (years), 2 (months), 3 (weeks) or 6 (days)");
		}
		this.value = value;
		this.field = field;
		this.full = Boolean.valueOf(config.getAttributeValue("full", "false"));
	}
	// ---------------------------------------------------------------
	// end - constructors
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - getter & setter
	// ---------------------------------------------------------------
	@Override
	public Boolean isDynamic() {
		return true;
	}

	public Integer getValue() {
		return value != null ? value : 0;
	}

	public void setValue(Integer value) {
		this.value = value;
	}

	@Override
	public Integer getField() {
		return field;
	}

	public void setField(Integer field) {
		this.field = field;
	}

	@Override
	public Boolean getFull() {
		return full;
	}

	public void setFull(Boolean full) {
		this.full = full;
	}

	// ---------------------------------------------------------------
	// end - getter & setter
	// ---------------------------------------------------------------
	public Element getConfig(String name) {
		Element config = new Element(name);
		config.setAttribute("type", CalendarEdit.DYNAMIC);
		config.setAttribute("field", Integer.toString(getField()));
		config.setAttribute("value", Integer.toString(getValue()));
		config.setAttribute("full", String.valueOf(Boolean.TRUE.equals(getFull())));
		return config;
	}

	public List<FIELD> getAvailableFields() {
		return Arrays.asList(FIELD.values());
	}

	@Override
	public java.time.LocalDate calculateStart(CalendarTimeItem offset, java.time.LocalDate today) {
		return calculateTodayWithOffset(offset, today).minus(getValue(), toChronoUnit());
	}

	@Override
	public java.time.LocalDate calculateEnd(CalendarTimeItem offset, java.time.LocalDate today) {
		return calculateTodayWithOffset(offset, today).plus(getValue(), toChronoUnit());
	}

	/** The name as a start (see {@link #getName(boolean)}). */
	@Override
	public String getName() {
		return getName(false);
	}

	/**
	 * The name of this item as the start ({@code end} false) or end of a span. A start counts back, an end forward, so
	 * the direction comes from the side and the sign: "last 7 Days", "next 2 Years", a start of -2 Years is "next 2
	 * Years", an end of -1 Year "last Year", one day "yesterday" or "tomorrow". A full period of 0 is "current Year"
	 * (Month, Week); 0 otherwise "today".
	 * Until 2026-11-30 the sign was ignored ("next -1 Years", "last -2 Years") and a full 0 was "today".
	 */
	public String getName(boolean end) {
		int value = getValue();
		String unit = unitName(getField());
		boolean full = Boolean.TRUE.equals(getFull());
		if (value == 0) {
			return full && !unit.equals("Day") ? "current " + unit : "today";
		}
		boolean period = full && !(unit.equals("Day") && end); // full days count on a start only (complete days)
		boolean back = end ? value < 0 : value > 0;
		int amount = Math.abs(value);
		if (amount == 1 && unit.equals("Day") && !period) {
			return back ? "yesterday" : "tomorrow";
		}
		return (back ? "last " : "next ") + (period ? "full " : "") + (amount == 1 ? unit : amount + " " + unit + "s");
	}

	/** The unit of a java.util.Calendar field as stored: Year, Month, Week, Day. */
	static String unitName(Integer field) {
		if (field == null) {
			return "Day";
		}
		switch (field) {
			case 1:
				return "Year";
			case 2:
				return "Month";
			case 3:
				return "Week";
			default:
				return "Day"; // 5 (DATE) and 6 (DAY_OF_YEAR)
		}
	}

	/** The shift of today as part of a name: "today -1 Day", "today -1 full Month"; null without a shift. */
	public String getShiftName() {
		int value = getValue();
		if (value == 0) {
			return null;
		}
		String unit = unitName(getField());
		boolean period = Boolean.TRUE.equals(getFull()) && !unit.equals("Day");
		int amount = Math.abs(value);
		return "today " + (value < 0 ? "-" : "+") + amount + " " + (period ? "full " : "") + unit + (amount == 1 ? "" : "s");
	}
}
