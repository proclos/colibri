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

import java.util.Map;

/**
 * What the UI calls an entity in its messages ("Attribute saved"), instead of the Java class name ("ManagedAttribute
 * saved"). The terms the pages use where they differ from the class name; otherwise the class name in words.
 */
public final class UiNames {

	private static final Map<String, String> TERMS = Map.ofEntries(
			Map.entry("ManagedAttribute", "Attribute"),
			Map.entry("ManagedDimension", "Dimension"),
			Map.entry("DimensionAccess", "Access rule"),
			Map.entry("ElementAccess", "Access rule"),
			Map.entry("DashboardView", "View"),
			Map.entry("CellFormat", "Number format"),
			Map.entry("ExecutionInfo", "Execution"),
			Map.entry("StoreInfo", "Store"),
			Map.entry("ColibriUser", "User"),
			Map.entry("ColibriGroup", "Group"),
			Map.entry("ColibriRole", "Role"),
			Map.entry("ProducerCompany", "Company"),
			Map.entry("FetchInterval", "Job interval"));

	private UiNames() {
	}

	/** {@code DynamicElement} → "Dynamic element", {@code ManagedAttribute} → "Attribute"; a Hibernate proxy counts as its entity. */
	public static String entity(Class<?> type) {
		if (type == null) {
			return "Item";
		}
		String name = type.getSimpleName();
		int proxy = name.indexOf('$');
		if (proxy > 0) {
			name = name.substring(0, proxy);
		}
		String term = TERMS.get(name);
		return term != null ? term : words(name);
	}

	/** "RevenueSystem" → "Revenue system", "SQLExtract" → "SQL extract". */
	static String words(String camel) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < camel.length(); i++) {
			char c = camel.charAt(i);
			boolean wordStart = i > 0 && Character.isUpperCase(c)
					&& (Character.isLowerCase(camel.charAt(i - 1)) || (i + 1 < camel.length() && Character.isLowerCase(camel.charAt(i + 1))));
			if (wordStart) {
				out.append(' ');
			}
			boolean acronym = Character.isUpperCase(c) && ((i + 1 < camel.length() && Character.isUpperCase(camel.charAt(i + 1)))
					|| (i > 0 && Character.isUpperCase(camel.charAt(i - 1)) && (i + 1 == camel.length() || !Character.isLowerCase(camel.charAt(i + 1)))));
			out.append(out.length() > 0 && wordStart && !acronym ? Character.toLowerCase(c) : c);
		}
		return out.toString();
	}
}
