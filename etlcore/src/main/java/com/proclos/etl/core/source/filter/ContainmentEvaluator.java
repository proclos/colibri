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

import com.proclos.etl.core.component.ConfigurationException;

/**
 * Evaluates if an object equals an other object held by this evaluator
 * 
 * @author Christian Schwarzinger
 *
 */
public class ContainmentEvaluator implements IEvaluator {

	private String object;
	private boolean ignoreCase;

	public ContainmentEvaluator(String object, boolean ignoreCase) throws ConfigurationException {
		if (object == null)
			throw new ConfigurationException("Missing value in Expression.");
		this.object = object;
		this.ignoreCase = ignoreCase;
	}

	public boolean evaluate(Object expression) {
		return expression == null ? false
				: (ignoreCase ? expression.toString().toLowerCase().contains(object.toLowerCase()) : expression.toString().contains(object));
	}

	public Object getContainmentValue() {
		return object;
	}

	@Override
	public boolean isIgnoreCase() {
		return ignoreCase;
	}

}
