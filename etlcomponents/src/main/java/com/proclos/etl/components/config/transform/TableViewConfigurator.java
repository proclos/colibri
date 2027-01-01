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

package com.proclos.etl.components.config.transform;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.source.FilterConfigurator;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.config.transform.ITransformConfigurator;
import com.proclos.etl.core.config.transform.TransformConfigUtil;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.RowFilter;

public class TableViewConfigurator extends TableSourceConfigurator implements ITransformConfigurator {

	private Row row = new Row();
	private TransformConfigUtil util;

	public Row getRow() throws ComponentRuntimeException {
		return row;
	}

	public RowFilter getFilter() throws ConfigurationException {
		FilterConfigurator fc = new FilterConfigurator(getContext(), getParameter());
		return fc.getFilter(getXML().getChild("filter"));
	}

	public List<IComponent> getSources() throws ConfigurationException {
		return util.getSources();
	}

	public List<IComponent> getFunctions() throws ConfigurationException {
		return util.getFunctions();
	}

	public String getSorter() throws ConfigurationException {
		Element sorter = getXML().getChild("sorter");
		StringBuffer orderString = new StringBuffer();
		if (sorter != null) {
			orderString.append(" order by");
			List<Element> inputs = sorter.getChildren("input");
			for (int i = 0; i < inputs.size(); i++) {
				Element input = inputs.get(i);
				if (input != null) {
					String order = input.getAttributeValue("order", "asc");
					if (!"none".equalsIgnoreCase(order)) {
						String alias = input.getAttributeValue("nameref");
						orderString.append(" " + escapeName(alias) + " " + order);
						orderString.append(",");
					}
				}
			}
			if (orderString.toString().endsWith(",")) {
				orderString.deleteCharAt(orderString.length() - 1);
			}
		}
		return " order by".contentEquals(orderString) ? "" : orderString.toString(); // only "none": not sorted
	}

	public void configure() throws ConfigurationException {
		try {
			setName(getXML().getAttributeValue("name"));
			if (getXML().getChild("sorter") == null && getXML().getChild("filter") == null && getXML().getChild("start") == null
					&& getXML().getChild("end") == null) {
				throw new ConfigurationException("The content of element 'transform' is not complete. One of '{ filter, sorter, start, end}' is expected.");
			}
			util = new TransformConfigUtil(getXML(), getLocator(), getContext());
			setAliasMap(new AliasMap());
		} catch (Exception e) {
			throw new ConfigurationException("Failed to configure transform " + getName() + ": " + Errors.describe(e), e);
		}
	}

	public Element convertXml(Element xml) {
		Element query = xml.getChild("filter");
		if (query != null) {
			List<Element> dimensions = getChildren(query, "input");
			for (Element d : dimensions) {
				ConfigConverter.convertFilterCondition(d);
			}
		}
		return xml;
	}

}
