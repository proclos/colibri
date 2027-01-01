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

import java.util.List;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;

public class RowNumber extends Function {

	private int start;
	private int offset = 0;
	private List<String> lastValues;

	@Override
	protected Object transform(Row inputs) {
		if (inputs.size() > 0) {
			List<String> values = inputs.getColumnValues();
			if (!values.equals(lastValues)) {
				offset = getRowCount() - 1;
			}
			lastValues = values;
		}
		// Start RowNumber with line 1
		return start + getRowCount() - 1 - offset;
	}

	protected void validateParameters() throws ConfigurationException {
		try {
			start = Integer.parseInt(getParameter("start", "1"));
			setValueType(Integer.class);
		} catch (Exception e) {
			throw new ConfigurationException("Parameter start has to be numerical", e);
		}
	}

	public void validateInputs() throws ConfigurationException {
	}

	public boolean isSerial() {
		return getInputs().size() > 0;
	}

}
