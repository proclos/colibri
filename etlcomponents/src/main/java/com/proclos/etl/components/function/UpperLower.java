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

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;

import org.apache.logging.log4j.LogManager;

public class UpperLower extends Function {

	private static final Logger log = LogManager.getLogger(Lookup.class);

	private HashMap<String, String> lookup;

	private static enum CaseModes {
		UPPER, LOWER, FIRSTCASE,
	}

	private CaseModes caseMode;
	private boolean verifyCase;

	/*
	 * Checks if in preceding rows a value has occurred which is case-insensitively equal to the input value (but not equal to it). In that case a Warning is raised and the first value
	 * which is case-insensitively equal is returned. Otherwise the input value is returned.
	 */
	private String getFirstCase(String input, boolean verifyCase) {
		if (lookup == null) {
			lookup = new HashMap<String, String>();
		}
		String result = lookup.get(input.toLowerCase());
		if (result != null) {
			if (verifyCase && !result.equals(input))
				log.warn("In Function " + getName() + " the values " + result + " and " + input + " differ only in case.");
			return result;
		}
		lookup.put(input.toLowerCase(), input);
		return input;
	}

	@Override
	protected Object transform(Row inputs) {
		String input = inputs.getColumn(0).getValueAsString();

		String firstCase = "";
		if (caseMode.equals(CaseModes.FIRSTCASE) || verifyCase)
			firstCase = getFirstCase(input, verifyCase);

		switch (caseMode) {
		case UPPER:
			return input.toUpperCase();
		case LOWER:
			return input.toLowerCase();
		case FIRSTCASE:
			return firstCase;
		default:
			return "";
		}
	}

	/** The first spelling is that of the whole source, not of one thread's part of the rows. */
	@Override
	public boolean isSerial() {
		return caseMode == CaseModes.FIRSTCASE || verifyCase || super.isSerial();
	}

	protected void validateParameters() throws ConfigurationException {
		String caseString = getParameter("case", "");
		try {
			caseMode = CaseModes.valueOf(caseString.toUpperCase());
		} catch (Exception e) {
			throw new ConfigurationException("Invalid parameter case: " + caseString, e);
		}
		verifyCase = getParameter("verifycase", "false").equalsIgnoreCase("true");
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

}
