/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.openxml4j.opc.OPCPackage;

import com.proclos.etl.components.connection.ExcelSAXConnection;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.ExcelUtil;
import com.proclos.etl.core.util.PersistenceUtil;

public class ExcelSAXExtract extends ExcelExtract implements IExtract {

	private class ExcelProcessor extends Processor {

		private Row row;
		private Iterator<ArrayList<Object>> dataIterator;
		private ArrayList<Object> headerRow;
		private OPCPackage pkg;
		private ExcelSheetParser parser;

		public ExcelProcessor(OPCPackage pkg) {
			this.pkg = pkg;
		}

		protected boolean fillRow(Row row) throws Exception {
			if (dataIterator != null && dataIterator.hasNext()) {
				ArrayList<Object> dataRow = (ArrayList<Object>) dataIterator.next();
				try {
					for (int j = 0; j < dataRow.size() && j < headerRow.size(); j++) {
						row.getColumn(j).setValue(ExcelUtil.ConvertToColumnType(dataRow.get(j), row.getColumn(j)));
					}
					for (int j = dataRow.size(); j < headerRow.size(); j++) {
						row.getColumn(j).setValue(null);
					}
				} catch (Exception e) {
					throw new ComponentRuntimeException("Error in filling row of Excel extract " + Errors.describe(e), e);
				}
				return true;
			}
			return false;
		}

		protected Row getRow() {
			return row;
		}

		/**
		 * KNOWN LIMITATION (stop/interrupt contract): {@code parser.process()} runs a single blocking SAX parse of
		 * the entire sheet with no {@code isExecutable()} check in between, so a stop/forceStop request against the
		 * owning execution has no effect until it returns. Bounded by file size rather than genuinely unbounded,
		 * but a large sheet can still make a stop request take a while to take effect.
		 */
		@Override
		protected void init() throws ComponentRuntimeException {
			if (parser == null) {
				parser = new ExcelSheetParser(pkg, range, sdf);
				parser.process();
			}
			dataIterator = parser.getData().iterator();
			// set header row
			if (parser.getData().size() == 0)
				throw new ComponentRuntimeException("Excel file is empty");
			headerRow = new ArrayList<Object>();
			if (header) {
				headerRow = dataIterator.next();
				HashSet<Object> map = new HashSet<Object>();
				for (int i = 0; i < headerRow.size(); i++) {
					Object column = headerRow.get(i);
					if (column == null || column.toString().trim().isEmpty())
						throw new ComponentRuntimeException("Header contains empty value at position " + (i + 1) + ".");
					String columnName = column.toString();
					if (map.contains(columnName)) {
						columnName = "column" + i;
						headerRow.set(i, columnName);
					}
					map.add(columnName);
				}
			} else {
				// If no header is set and an Cell Range has been specified use all columns of Range, otherwise only the filled cells
				int columnCount = (range.getColumnsCount() > 0) ? range.getColumnsCount() : parser.getData().get(0).size();
				for (int i = 0; i < columnCount; i++)
					headerRow.add("column" + (i + 1));
			}

			row = PersistenceUtil.getColumnDefinition(getAliasMap(), getColumns(headerRow));
			if (typeRow > 0 && dataIterator.hasNext()) {
				ArrayList<Object> firstRow = dataIterator.next();
				for (int i = 0; i < firstRow.size() && i < headerRow.size(); i++) {
					if (firstRow.get(i) instanceof Integer || firstRow.get(i) instanceof ExcelSheetParser.NumberText)
						row.getColumn(i).setValueType(Double.class);
					else if (firstRow.get(i) instanceof Date)
						row.getColumn(i).setValueType(Date.class);
					else
						row.getColumn(i).setValueType(String.class);
				}

				// reset the iterator
				dataIterator = parser.getData().iterator();
				if (header) {
					dataIterator.next();
				}
				ExcelUtil.logRowTypes(row);
			}
			row.setAliases(getAliasMap());
		}

		private String[] getColumns(ArrayList<Object> header) {
			String[] names = new String[header.size()];
			for (int i = 0; i < names.length; i++) {
				names[i] = header.get(i).toString();
			}
			return names;
		}

		@Override
		protected void cleanUp() {
			dataIterator = null;
			parser = null;
			row = null;
		}

	}

	@SuppressWarnings("unused")
	private static final Logger log = LogManager.getLogger(ExcelSAXExtract.class);

	public ExcelSAXExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	public ExcelSAXConnection getConnection() throws ComponentRuntimeException {
		return (ExcelSAXConnection) super.getConnection();
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		// you have to try to open it before asking for isMemoryOptimised(), since this value may change
		Object connObj = getConnection().open();
		if (!getConnection().isMemoryOptimised()) {
			return super.getSourceProcessor(size);
		}
		if (size > 0)
			range.setRowSize(size + (header ? 1 : 0)); // read one additional row if first data row is header
		IProcessor processor = initProcessor(new ExcelProcessor((OPCPackage) connObj), Facets.OUTPUT);
		processor.current().setAliases(getAliasMap());
		processor.setLastRow(size);
		return processor;
	}

}
