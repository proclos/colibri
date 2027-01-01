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

import java.util.Map;

import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.ColumnNode;
import com.proclos.etl.core.node.IColumn;

/**
 * A binding of a transform's nodes to their inputs ({@link BindingUtil#bindToInput}), prepared once for the per-row
 * work of {@link TransformInputProcessor} and {@link ParallelTransformInputProcessor}: no map or allocation per row.
 */
final class BoundInputs {

	private final ColumnNode[] nodes;
	private final IColumn[] inputs;
	private final IFunction[] functions; // the input as function, else null
	private final boolean[] force;

	BoundInputs(Map<ColumnNode, IColumn> binding) {
		int n = binding.size();
		nodes = new ColumnNode[n];
		inputs = new IColumn[n];
		functions = new IFunction[n];
		force = new boolean[n];
		int i = 0;
		for (Map.Entry<ColumnNode, IColumn> e : binding.entrySet()) {
			nodes[i] = e.getKey();
			inputs[i] = e.getValue();
			functions[i] = e.getValue() instanceof IFunction f ? f : null;
			i++;
		}
	}

	/**
	 * Connects every node to its input again (a calculated value detaches a node from its input), then sets the nodes of
	 * the functions to be evaluated in any case ({@link IFunction#isForceEval()}, as it was before this row's evaluation)
	 * to their value.
	 */
	void apply() {
		for (int i = 0; i < nodes.length; i++) {
			force[i] = functions[i] != null && functions[i].isForceEval();
			nodes[i].setInput(inputs[i]);
		}
		for (int i = 0; i < nodes.length; i++) {
			if (force[i]) {
				nodes[i].setValue(functions[i].getValue());
			}
		}
	}
}
