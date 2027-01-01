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
import com.proclos.etl.core.node.Row;

public class LastNonEmpty extends Function {

	private String emptyValue;
	private String defaultValue;
	private Object lastValue = null;

	@Override
	protected Object transform(Row inputs) {
		Object value = inputs.getColumn(0).getValue();
		String valueString = inputs.getColumn(0).getValueAsString();
		// Keep the value type of the input column
		setValueType(inputs.getColumn(0).getValueType());

		if ((emptyValue.isEmpty() && (valueString == null || valueString.trim().isEmpty())) || (!emptyValue.isEmpty() && emptyValue.equals(valueString))) {
			return (lastValue == null ? defaultValue : lastValue);
		} else {
			lastValue = value;
			return value;
		}
	}

	protected void validateParameters() throws ConfigurationException {
		emptyValue = getParameter("emptyValue", "");
		defaultValue = getParameter("default", "");
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

	public boolean isSerial() {
		return true;
	}

}
