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

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class AliasProcessor extends Processor {

	private Row row;
	private IAliasMap map;

	public AliasProcessor(IProcessor source, IAliasMap map) {
		setSourceProcessor(source);
		this.map = map;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		return getSourceProcessor().next() != null;
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		row = new Row();
		for (IColumn c : getSourceProcessor().current().getColumns()) {
			row.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(c.getName(), c));
		}
		row.setAliases(map);
	}

	@Override
	protected void cleanUp() {

	}

}
