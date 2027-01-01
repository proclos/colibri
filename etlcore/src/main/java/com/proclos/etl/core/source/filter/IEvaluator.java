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

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * Interface for all Evaluators to implement used in Filters
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IEvaluator {

	/**
	 * evaluates an expression if it matches certain criteria defined by the implementing classes.
	 * 
	 * @param expression the expression to evaluate
	 * @return true if expression fulfills the criteria specified by the implementing evaluator
	 */
	public boolean evaluate(Object expression) throws ComponentRuntimeException;

	public default <T extends Object> Collection<T> evaluateList(Collection<T> expressions) throws ComponentRuntimeException {
		Set<T> result = new LinkedHashSet<>();
		for (T expression : expressions) {
			if (evaluate(expression)) {
				result.add(expression);
			}
		}
		return result;
	}

	public default Collection<? extends IElement> evaluateTree(IDimension dimension) throws ComponentRuntimeException {
		return evaluateList(dimension.getElementsSet());
	}

	public boolean isIgnoreCase();

}
