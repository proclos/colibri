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

package com.proclos.etl.core.config;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.source.filter.RowFilter;

public class ConfigConverter {

	public Element convert(Element element) {
		return element; // no conversion supported yet
	}

	/**
	 * Dimension filter: wraps the {@code condition} elements that stand directly under {@code holder} (the notation
	 * before blocks) into one {@code conditions} element, in their order and at the place of the first. A holder
	 * that already uses {@code conditions} only is left as it is.
	 */
	public static Element wrapFilterConditions(Element holder) {
		List<Element> direct = new ArrayList<>(holder.getChildren("condition", holder.getNamespace()));
		if (direct.isEmpty()) {
			return holder;
		}
		int position = holder.indexOf(direct.get(0));
		for (Element condition : direct) {
			condition.detach();
		}
		Element block = new Element("conditions", holder.getNamespace());
		block.addContent(direct);
		holder.addContent(Math.min(position, holder.getContentSize()), block);
		return holder;
	}

	public static Element convertFilterCondition(Element xml) {
		List<Element> conditions = xml.getChildren("condition");
		for (Element c : conditions) {
			if (c.getAttributeValue("operator", "none").equalsIgnoreCase(RowFilter.Operators.like.toString()) && c.getAttributeValue("ignoreCase") == null) {
				c.setAttribute("ignoreCase", "false");
			}
		}
		return xml;
	}

}
