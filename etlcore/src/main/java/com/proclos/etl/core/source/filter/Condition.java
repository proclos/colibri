/*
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

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.filter.Conditions.Modes;

/**
 * Holds and evaluates a single condition. Evaluation is delegated to the IEvaluator objects contained in the condition.
 * 
 * @author Christian Schwarzinger
 *
 */
public class Condition {
	protected String fieldName;
	protected IEvaluator evaluator;
	protected Modes mode = Modes.ACCEPT;

	/**
	 * gets the name of an input field this condition matches for
	 * 
	 * @return the input field name
	 */
	public String getFieldName() {
		return fieldName;
	}

	/**
	 * gets the evaluator doing the basic evaluation for this condition
	 * 
	 * @return the evaluator
	 */
	public IEvaluator getEvaluator() {
		return evaluator;
	}

	/**
	 * gets the mode this condition operates in
	 * 
	 * @return the operation mode
	 */
	public Modes getMode() {
		return mode;
	}

	/**
	 * evaluates if the given object matches the condition
	 * 
	 * @param value the object to evaluate
	 * @return true, if the object matches, false otherwise
	 */
	public boolean evaluate(Object value) throws ComponentRuntimeException {
		return evaluator.evaluate(value);
	}
}