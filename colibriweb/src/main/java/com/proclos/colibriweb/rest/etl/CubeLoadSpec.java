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

package com.proclos.colibriweb.rest.etl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.util.XMLUtil;

/** What a {@code Cube} load's XML sets, as far as its check and its reconciliation need it. */
public record CubeLoadSpec(String loadName, String connection, String source, String sourceFormat, String mode, String cube, String splash,
		Map<String, String> mapping, String defaultType, String defaultElement, boolean drillthrough, boolean drillIds) {

	public static CubeLoadSpec parse(String xml) {
		Element root;
		try {
			root = XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			throw new IllegalArgumentException("The load's XML is not readable: " + e.getMessage());
		}
		if (!"Cube".equals(root.getAttributeValue("type"))) {
			throw new IllegalArgumentException("Not a Cube load (type " + root.getAttributeValue("type") + ").");
		}
		String name = root.getAttributeValue("name");
		Element conn = root.getChild("connection");
		Element src = root.getChild("source");
		Element cube = root.getChild("cube");
		Map<String, String> mapping = new LinkedHashMap<>();
		if (cube != null && cube.getChild("dimensions") != null) {
			for (Element d : cube.getChild("dimensions").getChildren("dimension")) {
				String input = d.getAttributeValue("input");
				String dim = d.getAttributeValue("name");
				if (input != null && dim != null) {
					mapping.put(input.trim(), dim.trim());
				}
			}
		}
		Element def = root.getChild("default");
		Element drill = cube != null ? cube.getChild("drillthrough") : null;
		return new CubeLoadSpec(name, conn != null ? conn.getAttributeValue("nameref") : null, src != null ? src.getAttributeValue("nameref") : null,
				src != null ? src.getAttributeValue("format") : null, text(root.getChildTextTrim("mode"), "update"),
				cube != null && cube.getAttributeValue("name") != null ? cube.getAttributeValue("name").trim() : name,
				cube != null ? text(cube.getAttributeValue("splash"), "disabled") : "disabled", mapping,
				def != null ? text(def.getAttributeValue("type"), "warning") : "warning", def != null ? def.getTextTrim() : null, drill != null,
				drill != null && "true".equalsIgnoreCase(drill.getAttributeValue("ids")));
	}

	private static String text(String s, String fallback) {
		return s == null || s.isBlank() ? fallback : s.trim();
	}

	/** Index of each dimension column of a source with these columns → the dimension's name as the load gives it (mapped, else every column but the last). */
	public Map<Integer, String> dimensionColumns(List<String> header) {
		Map<Integer, String> columns = new LinkedHashMap<>();
		int valueColumn = header.size() - 1;
		if (mapping.isEmpty()) {
			for (int i = 0; i < valueColumn; i++) {
				columns.put(i, header.get(i));
			}
		}
		mapping.forEach((input, dimension) -> {
			for (int i = 0; i < valueColumn; i++) {
				if (header.get(i).equalsIgnoreCase(input)) {
					columns.put(i, dimension);
					return;
				}
			}
		});
		return columns;
	}
}
