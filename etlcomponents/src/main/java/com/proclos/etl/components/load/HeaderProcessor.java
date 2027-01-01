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

package com.proclos.etl.components.load;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

public class HeaderProcessor extends Processor {

	private boolean headerProcessed = false;
	private Row row;

	public HeaderProcessor(IProcessor processor) {
		this.setSourceProcessor(processor);
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (!headerProcessed) {
			for (IColumn c : row.getColumns()) {
				c.setValue(c.getName());
				c.setValueType(String.class);
			}
			headerProcessed = true;
			return true;
		} else {
			boolean hasData = getSourceProcessor().next() != null;
			if (hasData) {
				for (int i = 0; i < row.size(); i++) {
					IColumn c = row.getColumn(i);
					IColumn source = getSourceProcessor().current().getColumn(i);
					c.setValue(source.getValue());
					c.setValueType(source.getValueType());
				}
			}
			return hasData;
		}
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		row = getSourceProcessor().current().clone();
	}

	@Override
	protected void cleanUp() {

	}

}
