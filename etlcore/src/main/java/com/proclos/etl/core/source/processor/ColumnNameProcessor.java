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

package com.proclos.etl.core.source.processor;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;

public class ColumnNameProcessor extends Processor {

	private Row sourceOutput;
	private Row resultRow;
	private int index = 0;
	private String alias;

	public ColumnNameProcessor(Row sourceOutput, String alias) {
		this.sourceOutput = sourceOutput;
		this.alias = alias;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (index >= sourceOutput.size())
			return false;
		else {
			resultRow.getColumn(alias).setValue(sourceOutput.getColumn(index).getName());
			index++;
			return true;
		}
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return resultRow;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		resultRow = new Row();
		resultRow.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(alias, null));
	}

	@Override
	protected void cleanUp() {

	}

}
