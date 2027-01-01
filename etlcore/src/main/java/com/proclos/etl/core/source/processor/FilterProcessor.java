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
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.RowFilter;

public class FilterProcessor extends Processor {

	private RowFilter filter;
	private Row projection;
	private Row row;

	public FilterProcessor(IProcessor sourceProcessor, RowFilter filter, Row projection) throws ComponentRuntimeException {
		setSourceProcessor(sourceProcessor);
		this.filter = filter;
		this.projection = projection;
	}

	protected boolean evaluateFilters() throws ComponentRuntimeException {
		if (filter != null) {
			if (!filter.evaluate(getSourceProcessor().current()))
				return false;
		}
		return true;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		do {
			Row r = getSourceProcessor().next();
			if (r == null)
				return false;
		} while (!evaluateFilters());
		return true;
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row != null ? row : getSourceProcessor().current();
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (filter != null) {
			this.filter.init(getSourceProcessor().current());
		}
		if (projection != null && projection.size() > 0) {
			row = new Row();
			Row input = getSourceProcessor().current();
			for (IColumn c : input.getColumns()) {
				if (projection.containsColumn(c.getName())) {
					row.addColumn(c);
				}
			}
		}
	}

	@Override
	protected void cleanUp() {

	}

}