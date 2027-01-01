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

package com.proclos.etl.core.node;

import java.math.BigDecimal;

import com.proclos.etl.core.util.IcuCollationUtil;

public class NamedValue<T extends Object> implements INamedValue<T> {

	private T value = null;
	private String name = null;

	public NamedValue() {
	}

	public NamedValue(String name) {
		this.name = name;
	}

	public NamedValue(String name, T value) {
		this.name = name;
		this.value = value;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name != null ? name.trim() : null;
	}

	@Override
	public T getValue() {
		return value;
	}

	public void setValue(T value) {
		this.value = value;
	}

	public final String getValueAsString() {
		final T value = getValue();
		if (value == null) {
			return "";
		}

		// Optimization 1: Specific optimized path for numbers
		if (value instanceof Number) {
			final String v = value instanceof BigDecimal d ? d.toPlainString() : value.toString(); // 20, not 2E+1
			final int len = v.length();

			// Performance fix: direct char matching avoids .endsWith() scan overhead
			if (len >= 2 && v.charAt(len - 1) == '0' && v.charAt(len - 2) == '.') {
				return v.substring(0, len - 2);
			}
			return v;
		}

		// Optimization 2: Call .toString() EXACTLY once
		final String rawStr = value.toString();
		if (rawStr.isEmpty()) {
			return ""; // rawstring is empty
		}

		// Optimization 3: Allocation-free pointer tracking instead of .trim()
		String trimmedString = IcuCollationUtil.fastTrim(rawStr);

		if (trimmedString.isEmpty()) { // rawstring was not empty...
			return " ";
		}
		return trimmedString;
	}

	public String toString() {
		return name;
	}
}
