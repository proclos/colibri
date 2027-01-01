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

package com.proclos.etl.core.source.processor;

import com.proclos.etl.core.util.Errors;

import java.util.Iterator;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.PersistenceUtil;

public class ConstantTableProcessor extends Processor {

	private Element data;
	private Row row;
	private Iterator<Element> iterator = null;
	private int count = 0;
	private int numberOfColumns = 0;
	private String[] columnsNames = null;

	public ConstantTableProcessor(Element data, int size) throws ComponentRuntimeException {
		this.setLastRow(size);
		this.data = data;
	}

	protected void init() throws ComponentRuntimeException {
		if (data == null)
			throw new ComponentRuntimeException("No data found");
		// Set Column Headers
		Element header = data.getChild("header");
		if (header == null)
			throw new ComponentRuntimeException("No header found");
		List<Element> columnValues = header.getChildren("value");
		numberOfColumns = columnValues.size();
		columnsNames = new String[numberOfColumns];
		for (int i = 0; i < numberOfColumns; i++) {
			columnsNames[i] = columnValues.get(i).getTextTrim();
		}
		row = PersistenceUtil.getColumnDefinition(columnsNames);
		// Initialize Rows Iterator
		iterator = data.getChildren("row").iterator();
	}

	protected boolean fillRow(Row row) throws Exception {
		if (iterator.hasNext()) {
			count++;
			Element dataRow = iterator.next();
			if (dataRow != null) {
				try {
					List<Element> columnValues = dataRow.getChildren("value");
					for (int i = 0; i < numberOfColumns; i++) {
						if (i < columnValues.size())
							row.getColumn(i).setValue(columnValues.get(i).getTextTrim());
						else
							row.getColumn(i).setValue("");
					}
				} catch (Exception e) {
					throw new ComponentRuntimeException("Error in reading row: " + count + " " + Errors.describe(e), e);
				}
			}
			return true;
		} else { // finished ... do some cleanup
			iterator = null;
			count = 0;
			return false;
		}
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void cleanUp() {

	}

}
