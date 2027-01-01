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

package com.proclos.etl.core.config;

import java.time.LocalDate;
import java.util.Properties;

/**
 * The built-in variables every configuration is resolved with, for a run as well as for a check of a component: by
 * default {@code currentYear}, {@code currentMonth} and {@code currentDay} (two digits) from the calendar. A variable
 * of the context, declared in the project or passed by the caller, takes precedence; one declared with an empty value
 * takes the built-in value ({@link ConfigResolver}).
 */
public class DefaultVariables {

	private static final IVariablesProvider calendar = DefaultVariables::calendar;

	private static IVariablesProvider instance;

	public static void setInstance(IVariablesProvider external) {
		instance = external;
	}

	public static IVariablesProvider getInstance() {
		return instance != null ? instance : calendar;
	}

	/** {@code currentYear}, {@code currentMonth} and {@code currentDay} of today. */
	public static Properties calendar() {
		return calendar(LocalDate.now());
	}

	static Properties calendar(LocalDate day) {
		Properties result = new Properties();
		result.setProperty("currentYear", String.valueOf(day.getYear()));
		result.setProperty("currentMonth", String.format("%02d", day.getMonthValue()));
		result.setProperty("currentDay", String.format("%02d", day.getDayOfMonth()));
		return result;
	}

}
