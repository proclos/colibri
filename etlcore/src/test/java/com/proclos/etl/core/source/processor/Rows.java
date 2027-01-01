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

import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

/** A source of constant rows, for tests. */
public class Rows extends Processor {

	private final Row row = new Row();
	private final List<Object[]> rows;
	private int next = 0;

	public Rows(String columns, Object[]... rows) throws ComponentRuntimeException {
		this.rows = List.of(rows);
		for (String name : columns.split(",")) {
			row.addColumn(new Column(name));
		}
		initialize();
	}

	@Override
	protected boolean fillRow(Row target) {
		if (next == rows.size()) {
			return false;
		}
		Object[] values = rows.get(next++);
		for (int i = 0; i < values.length; i++) {
			target.getColumn(i).setValue(values[i]);
		}
		return true;
	}

	@Override
	protected Row getRow() {
		return row;
	}

	@Override
	protected void init() {
		// nothing to prepare
	}

	@Override
	protected void cleanUp() {
		// nothing to release
	}
}
