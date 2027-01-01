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

import java.math.BigDecimal;
import java.util.regex.Pattern;

/** Numbers written as text in source data, with a decimal point or comma and thousands separators. */
public final class NumberText {

	private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d+|\\d{1,3}([.,]\\d{3})+)([.,]\\d+)?([eE][-+]?\\d+)?");

	private NumberText() {
	}

	/** The number a text writes, null if it is none. */
	public static BigDecimal parse(String text) {
		if (!NUMBER.matcher(text).matches()) {
			return null;
		}
		String t = text.startsWith("+") ? text.substring(1) : text;
		int dot = t.lastIndexOf('.');
		int comma = t.lastIndexOf(',');
		if (dot >= 0 && comma >= 0) {
			t = dot > comma ? t.replace(",", "") : t.replace(".", "").replace(',', '.');
		} else if (comma >= 0) {
			// one comma: decimal comma unless it groups thousands (1,234 is ambiguous: read as decimal comma)
			t = t.indexOf(',') == comma ? t.replace(',', '.') : t.replace(",", "");
		} else if (dot >= 0 && t.indexOf('.') != dot) {
			t = t.replace(".", ""); // 1.234.567
		}
		try {
			return new BigDecimal(t);
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
