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

package com.proclos.colibriweb.olap.transfer;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.Processor;

/**
 * The rows of a drill-through that the source installation ran (OLAP transfer): typed columns as the source's store has them, the
 * values as text, turned back into numbers where the column is numeric. Has no owner component; {@code StoreHelper.executeInternal}
 * only reads it.
 */
public class RowsProcessor extends Processor {

	private final List<TransferDrillthrough.Column> columns;
	private final List<List<String>> rows;
	private Iterator<List<String>> iterator;
	private Row row;

	public RowsProcessor(List<TransferDrillthrough.Column> columns, List<List<String>> rows) {
		this.columns = columns;
		this.rows = rows;
	}

	private static Class<?> type(String name) {
		try {
			return name != null ? Class.forName(name) : String.class;
		} catch (ClassNotFoundException e) {
			return String.class;
		}
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		row = new Row();
		for (TransferDrillthrough.Column c : columns) {
			Column column = new Column(c.name());
			column.setValueType(type(c.type()));
			row.addColumn(column);
		}
		iterator = rows.iterator();
	}

	private static Object value(Class<?> type, String text) {
		if (text == null) {
			return null;
		}
		try {
			if (Integer.class.equals(type)) {
				return Integer.valueOf(text);
			}
			if (Long.class.equals(type)) {
				return Long.valueOf(text);
			}
			if (Double.class.equals(type)) {
				return Double.valueOf(text);
			}
			if (BigDecimal.class.equals(type)) {
				return new BigDecimal(text);
			}
		} catch (NumberFormatException e) {
			// keep the text
		}
		return text;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (iterator == null || !iterator.hasNext()) {
			return false;
		}
		List<String> values = iterator.next();
		for (int i = 0; i < row.size(); i++) {
			row.getColumn(i).setValue(value(row.getColumn(i).getValueType(), i < values.size() ? values.get(i) : null));
		}
		return true;
	}

	@Override
	protected Row getRow() {
		return row;
	}

	@Override
	protected void cleanUp() {
		iterator = null;
	}
}
