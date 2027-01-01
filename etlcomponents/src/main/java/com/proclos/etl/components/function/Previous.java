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

import java.util.HashMap;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;

public class Previous extends Function {

	private int offset;
	private String defaultValue;

	private HashMap<Integer, Object> lastValues = new HashMap<Integer, Object>();

	@Override
	protected Object transform(Row inputs) {
		Object value = inputs.getColumn(0).getValue();
		// Keep the value type of the input column
		setValueType(inputs.getColumn(0).getValueType());

		int rowCount = getRowCount();
		Object lastValue = lastValues.get(rowCount - offset);
		lastValues.put(rowCount, value);
		lastValues.remove(rowCount - offset - 1);

		if (lastValue == null)
			return defaultValue;
		else
			return lastValue;
	}

	protected void validateParameters() throws ConfigurationException {
		try {
			offset = Integer.parseInt(getParameter("offset", "1"));
		} catch (Exception e) {
			throw new ConfigurationException("Parameter offset has to be numerical", e);
		}
		if (offset <= 0)
			throw new ConfigurationException("Parameter offset has to be positive");
		defaultValue = getParameter("default", "");

	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

	public boolean isSerial() {
		return true;
	}

}
