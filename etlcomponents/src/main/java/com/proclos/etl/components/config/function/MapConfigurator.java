/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.config.function;

import java.util.HashMap;
import java.util.StringTokenizer;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.function.FunctionConfigurator;
import com.proclos.etl.core.util.NamingUtil;

public class MapConfigurator extends FunctionConfigurator {

	private HashMap<String, String> getMapFromString(String mapSpec, String delimiter) {
		HashMap<String, String> map = new HashMap<String, String>();
		StringTokenizer t = new StringTokenizer(mapSpec, delimiter);
		while (t.hasMoreTokens()) {
			String entity = t.nextToken();
			String[] pair = entity.split("=", 2); // the value may contain "="
			String input = pair[0].trim();
			if (input.equals(NamingUtil.spaceValue()))
				input = " ";
			// Map to space if right side is empty
			String output = "";
			if (pair.length == 2)
				output = pair[1].trim();
			if (output.equals(NamingUtil.spaceValue()))
				output = " ";
			map.put(input, output);
		}
		return map;
	}

	public HashMap<String, String> getMap() throws ConfigurationException {
		Element mapping = getXML().getChild("mapping");
		if (mapping != null) {
			// configuration via mapping xml structure is not used currently
			HashMap<String, String> map = new HashMap<String, String>();
			for (Element m : getChildren(mapping, "map")) {
				String input = m.getAttributeValue("from").trim();
				map.put(input, m.getAttributeValue("to"));
			}
			return map;
		}
		return getMapFromString(getParameter("map", ""), getParameter("delimiter", ","));
	}

	public String getDefault() throws ConfigurationException {
		Element mapping = getXML().getChild("mapping");
		if (mapping != null)
			return mapping.getAttributeValue("default");
		return getParameter("default", null);
	}
}
