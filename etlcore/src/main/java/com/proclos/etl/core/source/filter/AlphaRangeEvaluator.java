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

/**
 * Evaluates if an alphanumeric expression lies within a specific range
 * 
 * @author Christian Schwarzinger
 *
 */
public class AlphaRangeEvaluator implements IEvaluator {

	private String startString;
	private String endString;
	private boolean includeStart = true;
	private boolean includeEnd = true;
	private boolean ignoreCase = true;

	public AlphaRangeEvaluator(String definition, boolean ignoreCase) throws ConfigurationException {
		if (definition == null)
			throw new ConfigurationException("Missing value in Expression.");
		this.ignoreCase = ignoreCase;
		String regex = "[\\[\\(].*[\\]\\)]";
		Pattern rangePattern = Pattern.compile(regex);
		if (definition.indexOf(',') == -1 || definition.indexOf(',') != definition.lastIndexOf(','))
			throw new ConfigurationException("Alphanumeric range definition should contain only one comma: " + definition);
		if (rangePattern.matcher(definition).matches()) {
			startString = definition.split(",")[0];
			String startMode = startString.substring(0, 1);
			startString = startString.substring(1);
			endString = definition.split(",")[1];
			String endMode = endString.substring(endString.length() - 1, endString.length());
			endString = endString.substring(0, endString.length() - 1);
			if (startMode.equals("("))
				includeStart = false;
			if (endMode.equals(")"))
				includeEnd = false;
			startString = startString.trim();
			endString = endString.trim();
		} else
			throw new ConfigurationException("Alphanumeric range definition is not valid: " + definition
					+ ", the regular expression can only start/end with characters [/] respectively (for inclusive start/end) or ( / ) respectively (execlusive start/end).");
	}

	private Integer compare(String value1, String value2) {
		return ignoreCase ? value1.compareToIgnoreCase(value2) : value1.compareTo(value2);
	}

	private boolean evaluateStart(String value) {
		if (startString.isEmpty())
			return true;
		return (includeStart) ? (compare(startString, value) <= 0) : (compare(startString, value) < 0);
	}

	private boolean evaluateEnd(String value) {
		if (endString.isEmpty())
			return true;
		return (includeEnd) ? (compare(endString, value) >= 0) : (compare(endString, value) > 0);
	}

	public boolean evaluate(Object value) {
		if (value == null)
			return false;
		return evaluateStart(value.toString()) && evaluateEnd(value.toString());
	}

	@Override
	public boolean isIgnoreCase() {
		return ignoreCase;
	}

}
