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

package com.proclos.colibriweb.util;

import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * A warning that the same page view repeats (a dashboard's filter View loads on every visit) is written once a day per
 * key; the repeats go to DEBUG. Keys are whatever identifies the case (View, dimension, value).
 */
public final class LogOnce {

	private static final ConcurrentMap<String, LocalDate> LOGGED = new ConcurrentHashMap<>();

	private LogOnce() {
	}

	/** True the first time {@code key} is asked for today. */
	public static boolean firstToday(String key) {
		LocalDate today = LocalDate.now();
		if (LOGGED.size() > 10_000) {
			LOGGED.clear();
		}
		return !today.equals(LOGGED.put(key, today));
	}
}
