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

import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

public abstract class CoordinateProcessor extends Processor {

	private List<CoordinateNode> coordinates;
	private Row row = new Row();

	public CoordinateProcessor(IProcessor input, Row columns) {
		// NOTE: We expect the input to be ordered as coordinates, infos, values!!
		coordinates = columns.getColumns(CoordinateNode.class);
		this.setSourceProcessor(input);
	}

	protected boolean fillCoordinates(Row inputRow) {
		if (inputRow != null) {
			for (int i = 0; i < coordinates.size(); i++) {
				CoordinateNode c = (CoordinateNode) getRow().getColumn(i);
				c.setInput(inputRow.getColumn(i));
			}
		}
		return inputRow != null;
	}

	protected boolean fillRow(Row row) throws Exception {
		return fillCoordinates(getSourceProcessor().next());
	}

	protected int getLength() {
		return coordinates.size();
	}

	protected Row getRow() {
		return row;
	}

	protected void init() throws ComponentRuntimeException {
		for (IColumn source : coordinates) {
			CoordinateNode column = ColumnNodeFactory.getInstance().createCoordinateNode(source.getName(), source);
			row.addColumn(column);
		}
	}

}
