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

package com.proclos.etl.core.source.filter;

import java.util.regex.Pattern;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Evaluates if a number lies within a specific numeric range
 * 
 * @author Christian Schwarzinger
 *
 */
public class RangeEvaluator implements IEvaluator {

	private Pattern rangePattern;
	private double startRange = 0;
	private double endRange = -1;
	private boolean includeStart = true;
	private boolean includeEnd = true;
	private IEvaluator delegate = null;
	boolean ignoreCase = true;

	public RangeEvaluator(String definition, boolean ignoreCase) throws ConfigurationException {
		if (definition == null)
			throw new ConfigurationException("Missing value in Expression.");
		String regex = "(\\[|\\()(\\-?\\d*\\.?\\d*),(\\-?\\d*\\.?\\d*)(\\]|\\))";
		this.ignoreCase = ignoreCase;
		rangePattern = Pattern.compile(regex);
		if (rangePattern.matcher(definition).matches() && !definition.equals("[,]")) {
			String startString = definition.split(",")[0];
			String startMode = startString.substring(0, 1);
			startString = startString.substring(1);
			String endString = definition.split(",")[1];
			String endMode = endString.substring(endString.length() - 1, endString.length());
			endString = endString.substring(0, endString.length() - 1);
			// no start: everything up to the end. (Double.MIN_VALUE is the smallest positive number, not the lowest one.)
			startRange = (startString.trim().isEmpty() ? -Double.MAX_VALUE : Double.parseDouble(startString));
			endRange = (endString.trim().isEmpty() ? Double.MAX_VALUE : Double.parseDouble(endString));
			if (startMode.equals("("))
				includeStart = false;
			if (endMode.equals(")"))
				includeEnd = false;
			if (includeStart && includeEnd && startRange > endRange) {
				throw new ConfigurationException("Range start should be less or equal to the range end.");
			}
		} else {
			try {
				delegate = new AlphaRangeEvaluator(definition, ignoreCase);
			} catch (Exception e) {
				throw new ConfigurationException("Range definition is not valid: " + definition + ". The format of a range is: [from,to]", e);
			}
			throw new ConfigurationException("Range definition " + definition + " contains non-numerical values");
		}
	}

	private boolean evaluateStart(Double value) {
		if (includeStart)
			return (startRange <= value);
		return (startRange < value);
	}

	private boolean evaluateEnd(Double value) {
		if (includeEnd)
			return (value <= endRange);
		return (value < endRange);
	}

	protected boolean evaluateRange(Double value) {
		return evaluateStart(value) && evaluateEnd(value);
	}

	public double getStart() {
		return startRange;
	}

	public double getEnd() {
		return endRange;
	}

	public boolean evaluate(Object value) throws ComponentRuntimeException {
		if (delegate != null) {
			return delegate.evaluate(value);
		}
		if (value == null)
			return false;
		if (value instanceof Double)
			return evaluateRange((Double) value);
		try {
			double v = Double.parseDouble(value.toString());
			return evaluateRange(v);
		} catch (NumberFormatException e) {
			// not a number: in no range
		}
		return false;
	}

	@Override
	public boolean isIgnoreCase() {
		return ignoreCase;
	}

}
