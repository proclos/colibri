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

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.BasicConfigurator;

/**
 * Basic Configurator class for Functions calculating new output on given input
 * 
 * @author Christian Schwarzinger
 *
 */
public class FunctionConfigurator extends BasicConfigurator {

	private InputInfo info;

	/**
	 * gets the names of the input fields
	 * 
	 * @return the input field names
	 * @throws ConfigurationException
	 */
	public String[] getInputNames() {
		return info.getInputNames();
	}

	/**
	 * gets the values of the input fields in case field is constant
	 * 
	 * @return the input values
	 * @throws ConfigurationException
	 */
	public String[] getInputValues() {
		return info.getInputValues();
	}

	/**
	 * gets the Types to use for input fields
	 * 
	 * @return the input field types
	 * @throws ConfigurationException
	 */
	public String[] getInputTypes() {
		return info.getInputTypes();
	}

	public String[] getAliases() {
		return info.getAliases();
	}

	public void configure() throws ConfigurationException {
		super.configure();
		info = new InputInfo(getChildren(getXML(), "input"));
	}
}
