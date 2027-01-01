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

package com.proclos.etl.core.config.function;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;

/**
 * Helper class for Function Configurators getting input field names, types and values.
 * 
 * @author Christian Schwarzinger
 *
 */
public class InputInfo {

	private String[] inputNames;
	private String[] inputValues;
	private String[] inputTypes;
	private String[] aliases;

	private void fill(List<Element> inputs) throws ConfigurationException {
		inputNames = new String[inputs.size()];
		inputValues = new String[inputs.size()];
		inputTypes = new String[inputs.size()];
		aliases = new String[inputs.size()];
		for (int j = 0; j < inputs.size(); j++) {
			Element input = inputs.get(j);
			String inputref = input.getAttributeValue("nameref");
			if (inputref == null) { // constant
				String constant = input.getAttributeValue("constant");
				if (constant != null) {
					inputref = "constant";
					inputValues[j] = constant;
				} else
					throw new ConfigurationException("Input has to have either attribute nameref or constant.");
			}
			inputNames[j] = inputref;
			inputTypes[j] = input.getAttributeValue("type");
			aliases[j] = input.getAttributeValue("alias");
		}
	}

	private List<Element> getInputs(List<Element> inputs, String target) {
		ArrayList<Element> result = new ArrayList<Element>();
		for (int j = 0; j < inputs.size(); j++) {
			Element input = inputs.get(j);
			String t = input.getAttributeValue("target", "method"); // without a target an input is the method's
			if (t.equalsIgnoreCase(target)) {
				result.add(input);
			}
		}
		return result;
	}

	public InputInfo(List<Element> inputs) throws ConfigurationException {
		fill(inputs);
	}

	public InputInfo(List<Element> inputs, String target) throws ConfigurationException {
		fill(getInputs(inputs, target));
	}

	/**
	 * gets the input names
	 * 
	 * @return the input names
	 */
	public String[] getInputNames() {
		return inputNames;
	}

	/**
	 * gets the input values
	 * 
	 * @return the input values
	 */
	public String[] getInputValues() {
		return inputValues;
	}

	/**
	 * gets the input types
	 * 
	 * @return the input types
	 */
	public String[] getInputTypes() {
		return inputTypes;
	}

	public String[] getAliases() {
		return aliases;
	}

}
