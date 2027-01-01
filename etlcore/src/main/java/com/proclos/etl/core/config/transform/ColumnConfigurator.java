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

package com.proclos.etl.core.config.transform;

import com.proclos.etl.core.component.ConfigurationException;
import org.jdom2.Element;

/**
 * Helper class for the configuration of output fields used in transforms
 * 
 * @author Christian Schwarzinger
 *
 */
public class ColumnConfigurator {

	private String name;

	public ColumnConfigurator(String name) {
		this.name = name;
	}

	/**
	 * gets the name of the transform
	 * 
	 * @return the transform name
	 */
	public String getName() {
		return name;
	}

	/**
	 * gets the name of the column
	 * 
	 * @param column    the XML defining the column
	 * @param inputName the input name used as fallback, if no column name is specified
	 * @return the column name
	 */
	public String getColumnName(Element column, String inputName) {
		return column.getAttributeValue("name", inputName);
	}

	private String getInputNameInternal(Element column) {
		Element input = column.getChild("input");
		// constant column may have have their constant as text and thus need attribute name
		if (input == null)
			return column.getAttributeValue("name");
		// variable columns have their input name in the input element
		String name = input.getAttributeValue("nameref");
		if (name != null)
			return name;
		// return a default name for constant inputs
		return "constant";
	}

	/**
	 * gets the name of the input field for this output column
	 * 
	 * @param column the XML defining the output column
	 * @return the input field name
	 * @throws ConfigurationException if the column has neither a name nor an input
	 */
	public String getInputName(Element column) throws ConfigurationException {
		String name = getInputNameInternal(column);
		if (name == null)
			throw new ConfigurationException("Target " + getName() + " has a column without a name.");
		return name;
	}

	private String getText(Element element) {
		String text = element.getTextTrim();
		if (text.equals(""))
			return null;
		return text;
	}

	/**
	 * gets the input value for a constant field used as input for this output column
	 * 
	 * @param column the XML defining the output column
	 * @return the input field value
	 */
	public String getInputValue(Element column) {
		Element input = column.getChild("input");
		// constant column may have have their constant as text
		if (input == null)
			return getText(column);
		// still support format, where input has the constant
		return input.getAttributeValue("constant");
	}

	public boolean isInputConstant(Element column) {
		Element input = column.getChild("input");
		if (input == null)
			return false;

		return (input.getAttribute("constant") != null);
	}

}
