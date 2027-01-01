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
import java.time.format.DateTimeParseException;
import java.util.Locale;

import org.jdom2.Element;

public class CalendarDateItem extends CalendarSelector {


	// ---------------------------------------------------------------
	// begin - properties
	// ---------------------------------------------------------------
	private LocalDate date;

	// ---------------------------------------------------------------
	// end - properties
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - constructors
	// ---------------------------------------------------------------
	public CalendarDateItem(LocalDate date) {
		setDate(date);
	}

	public CalendarDateItem(Element config) {
		loadConfig(config);
	}

	public void loadConfig(Element config) {
		String dateString = config.getAttributeValue("date");
		if (dateString == null || dateString.isBlank()) {
			throw new IllegalArgumentException("no date");
		}
		try {
			setDate(LocalDate.parse(dateString.trim(), DateTimeFormatter.ofPattern("dd.MM.yyyy")));
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException("date '" + dateString + "' is not a day as dd.MM.yyyy");
		}
	}
	// ---------------------------------------------------------------
	// end - constructors
	// ---------------------------------------------------------------

	// ---------------------------------------------------------------
	// begin - getter & setter
	// ---------------------------------------------------------------
	public LocalDate getDate() {
		return date;
	}

	public void setDate(LocalDate date) {
		if (date == null)
			initDate();
		else
			this.date = date;
	}

	public Element getConfig(String name) {
		Element config = new Element(name);
		config.setAttribute("type", CalendarEdit.DAYS);
		config.setAttribute("date", DateTimeFormatter.ofPattern("dd.MM.yyyy").format(date));
		return config;
	}
	// ---------------------------------------------------------------
	// end - getter & setter
	// ---------------------------------------------------------------

	private void initDate() {
		date = LocalDate.now();
	}

	@Override
	public LocalDate calculateStart(CalendarTimeItem offset, LocalDate today) {
		return date;
	}

	@Override
	public LocalDate calculateEnd(CalendarTimeItem offset, LocalDate today) {
		return date;
	}

	@Override
	public String getName() {
		return DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ENGLISH).format(date);
	}

}
