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
import com.proclos.etl.core.util.TypeConversionUtil;

public class Random extends Function {

	private int minimum = 0;
	private int maximum = Integer.MAX_VALUE;
	private java.util.Random rand = new java.util.Random();

	public double getNextDouble() {
		return (rand.nextDouble() * ((double) maximum - (double) minimum)) + (double) minimum;
	}

	public double getNextInt() {
		return rand.nextLong(minimum, maximum + 1L); // as long: the default range has more values than an int
	}

	@Override
	protected Object transform(Row inputs) throws FunctionException {
		try {
			IColumn convertColumn = getOutputColumn();
			if (getValueType().equals(Double.class))
				convertColumn.setValue(getNextDouble());
			else if (getValueType().equals(Integer.class))
				convertColumn.setValue(getNextInt());
			else
				throw new FunctionException("Unknown value type");

			return TypeConversionUtil.convert(convertColumn);
		} catch (Exception e) {
			throw new FunctionException(e);
		}
	}

	public void validateInputs() throws ConfigurationException {
		try {
			minimum = Integer.parseInt(getParameter("minimum", "0"));
			maximum = Integer.parseInt(getParameter("maximum", "" + Integer.MAX_VALUE));
		} catch (Exception e) {
			throw new ConfigurationException("Parameters in Function " + getName() + " have to be numerical", e);
		}
		if (minimum >= maximum)
			throw new ConfigurationException("Minimum value is greater or equal than maximum value");

		setValueType(getClassnameForType(getParameter("type", "Integer")));
	}

}
