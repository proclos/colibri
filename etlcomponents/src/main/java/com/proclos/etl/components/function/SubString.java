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

public class SubString extends Function {

	private int beginindex;
	private int endindex;
	private String fromSide;
	private boolean negation;

	@Override
	protected Object transform(Row inputs) {
		String input = inputs.getColumn(0).getValueAsString();
		int length = input.length();
		int from;
		int to;
		if (fromSide.equals("left")) {
			from = (beginindex - 1 > length) ? length : beginindex - 1;
			to = (endindex > length) ? length : endindex;
		} else // orientation.equals("right")
		{
			from = (endindex > length) ? 0 : length - endindex;
			to = (beginindex - 1 > length) ? 0 : length - beginindex + 1;
		}

		if (negation == true) {
			String result = "";
			if (from > 0) {
				result = input.substring(0, from);
			}
			if (to < length) {
				result = result.concat(input.substring(to, length));
			}
			return result;
		}

		return input.substring(from, to);

	}

	protected void validateParameters() throws ConfigurationException {
		try {
			String maximumEnd = ((Integer) Integer.MAX_VALUE).toString();
			beginindex = Integer.parseInt(getParameter("begin", "1"));
			endindex = Integer.parseInt(getParameter("end", maximumEnd));
			fromSide = getParameter("fromSide", "left");
			negation = Boolean.parseBoolean(getParameter("negation", "false"));

			if (!(fromSide.equals("left") || fromSide.equals("right"))) {
				throw new ConfigurationException("Parameter orientation can be set either to \"left\" or \"right\" ");
			}
		} catch (Exception e) {
			throw new ConfigurationException("Parameters have to be numerical", e);
		}
		if (beginindex < 1)
			throw new ConfigurationException("Parameter begin has to be positive");
		if (endindex < 1)
			throw new ConfigurationException("Parameter end has to be positive");
		if (beginindex > endindex)
			throw new ConfigurationException("Parameter begin has to be less or equal than parameter end");
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

}
