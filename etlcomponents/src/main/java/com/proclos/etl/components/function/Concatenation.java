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
import com.proclos.etl.core.util.NamingUtil;

/**
 * 
 * @author Christian Schwarzinger
 *
 */

public class Concatenation extends Function {
	private String template;
	private String delimiter;
	private String exclusion;
	private TemplateParser templateParser;

	protected String process(Row values, String delimiter) {
		StringBuffer sb = new StringBuffer();
		for (int i = 0; i < values.size() - 1; i++) {
			sb.append(values.getColumn(i).getValueAsString());
			sb.append(delimiter);
		}
		sb.append(values.getColumn(values.size() - 1).getValueAsString());
		return sb.toString();
	}

	/**
	 * Gets the resolved value according to the template and the actual input.
	 * 
	 * @return the resolved value
	 * @throws Exception
	 */
	protected Object transform(Row values) throws FunctionException {
		if (exclusion != null && exclusion.equals(values.getColumn(0).getValueAsString())) { // if we have an exclusion match on first input, deliver first input only
			return values.getColumn(0).getValueAsString();
		}
		if (template != null) {
			if (templateParser == null) {
				templateParser = new TemplateParser(getInputs(), template);
			}
			return templateParser.process();
		}
		// fallback to delimiter separeted values
		return process(values, delimiter);
	}

	/**
	 * Gets the template of the value of a column node. Columns are indicated by #\w#. All other parts are considered as fixed strings.
	 * 
	 * @param value: the template for the value to resolve. Example template: #a3#.#b4#: The dot seperates values from columns with name a3 and b4
	 */

	public void addInput(IColumn input) {
		super.addInput(input);
		templateParser = null;
	}

	public Class<?> getValueType() {
		return String.class;
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, true);
	}

	protected void validateParameters() throws ConfigurationException {
		template = getParameter("template", null);
		exclusion = getParameter("exclusion", null);
		if (template != null)
			template = template.replaceAll(NamingUtil.spaceValue(), " ");

		delimiter = getParameter("delimiter", "").replaceAll(NamingUtil.spaceValue(), " ");

		if (template != null && !delimiter.equals("")) {
			getLog().warn("For function " + getName() + " either delimiter or template may be given. In this case only template will be evaluated.");
		}

		if ((template == null || template.isEmpty()) && delimiter.equals("")) {
			template = "";
			for (int i = 0; i < getInputs().size(); i++) {
				template = template.concat("#{_input" + (i + 1) + "}");
			}
		}
	}

}
