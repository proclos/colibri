/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.config.extract;

import java.util.List;
import java.util.Properties;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;

public class MetadataExtractConfigurator extends TableSourceConfigurator {

	private Properties properties;

	public Properties getProperties() throws ConfigurationException {
		return properties;
	}

	protected void setProperties() throws ConfigurationException {
		Element query = getXML().getChild("query");
		String selector = query.getChildTextTrim("selector");
		if (selector == null || selector.isEmpty())
			throw new ConfigurationException("A selector is required.");
		properties = new Properties();
		properties.put("selector", selector);

		List<Element> filterList = getChildren(query, "filter");
		// define aliases for output columns
		for (int i = 0; i < filterList.size(); i++) {
			String name = filterList.get(i).getAttributeValue("name").trim();
			String value = filterList.get(i).getAttributeValue("value").trim();
			properties.put(name, value);
		}
	}

	public void configure() throws ConfigurationException {
		super.configure();
		setProperties();
	}

}
