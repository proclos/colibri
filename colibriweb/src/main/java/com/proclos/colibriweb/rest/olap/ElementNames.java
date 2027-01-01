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

package com.proclos.colibriweb.rest.olap;

import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/** Elements' readable names and attribute texts, for answers that show both (the MCP tools, {@link ElementRanking}). */
public final class ElementNames {

	private ElementNames() {
	}

	/** The dimension's attribute with the readable names ("Name"), null without one. */
	public static IAttribute nameAttribute(IDimension dim) {
		try {
			for (IAttribute a : dim.getAttributes()) {
				if (!a.getName().startsWith(NamingUtil.internalPrefix()) && "name".equalsIgnoreCase(a.getName())) {
					return a;
				}
			}
		} catch (Exception e) {
			// none
		}
		return null;
	}

	/**
	 * An element's attribute value as the MCP tools and the ranking show it: as a View does ({@link IAttribute#evaluate}, i.e.
	 * {@link IAttribute#text}), trimmed; {@code ""} where it has none or it cannot be read.
	 */
	public static String attributeText(IElement e, IAttribute attribute) {
		try {
			return e == null ? "" : attribute.evaluate(e, false).toString().trim();
		} catch (Exception notSet) {
			return "";
		}
	}

	/** The element's readable name, null without one. */
	public static String readable(IDimension dim, IAttribute name, String element) {
		if (name == null) {
			return null;
		}
		try {
			String v = attributeText(dim.getElementByName(element), name);
			return v.isEmpty() ? null : v;
		} catch (Exception ex) {
			return null;
		}
	}
}
