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

package com.proclos.etl.core.transform;

import java.util.HashMap;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.ColumnNode;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.node.ValueNode.Operations;

public class BindingUtil {

	private String componentName;
	private FunctionManager functionManager;
	private Row columns;
	private IColumn rowcountColumn;

	public BindingUtil(Row columns, FunctionManager functionManager, IColumn rowcountColumn, String componentName) {
		this.columns = columns;
		this.functionManager = functionManager;
		this.rowcountColumn = rowcountColumn;
		this.componentName = componentName;
	}

	/**
	 * Finds the input Colum for a pipeline object Starts with the datasource, then searches the transformations
	 * 
	 * @param name       the name of the input Column
	 * @param datasource the datasource to search
	 * @return the input column
	 */
	private IColumn findInput(String name, Row row, boolean isConstant) throws ComponentRuntimeException {
		if (isConstant)
			return null;
		// search in functions
		IColumn c = functionManager.get(name);
		// use datasource columns if not found
		if (c == null)
			c = row.getColumn(name);
		if (c == null) {
			// look if input is a normalization measure, which is built in normalization process
			List<ValueNode> values = columns.getColumns(ValueNode.class);
			for (int i = 0; i < values.size(); i++) {
				ValueNode v = (ValueNode) values.get(i);
				if (v.getOperation().equals(Operations.NORMALIZE) && name.equals(v.getTarget()))
					return null;
			}
			// else throw exception
			throw new ComponentRuntimeException("Cannot bind to input " + name + " in Transform " + componentName + ": no source column or function of "
					+ "that name (a name the target gives a column is no input). Source columns: " + names(row.getColumnNames()) + "; functions: "
					+ names(java.util.Arrays.stream(functionManager.getAll()).map(IFunction::getName).toList()));
		}
		return c;
	}

	/** At most 40 names, for an error message. */
	private static String names(List<String> names) {
		if (names.isEmpty()) {
			return "none";
		}
		return names.size() <= 40 ? String.join(", ", names) : String.join(", ", names.subList(0, 40)) + ", … (" + names.size() + ")";
	}

	private void detectCyclicInputs(IFunction t, Row denied, Row allowed) throws ComponentRuntimeException {
		for (ColumnNode c : t.getInputs().getColumns(ColumnNode.class)) {
			// cyclic input if column is not a constant and name matches tagged input node. We do allow redefinition of existing (non function) input as function however.
			if (c.isEmpty() && denied.containsColumn(c.getInputName()) && !(allowed.containsColumn(c.getInputName()) && c.getInputName().equals(t.getName()))) {
				throw new ComponentRuntimeException("Cyclic dependency in input of function " + t.getName() + " detected: " + c.getName());
			}
			denied.addColumn(c);
			CoordinateNode cn = (CoordinateNode) c;
			if (cn.getInput() instanceof IFunction)
				detectCyclicInputs((IFunction) cn.getInput(), denied, allowed);
			denied.removeColumn(c);
		}
	}

	private HashMap<ColumnNode, IColumn> bindFunctions(Row row) throws ComponentRuntimeException {
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		// functions
		IFunction[] ts = functionManager.getAll();
		for (IFunction t : ts) {
			if (t.getInputs().size() > 0) { // function has defined inputs
				// bind input columns
				for (ColumnNode node : t.getInputs().getColumns(ColumnNode.class)) {
					if (node.isEmpty()) { // not a constant
						IColumn input = null;
						// try first to take column from input, if function name is equal to its input to avoid cycle.
						if (t.getName().equals(node.getInputName()))
							input = row.getColumn(node.getInputName());
						if (input == null)
							input = findInput(node.getInputName(), row, false);
						node.setInput(input);
						binding.put(node, input);
					}
				}
			}
			t.setRowCountColumn(rowcountColumn);
		}
		// 2nd pass cycle dectection after all inputs have been assigned.
		for (IFunction t : ts) {
			if (t.getInputs().size() > 0) { // function has defined inputs
				for (ColumnNode node : t.getInputs().getColumns(ColumnNode.class)) {
					if (node.isEmpty()) { // not a constant
						IColumn input = node.getInput();
						if (input instanceof IFunction) {
							Row r = new Row();
							r.addColumn(t);
							detectCyclicInputs((IFunction) input, r, row);
						}
					}
				}
			}
			t.setRowCountColumn(rowcountColumn);
		}
		return binding;
	}

	private HashMap<ColumnNode, IColumn> bindLevels(Row row) throws ComponentRuntimeException {
		// levels
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		List<LevelNode> levels = columns.getColumns(LevelNode.class);
		for (int i = 0; i < levels.size(); i++) {
			LevelNode n = levels.get(i);
			IColumn input = findInput(n.getInputName(), row, !n.isEmpty());
			n.setInput(input);
			binding.put(n, input);
			Row attributes = n.getAttributes();
			for (AttributeNode c : attributes.getColumns(AttributeNode.class)) {
				input = findInput(c.getInputName(), row, !c.isEmpty());
				// if not constant
				if (input != null) {
					c.setInput(input);
					binding.put(c, input);
				}
			}
			// finally check weight node, which is not an attribute any more
			ColumnNode w = n.getWeightNode();
			if (w != null && w.isEmpty()) { // weight node with reference
				input = findInput(w.getInputName(), row, false);
				w.setInput(input);
				binding.put(w, input);
			}
		}
		return binding;
	}

	private HashMap<ColumnNode, IColumn> bindCoordinates(Row row) throws ComponentRuntimeException {
		// coordinates
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		List<CoordinateNode> coordinates = columns.getColumns(CoordinateNode.class);
		for (int i = 0; i < coordinates.size(); i++) {
			CoordinateNode n = coordinates.get(i);
			IColumn input = findInput(n.getInputName(), row, !n.isEmpty());
			n.setInput(input);
			binding.put(n, input);
		}
		return binding;
	}

	private HashMap<ColumnNode, IColumn> bindAttributes(Row row) throws ComponentRuntimeException {
		// coordinates
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		List<AttributeNode> attributes = columns.getColumns(AttributeNode.class);
		for (int i = 0; i < attributes.size(); i++) {
			AttributeNode n = attributes.get(i);
			IColumn input = findInput(n.getInputName(), row, !n.isEmpty());
			n.setInput(input);
			binding.put(n, input);
		}
		return binding;
	}

	private HashMap<ColumnNode, IColumn> bindValues(Row row) throws ComponentRuntimeException {
		// values
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		List<ValueNode> values = columns.getColumns(ValueNode.class);
		for (int i = 0; i < values.size(); i++) {
			ValueNode n = values.get(i);
			IColumn input = findInput(n.getInputName(), row, !n.isEmpty());
			n.setInput(input);
			binding.put(n, input);
		}
		return binding;
	}

	public HashMap<ColumnNode, IColumn> bindToInput(Row row) throws ComponentRuntimeException {
		HashMap<ColumnNode, IColumn> binding = new HashMap<ColumnNode, IColumn>();
		if (row != null) {
			binding.putAll(bindLevels(row));
			binding.putAll(bindCoordinates(row));
			binding.putAll(bindAttributes(row));
			binding.putAll(bindValues(row));
			binding.putAll(bindFunctions(row));
		}
		return binding;
	}

}
