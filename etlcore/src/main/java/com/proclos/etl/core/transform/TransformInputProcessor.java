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

package com.proclos.etl.core.transform;


import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.ValueNode;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

public class TransformInputProcessor extends Processor {

	private final Row row = new Row();
	private Row columns;
	private FunctionManager functions;
	private BoundInputs binding;
	private BindingUtil bindingUtil;

	public TransformInputProcessor(IProcessor sourceProcessor, FunctionManager functions, Row columns) throws ComponentRuntimeException {
		this.functions = functions.cloneManager();
		this.columns = columns.clone();
		this.setSourceProcessor(sourceProcessor);
	}

	@Override
	protected boolean fillRow(Row row) throws ComponentRuntimeException {
		Row current = getSourceProcessor().current();
		Row next = getSourceProcessor().next();
		// see if there was a change in the row structure of the underlying processor, which may occur on special processors.
		if (current != next)
			binding = new BoundInputs(bindingUtil.bindToInput(next));
		// ensure binding from input to row.
		binding.apply();
		return next != null;
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		row.addColumns(this.columns.getColumns(CoordinateNode.class));
		row.addColumns(this.columns.getColumns(ValueNode.class));
		row.addColumns(this.columns.getColumns(LevelNode.class));
		row.addColumns(this.columns.getColumns(AttributeNode.class));
		if (getSourceProcessor() != null) {
			bindingUtil = new BindingUtil(columns, functions, getSourceProcessor().getRowCountColumn(), getName());
			binding = new BoundInputs(bindingUtil.bindToInput(getSourceProcessor().current()));
		}
	}

	@Override
	protected void cleanUp() {
		for (IFunction f : functions.getAll()) {
			f.close();
		}
		functions.clear();
	}

}
