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

package com.proclos.etl.core.config.source;

import java.util.List;
import java.util.Properties;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.scriptapi.ScriptExecutor;
import com.proclos.etl.core.source.filter.Conditions;
import com.proclos.etl.core.source.filter.IEvaluator;
import com.proclos.etl.core.source.filter.RegexEvaluator;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.source.filter.ScriptEvaluator;
import com.proclos.etl.core.source.filter.Conditions.LogicalOperators;
import com.proclos.etl.core.source.filter.Conditions.Modes;
import com.proclos.etl.core.source.filter.RowFilter.Operators;

/**
 * Filter Configurator class used for filtered Sources
 * 
 * @author Christian Schwarzinger
 *
 */
public class FilterConfigurator extends BasicConfigurator {

	private IContext context;

	public FilterConfigurator(IContext context, Properties parameters) {
		this.context = context;
		addParameter(context.getParameter());
		addParameter(parameters);
	}

	public FilterConfigurator() {
	}

	/**
	 * gets the configured filter object from XML
	 * 
	 * @param filter
	 * @return the filter object
	 * @throws ConfigurationException
	 */
	public RowFilter getFilter(Element filter) throws ConfigurationException {
		RowFilter sourcefilter = null;
		if (filter != null) {
			sourcefilter = new RowFilter(LogicalOperators.valueOf(filter.getAttributeValue("type", "AND").toUpperCase()));
			for (Element input : getChildren(filter, "input")) {
				String alias = input.getAttributeValue("nameref");
				List<Element> ops = input.getChildren();
				if ("deny".equals(ops.get(0).getAttributeValue("type"))) {
					sourcefilter.getConditions().addCondition("accept", new RegexEvaluator(".", false), alias);
				}
				for (int i = 0; i < ops.size(); i++) {
					Element op = ops.get(i);
					IEvaluator evaluator = getEvaluator(op);
					sourcefilter.getConditions().addCondition(op.getAttributeValue("type", "accept"), evaluator, alias);
				}
			}
			for (Element script : getChildren(filter, "script")) {
				String engineName = script.getAttributeValue("type", ScriptExecutor.GROOVY);
				sourcefilter.getConditions().addCondition(Modes.ACCEPT.toString(), new ScriptEvaluator(context, script.getTextTrim(), engineName),
						Conditions.scriptKey);
			}
		}
		return sourcefilter;
	}

	/**
	 * @param op
	 * @return
	 * @throws ConfigurationException
	 */
	public IEvaluator getEvaluator(Element op) throws ConfigurationException {
		Operators operator = Operators.valueOf(op.getAttributeValue("operator", Operators.like.toString()));
		String value = op.getAttributeValue("value");
		boolean ignoreCase = Boolean.parseBoolean(op.getAttributeValue("ignoreCase", String.valueOf(!operator.equals(Operators.like)))); // backwards compatibility

		IEvaluator evaluator = operator.getEvaluator(value, ignoreCase);
		if (evaluator == null) {
			throw new ConfigurationException("Filter operator " + operator + " is not defined.");
		}
		return evaluator;
	}

}
