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

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;

public class XmlExtractConfigurator extends TableSourceConfigurator {

	private String level; // the path of the element in the xml file
	private ArrayList<String> fields; // the fields needed to be read
	private ArrayList<String> namespaces = new ArrayList<String>(); // list of namespaces given as (name,value,name,value,...)

	/**
	 * set the level and the fields from the xml
	 * 
	 * @throws ConfigurationException
	 */
	protected void setQueryData() throws ConfigurationException {

		Element query = getXML().getChild("query");

		if (query != null) {
			Element levelElement = query.getChild("level");
			if (levelElement != null)
				level = levelElement.getText();
			else
				throw new ConfigurationException("Element level should be specified");

			Element fieldsElement = query.getChild("fields");

			if (fieldsElement != null) {
				List<Element> fieldsElements = fieldsElement.getChildren("field");
				if (fieldsElements.size() < 1) {
					throw new ConfigurationException("At least one field should specified");
				} else {
					fields = new ArrayList<String>();
					for (int i = 0; i < fieldsElements.size(); i++) {
						Element field = fieldsElements.get(i);
						fields.add(field.getText());
					}
				}
			} else {
				throw new ConfigurationException("At least one field should specified");
			}
		}
	}

	public ArrayList<String> getNamespaces() {
		return namespaces;
	}

	/**
	 * get needed fields
	 * 
	 * @return get the needed fields
	 * @throws ConfigurationException
	 */
	public ArrayList<String> getFields() throws ConfigurationException {
		return fields;
	}

	/**
	 * get XML file level, which contain the needed data
	 * 
	 * @return rules definitions
	 * @throws ConfigurationException
	 */
	public String getLevel() throws ConfigurationException {
		return level;
	}

	/**
	 * configure the source by configuring the super class, and setting the level and the fields
	 */
	public void configure() throws ConfigurationException {
		super.configure();
		setNamespaces();
		setQueryData();
	}

	private void setNamespaces() {
		Element namespacesList = getXML().getChild("namespaces");
		if (namespacesList != null) {
			for (Element namespace : namespacesList.getChildren()) {
				namespaces.add(namespace.getAttributeValue("name"));
				namespaces.add(namespace.getValue());
			}
		}

	}

}
