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

public class CalendarYearItem extends CalendarSelector {

	// ---------------------------------------------------------------
	// begin - properties
	// ---------------------------------------------------------------
	private Integer year;

	// ---------------------------------------------------------------
	// end - properties
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - constructors
	// ---------------------------------------------------------------
	public CalendarYearItem() {
	}

	public CalendarYearItem(Integer year) {
		this.year = year;
	}

	public CalendarYearItem(Element config) {
		loadConfig(config);
	}

	public void loadConfig(Element config) {
		setYear(intAttribute(config, "year"));
	}

	// ---------------------------------------------------------------
	// end - constructors
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - getter & setter
	// ---------------------------------------------------------------
	public Integer getYear() {
		return year;
	}

	public void setYear(Integer year) {
		if (year != null) {
			this.year = year;
		}
	}

	// ---------------------------------------------------------------
	// - getter & setter
	// ---------------------------------------------------------------

	@Override
	public Element getConfig(String name) {
		Element config = new Element(name);
		config.setAttribute("type", CalendarEdit.YEARS);
		config.setAttribute("year", Integer.toString(getYear()));
		return config;
	}

	@Override
	public LocalDate calculateStart(CalendarTimeItem offset, LocalDate today) {
		return LocalDate.of(getYear(), 1, 1).plusMonths(calendar.fiscalOffset()); // the year element of that name: a fiscal year
	}

	@Override
	public LocalDate calculateEnd(CalendarTimeItem offset, LocalDate today) {
		return LocalDate.of(getYear() + 1, 1, 1).plusMonths(calendar.fiscalOffset()).minusDays(1);
	}

	@Override
	public String getName() {
		return String.valueOf(getYear());
	}

}
