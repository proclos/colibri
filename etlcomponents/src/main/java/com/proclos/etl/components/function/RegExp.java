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

import java.util.regex.Matcher;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;

public class RegExp extends Function {

	private String regexp;
	private String replacement;

	@Override
	protected Object transform(Row inputs) {
		String value = inputs.getColumn(0).getValueAsString();
		return value.toString().replaceAll(regexp, replacement);
	}

	protected void validateParameters() throws ConfigurationException {
		regexp = getParameter("regexp", "");
		replacement = Matcher.quoteReplacement(getParameter("replacement", "").replaceAll(NamingUtil.spaceValue(), " "));
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

}
