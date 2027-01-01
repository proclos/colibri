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

package com.proclos.etl.core.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Stream;


import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.RegexEvaluator;
import com.proclos.etl.core.source.filter.Conditions.LogicalOperators;
import com.proclos.etl.core.source.filter.Conditions.Modes;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.source.filter.RowFilter.Operators;
import com.proclos.etl.core.source.processor.FilterProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.writer.CSVWriter;

/**
 * API for easy handling of Source processors. Especially useful for scripting functions and jobs
 * 
 * @author afroehlich
 *
 */
public class Source {

	private IProcessor processor;
	private Row row;
	private final BiConsumer<String, Throwable> errors;

	/** @param errors takes what goes wrong while reading, to fail the run */
	protected Source(IProcessor processor, BiConsumer<String, Throwable> errors) {
		this.processor = processor;
		this.errors = errors;
	}

	/**
	 * Gets the next row of data from the Source processor
	 * 
	 * @return false if no more rows are found, otherwise true
	 */
	public boolean nextRow() {
		try {
			row = processor.next();
		} catch (ComponentRuntimeException e) {
			errors.accept("Failed to retrieve next row in source " + processor.getName() + ": " + Errors.describe(e), Errors.internal(e));
			return false;
		}
		return (row != null);
	}

	private IColumn getColumn(String name, String methodName) {
		if (row == null) {
			errors.accept("Error in method " + methodName + ": No row is fetched yet for source " + processor.getName() + ". Use method nextRow() first.", null);
			return null;
		} else if (row.getColumn(name) == null) {
			errors.accept("Error in method " + methodName + ": Column " + name + " does not exist in source " + processor.getName(), null);
			return null;
		}
		return row.getColumn(name);
	}

	/**
	 * Return the value of a column in the current row
	 * 
	 * @param name
	 *            Name of the column
	 * @return
	 */
	public Object getColumnValue(String name) {
		IColumn column = getColumn(name, "getColumnValue");
		if (column == null)
			return null;
		else
			return column.getValue();
	}

	/**
	 * Return the value of a column in the current row as a String
	 * 
	 * @param name
	 *            Name of the column
	 * @return
	 */
	public String getColumnString(String name) {
		IColumn column = getColumn(name, "getColumnString");
		if (column == null)
			return null;
		else
			return column.getValueAsString();
	}

	public List<String> getResultList(String columnName) {
		List<String> result = new ArrayList<>();
		while (nextRow()) {
			IColumn column = getColumn(columnName, "getResultList");
			if (column == null) { // reported, once and not for every row
				break;
			}
			result.add(column.getValueAsString());
		}
		return result;
	}

	public Stream<Object> getStream(String columnName) {
		List<Object> result = new ArrayList<>();
		while (nextRow()) {
			IColumn column = getColumn(columnName, "getStream");
			if (column == null) {
				break;
			}
			result.add(column.getValue());
		}
		return result.stream();
	}

	/**
	 * Close the Source processor
	 */
	public void close() {
		processor.close();
	}

	public String asCsv() throws ComponentRuntimeException {
		StringWriter out = new StringWriter();
		CSVWriter writer = new CSVWriter(out);
		writer.write(processor);
		return writer.getLinesOut() > 0 ? out.toString() : null;
	}

	public Map<Object, Object> asMap(String key, String value) {
		Map<Object, Object> result = new HashMap<>();
		String method = "asMap";
		while (nextRow()) {
			IColumn keyColumn = getColumn(key, method);
			IColumn valueColumn = getColumn(value, method);
			if (keyColumn == null || valueColumn == null) {
				break;
			}
			result.put(keyColumn.getValue(), valueColumn.getValue());
		}
		return result;
	}

	public Map<String, Object> asMap() {
		if (row != null) {
			return row.asMap();
		}
		return new HashMap<>();
	}

	public void filter(String column, String operator, String value) {
		filter(column, operator, value, true, true);
	}

	public void filter(String column, String operator, String value, boolean mode, boolean ignoreCase) {
		try {
			RowFilter sourcefilter = new RowFilter(LogicalOperators.AND);
			Operators op = Operators.valueOf(operator);
			if (!mode) { // only denying: everything else is accepted, as in a component's filter
				sourcefilter.getConditions().addCondition(Modes.ACCEPT.toString(), new RegexEvaluator(".", false), column);
			}
			sourcefilter.getConditions().addCondition(mode ? Modes.ACCEPT.toString() : Modes.DENY.toString(), op.getEvaluator(value, ignoreCase), column);
			FilterProcessor fp = new FilterProcessor(processor, sourcefilter, null);
			processor.getOwner().initProcessor(fp, Facets.HIDDEN);
			processor = fp;
		} catch (Exception e) {
			errors.accept("Failed to define filter: " + Errors.describe(e), Errors.internal(e));
		}
	}

}
