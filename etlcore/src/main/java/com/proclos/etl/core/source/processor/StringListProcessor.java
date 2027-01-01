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

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class StringListProcessor extends Processor {

	private List<String> headers;
	private Row row;
	private LinkedList<List<String>> data = new LinkedList<>();
	private Map<String, Class<?>> datatypes = new HashMap<>();

	public StringListProcessor(List<String> headers) {
		this.headers = headers;
	}

	public void addData(List<String> line) {
		data.add(line);
	}

	public void setType(String column, Class<?> type) {
		datatypes.put(column, type);
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		List<String> line = data.poll();
		if (line != null) {
			for (int i = 0; i < headers.size(); i++) {
				IColumn c = row.getColumn(i);
				if (i < line.size()) {
					c.setValue(line.get(i));
				} else {
					c.setValue(null);
				}
			}
			return true;
		}
		return false;
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		row = new Row();
		for (String h : headers) {
			IColumn c = new Column(h);
			if (datatypes.containsKey(h)) {
				c.setValueType(datatypes.get(h));
			}
			row.addColumn(c);
		}
	}

	@Override
	protected void cleanUp() {
		headers = null;
		data = null;
		datatypes = null;
	}

}
