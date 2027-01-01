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
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.Conditions.LogicalOperators;
import com.proclos.etl.core.util.Errors;

/**
 * Filter, which may impose a chain of conditions on every column of a row and finally evaluates if a the row of data is to be accepted or rejected dependent on the junction of
 * evaluations of these conditions. junction may be a conjunction or a disjunction.
 * 
 * @author Christian Schwarzinger
 *
 */
public class RowFilter {

	public static enum Operators {
		equal, contains, like, between, alpha_range, inRange, inAlphaRange, isEmpty, script, inLevelRange;

		public IEvaluator getEvaluator(String value, boolean ignoreCase) throws ConfigurationException {
			switch (this) {
			case equal:
				return new EqualityEvaluator(value, ignoreCase);
			case contains:
				return new ContainmentEvaluator(value, ignoreCase);
			case like:
				return new RegexEvaluator(value, ignoreCase);
			case inRange:
				return new RangeEvaluator(value, ignoreCase);
			case inAlphaRange:
				return new AlphaRangeEvaluator(value, ignoreCase);
			case between: // obsolete
				return new RangeEvaluator(value, ignoreCase);
			case alpha_range: // obsolete
				return new AlphaRangeEvaluator(value, ignoreCase);
			case isEmpty:
				return new EmptyEvaluator(value);
			case inLevelRange:
				return new LevelRangeEvaluator(value, ignoreCase);
			default:
				return null;
			}
		}
	}

	private TableConditions conditions = new TableConditions();

	private LogicalOperators combination = LogicalOperators.AND;
	private List<IColumn> filterColumns = new ArrayList<>();

	public RowFilter(LogicalOperators combination) {
		this.combination = combination;
	}

	public List<IColumn> getFilterColumns() {
		return filterColumns;
	}

	private IColumn getColumn(Row row, String name) throws ComponentRuntimeException {
		IColumn column = row.getColumn(name);
		if (column == null) {
			throw new ComponentRuntimeException("The filter names column " + name + ", which the source doesn't have. It has: " + String.join(", ", row.getColumnNames()));
		}
		return column;
	}

	private boolean evaluateConditions(Row row) throws Exception {

		// todo: check problem with global filterColumns (#14166)

		if (combination.equals(LogicalOperators.OR)) {
			for (IColumn column : filterColumns) {
				String value = column.getValueAsString();
				boolean result = getConditions().evaluate(column.getName(), value);
				if (result)
					return true;
			}
			return false;
		} else { // AND
			for (IColumn column : filterColumns) {
				String value = column.getValueAsString();
				boolean result = getConditions().evaluate(column.getName(), value);
				if (!result)
					return false;
			}
			return true;
		}
	}

	private boolean evaluateScript(Row row) throws Exception {
		if (!getConditions().getConditions(Conditions.scriptKey).isEmpty()) // there are script conditions
			return getConditions().evaluate(Conditions.scriptKey, row);
		else // there are no script conditions. return true in mode AND and false in mode OR
			return combination.equals(LogicalOperators.AND);
	}

	/**
	 * evaluates if the given row should be accepted or rejected.
	 * 
	 * @param row the row to evaluate
	 * @return true, if the row should be accepted, false otherwise
	 * @throws ComponentRuntimeException if that can't be said, e.g. because the filter's script fails: such a row is neither taken nor left out
	 */
	public boolean evaluate(Row row) throws ComponentRuntimeException {
		try {
			if (combination.equals(LogicalOperators.OR))
				return evaluateConditions(row) || evaluateScript(row);
			else
				return evaluateConditions(row) && evaluateScript(row);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to evaluate filter expression: " + Errors.describe(e), e);
		}
	}

	/**
	 * gets the conditions imposed on this row filter.
	 * 
	 * @return
	 */
	public TableConditions getConditions() {
		return conditions;
	}

	/** Looks up the columns the filter names; one that the source doesn't have is an error. */
	public void init(Row row) throws ComponentRuntimeException {
		filterColumns = new ArrayList<IColumn>();
		for (String key : getConditions().getFieldNames()) {
			filterColumns.add(getColumn(row, key));
		}
	}

}
