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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * Evaluates if an object equals an other object held by this evaluator
 * 
 * @author Christian Schwarzinger
 *
 */
public class EqualityEvaluator implements IEvaluator {

	private String object;
	private boolean ignoreCase;

	public EqualityEvaluator(String object, boolean ignoreCase) throws ConfigurationException {
		if (object == null)
			throw new ConfigurationException("Missing value in Expression.");
		this.object = object;
		this.ignoreCase = ignoreCase;
	}

	public boolean evaluate(Object expression) {
		return expression == null ? false : (ignoreCase ? object.equalsIgnoreCase(expression.toString()) : object.equals(expression.toString()));
	}

	public Object getEqualityValue() {
		return object;
	}

	public boolean isIgnoreCase() {
		return ignoreCase;
	}

	// optimization for tree
	public Collection<? extends IElement> evaluateTree(IDimension dimension) throws ComponentRuntimeException {
		List<IElement> result = new ArrayList<>();
		IElement element = dimension.getElementByName(object); // dimension keys are case insensitive. element itself holds name in case form
		if (element != null && (ignoreCase || evaluate(element.getName()))) {
			result.add(element);
		}
		return result;
	}

}
