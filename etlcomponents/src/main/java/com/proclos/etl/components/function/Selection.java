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

package com.proclos.etl.components.function;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Selection extends Function {

	private String id;
	private String name;

	/**
	 * Gets the resolved value according to the template and the actual input.
	 * 
	 * @return the resolved value
	 */
	public Object transform(Row values) throws FunctionException {
		IColumn column = null;
		try {
			if (id != null)
				column = values.getColumn(Integer.parseInt(id) - 1);
			if (name != null)
				column = values.getColumn(name);
			return column.getValue();
		} catch (Exception e) {
			throw new FunctionException("Column not found.");
		}
	}

	protected void validateParameters() throws ConfigurationException {
		id = getParameter("id", null);
		name = getParameter("name", null);
		if (name == null && (id == null || !id.matches("0*[1-9]\\d{0,8}"))) {
			throw new ConfigurationException(id == null ? "Either id or name is needed." : "Parameter id has to be the position of an input, counted from 1: " + id);
		}
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, true);
		int count = getInputs().size();
		if (name != null) {
			if (!getInputs().containsColumn(name)) {
				throw new ConfigurationException("There is no input " + name + ".");
			}
		} else if (Integer.parseInt(id) > count) {
			throw new ConfigurationException("There is no input " + id + ", the function has " + count + ".");
		}
	}
}
