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

import java.util.StringTokenizer;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;

public class Split extends Function {

	private String separator;
	private int occurence;
	private String defaultValue;

	@Override
	protected Object transform(Row inputs) {
		String input = inputs.getColumn(0).getValueAsString();
		// split() from java.lang.String not used because it's based on regular expressions. Here just Strings are used as separators
		StringTokenizer stringtokenizer = new StringTokenizer(input, separator);
		for (int i = 1; stringtokenizer.hasMoreElements() && i <= occurence; i++) {
			String s = stringtokenizer.nextToken();
			if (i == occurence)
				return s;
		}
		return defaultValue;
	}

	protected void validateParameters() throws ConfigurationException {
		separator = getParameter("separator", "").replaceAll(NamingUtil.spaceValue(), " ");
		defaultValue = getParameter("default", "");
		occurence = Integer.parseInt(getParameter("occurence", "1"));
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

}
