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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Holds and evaluates a set of conditions. Evaluation is delegated to the IEvaluator objects contained in each condition.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Conditions<T extends Condition> {

	public static enum LogicalOperators {
		AND, OR
	}

	private HashMap<String, LinkedList<T>> conditions;

	public static final String scriptKey = "#script";

	public static enum Modes {
		/**
		 * Accept the input, if evaluation returns true
		 */
		ACCEPT,
		/**
		 * deny / reject the input, if evaluation returns true
		 */
		DENY,
		/**
		 * Keep of what was accepted so far only the input for which evaluation returns true. Used by the dimension
		 * filter (rules applied in order on a set of elements); a row filter does not offer it.
		 */
		RESTRICT
	}

	public Conditions() {
		conditions = new HashMap<String, LinkedList<T>>();
	}

	protected abstract T createCondition();

	protected String getConditionKey(String name) {
		return name;
	}

	protected T setupCondition(String alias, String mode, IEvaluator evaluator) {
		T condition = createCondition();
		condition.fieldName = alias;
		condition.mode = Modes.valueOf(mode.toUpperCase());
		condition.evaluator = evaluator;
		return condition;
	}

	/**
	 * adds a condition.
	 * 
	 * @param mode      the {@link Modes mode} to operate the condition in.
	 * @param evaluator the evaluator to use for the condition
	 * @param fieldName the input field name this condition affects
	 * @return
	 */
	public T addCondition(String mode, IEvaluator evaluator, String fieldName) {
		T condition = setupCondition(fieldName, mode, evaluator);
		String key = getConditionKey(fieldName);
		LinkedList<T> list = conditions.get(key);
		if (list == null) {
			list = new LinkedList<T>();
			conditions.put(key, list);
		}
		list.add(condition);
		return condition;
	}

	/**
	 * evaluates all conditions in chained form for a given input field. Operates analogous to a firewall rule chain.
	 * 
	 * @param fieldName the input field, which conditions have to affect
	 * @param value     the value to evaluate via the conditions
	 * @return true, if the value passes the
	 */
	public boolean evaluate(String fieldName, Object value) throws ComponentRuntimeException {
		List<T> l = getConditions(fieldName);
		boolean accept = false;
		boolean deny = false;
		for (Condition condition : l) {
			boolean result = condition.evaluate(value);
			if (result) {
				if (condition.mode.equals(Modes.DENY)) {
					accept = false;
					deny = true;
				} else {
					accept = true;
					deny = false;
				}
			}
		}
		return (accept && !deny);
	}

	/**
	 * gets all the input field names, where there are conditions defined for.
	 * 
	 * @return a set of input field names
	 */
	public Set<String> getFieldNames() {
		Set<String> result = new HashSet<String>();
		result.addAll(conditions.keySet());
		result.remove(scriptKey);
		return result;
	}

	public List<T> getConditions(String key) {
		List<T> result = conditions.get(key);
		return (result != null) ? result : new LinkedList<T>();
	}

	public List<T> getAllConditions() {
		List<T> result = new ArrayList<T>();
		for (List<T> c : conditions.values()) {
			result.addAll(c);
		}
		return result;
	}

}
