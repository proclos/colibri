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

import java.util.HashSet;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.TypeConversionUtil;

/**
 * Calculates an aggrgateion of its children
 * 
 * @author Christian Schwarzinger
 *
 */
public class Aggregation extends Function {

	private static enum Modes {
		MIN, AVG, COUNT, SUM, MAX, COUNTDISTINCT
	}

	private Modes mode;

	private double getWeight(int child) {
		return 1.0;
	}

	private static boolean isEmpty(IColumn column) {
		return column.getValue() == null || column.getValue().toString().isBlank();
	}

	private double getDouble(IColumn column) throws FunctionException {
		Object val = column.getValue();
		double value = 0.0;
		try {
			if (isEmpty(column))
				throw new NumberFormatException("The value is empty");
			if (val instanceof Double) {
				value = ((Double) val).doubleValue();
			} else if (val instanceof Integer) {
				value = ((Integer) val).doubleValue();
			} else {
				value = TypeConversionUtil.convertToNumeric(val.toString()); // also 55,3 and 1.234,56
			}
			return value;
		} catch (Exception e) {
			throw new FunctionException(column.getName(), column.getValueAsString(), e.getMessage());
		}
	}

	protected Object transform(Row values) throws FunctionException {
		int last = values.size();
		switch (mode) {
		case MIN: {
			if (last >= 0) {
				double min = getDouble(values.getColumn(0)) * getWeight(0);
				for (int i = 1; i < last; i++) {
					double value = getDouble(values.getColumn(i)) * getWeight(i);
					min = Math.min(min, value);
				}
				return Double.valueOf(min);
			}
		}
		case MAX: {
			if (last >= 0) {
				double max = getDouble(values.getColumn(0)) * getWeight(0);
				for (int i = 1; i < last; i++) {
					double value = getDouble(values.getColumn(i)) * getWeight(i);
					max = Math.max(max, value);
				}
				return Double.valueOf(max);
			}
		}
		case COUNT: {
			int i = 0;
			for (IColumn c : values.getColumns()) {
				if (c.getValue() != null)
					i++;
			}
			return Double.valueOf(i);
		}
		case COUNTDISTINCT: {
			HashSet<Object> set = new HashSet<Object>();
			for (IColumn c : values.getColumns()) {
				if (c.getValue() != null)
					set.add(c.getValue());
			}
			return Double.valueOf(set.size());
		}
		case SUM: {
			double sum = 0.0;
			for (int i = 0; i < last; i++) {
				if (!isEmpty(values.getColumn(i))) // adds nothing
					sum += getDouble(values.getColumn(i)) * getWeight(i);
			}
			return Double.valueOf(sum);
		}
		case AVG: {
			double sum = 0.0;
			for (int i = 0; i < last; i++) {
				double value = getDouble(values.getColumn(i)) * getWeight(i);
				sum += value;
			}
			return Double.valueOf(sum / last);
		}
		default:
			return null;
		}
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, true);
	}

	protected void validateParameters() throws ConfigurationException {
		String modeString = getParameter("aggregate", "NONE");
		try {
			mode = Modes.valueOf(modeString.toUpperCase());
			setValueType(Double.class);
		} catch (Exception e) {
			throw new ConfigurationException("Parameter aggregate has to be set to either sum, min, max, avg or count", e);
		}
	}

}
