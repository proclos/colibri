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
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

import org.jdom2.Element;

public class CalendarMonthItem extends CalendarYearItem {

	private Integer month;

	// ---------------------------------------------------------------
	// begin - constructors
	// ---------------------------------------------------------------
	public CalendarMonthItem(Integer year, Integer month) {
		super(year);
		this.month = month;
	}

	public CalendarMonthItem(Element config) {
		loadConfig(config);
	}

	public void loadConfig(Element config) {
		super.loadConfig(config);
		int month = intAttribute(config, "month"); // counted from 0, as java.util.Calendar did
		if (month < 0 || month > 11) {
			throw new IllegalArgumentException("month " + month + " is not 0 (January) to 11 (December)");
		}
		setMonth(month);
	}

	// ---------------------------------------------------------------
	// end - constructors
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - getter & setter
	// ---------------------------------------------------------------
	public Integer getMonth() {
		return month;
	}

	public void setMonth(Integer month) {
		this.month = month;
	}

	public Element getConfig(String name) {
		Element config = new Element(name);
		config.setAttribute("type", CalendarEdit.MONTHS);
		config.setAttribute("month", Integer.toString(getMonth()));
		config.setAttribute("year", Integer.toString(getYear()));
		return config;
	}
	// ---------------------------------------------------------------
	// end - getter & setter
	// ---------------------------------------------------------------

	@Override
	public LocalDate calculateStart(CalendarTimeItem offset, LocalDate today) {
		return LocalDate.of(getYear(), getMonth() + 1, 1);
	}

	@Override
	public LocalDate calculateEnd(CalendarTimeItem offset, LocalDate today) {
		return LocalDate.of(getYear(), getMonth() + 1, 1).with(TemporalAdjusters.lastDayOfMonth());
	}

	@Override
	public String getName() {
		return LocalDate.of(getYear(), getMonth() + 1, 1).format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)) + "." + getYear();
	}
}
