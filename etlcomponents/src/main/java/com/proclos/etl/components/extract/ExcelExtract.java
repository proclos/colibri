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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellReference;

import org.apache.poi.ss.usermodel.Date1904Support;

import com.proclos.etl.components.connection.ExcelConnection;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.ExcelUtil;

public class ExcelExtract extends TableSource implements IExtract {

	public class Range {

		private String sheetName = null;
		private int minColumn = 1;
		private int maxColumn = Integer.MAX_VALUE;
		private int minRow = 1;
		private int maxRow = Integer.MAX_VALUE;
		private String startCell;
		private String endCell;
		private boolean isDefault = true;
		private ArrayList<Integer> inclusionSet;

		public String getSheetName() {
			return sheetName;
		}

		public int getMinRow() {
			return minRow;
		}

		public int getMaxRow() {
			return maxRow;
		}

		public boolean isDefault() {
			return isDefault;
		}

		public String getStartCell() {
			return startCell;
		}

		public String getEndCell() {
			return endCell;
		}

		public void setSheetName(String sheetName) {
			this.sheetName = sheetName;
		}

		public void setInclusionSet(ArrayList<Integer> inclusionSet) {
			this.inclusionSet = inclusionSet;
		}

		public ArrayList<Integer> getInclusionSet() {
			return inclusionSet;
		}

		public boolean isIncludedColumn(int index) {
			if (index < minColumn || index > maxColumn)
				return false;
			return (inclusionSet == null) || (inclusionSet.isEmpty()) || (inclusionSet.contains(index - minColumn + 1));
		}

		private void checkCell(String cell, String type) throws ComponentRuntimeException {
			if (!cell.matches("\\$?[a-zA-Z]{1,}\\$?[0-9]{1,}") && !cell.matches("\\$?[a-zA-Z]{1,}"))
				throw new ComponentRuntimeException(type + " cell needs to be in a form like $B$3 or $B");
		}

		private int getFirstDigit(String name) {
			for (int c = 0; c < name.length(); c++) {
				if (Character.isDigit(name.charAt(c))) {
					return c;
				}
			}
			return -1;
		}

		public int getColumnIndex(String cell) {
			// support cells in form $AC$12 and AC12
			String name = cell.replaceAll("\\$", "");
			int firstDigit = getFirstDigit(name);
			if (firstDigit != -1) {
				name = name.substring(0, firstDigit);
			}
			int column = 0;
			for (int i = 0; i < name.length(); i++) {
				int c = Character.toUpperCase(name.charAt(i));
				column = column * 26 + c - 'A' + 1;
			}
			return column;
		}

		public int getRowIndex(String cell, int defaultValue) {
			// Cell in form $AC$12 -> Column 28
			// Cell in form $AC -> defaultValue
			int firstDigit = getFirstDigit(cell);
			if (firstDigit == -1)
				return defaultValue;
			else
				return Integer.parseInt(cell.substring(firstDigit));
		}

		private void check() throws ComponentRuntimeException {
			if (!(minRow <= maxRow && minColumn <= maxColumn)) {
				throw new ComponentRuntimeException("End cell can not exist in the upper-left side of the start cell.");
			}
		}

		public void setRowSize(int size) {
			maxRow = Math.min(maxRow, size + minRow - 1);
		}

		public int getColumnsCount() {
			if (maxColumn == Integer.MAX_VALUE)
				return 0;
			else
				return maxColumn - minColumn + 1;
		}

		public Range(String query) throws ComponentRuntimeException {
			if (query != null && !query.trim().isEmpty()) {

				int index = query.indexOf('!');
				if (index == -1) {
					if (query.indexOf(':') == -1) {
						log.debug("No '!' was found and no ':', so the query is only the sheet name.");
						sheetName = query;
						return;
					}
				}
				if (index == 0) {
					throw new ComponentRuntimeException("No sheet is given.");
				}
				if (index == query.length() - 1) {
					throw new ComponentRuntimeException("No cells are given.");
				}

				if (index != -1)
					sheetName = query.substring(0, index);

				String[] cells = query.substring(index + 1).split(":");
				if (cells.length != 2) {
					throw new ComponentRuntimeException("Start and end cells must be defined");
				}
				startCell = cells[0];
				checkCell(startCell, "Start");
				minRow = getRowIndex(startCell, 1);
				minColumn = getColumnIndex(startCell);

				endCell = cells[1];
				checkCell(endCell, "End");
				maxRow = getRowIndex(endCell, Integer.MAX_VALUE);
				maxColumn = getColumnIndex(endCell);
				check();
				isDefault = false;
			}
		}
	}

	private class ExcelProcessor extends Processor {

		private Sheet sheet;
		private CellReference start;
		private CellReference end;
		private FormulaEvaluator evaluator;
		private com.proclos.etl.core.node.Row processorRow = new com.proclos.etl.core.node.Row();
		private int currentRow;
		private Workbook workbook;
		private Range range;

		public ExcelProcessor(Workbook workbook, Range range) {
			this.workbook = workbook;
			this.range = range;
		}

		private boolean isDate1904() {
			return workbook instanceof Date1904Support && ((Date1904Support) workbook).isDate1904();
		}

		protected Object getCellValue(Cell cell) {
			if (cell == null)
				return null;
			switch (cell.getCellType()) {
			case STRING:
				return cell.getRichStringCellValue().getString();
			case NUMERIC:
				if (DateUtil.isCellDateFormatted(cell)) {
					Date date = cell.getDateCellValue();
					if (sdf != null)
						return sdf.format(date);
					else
						return date;
				} else {
					return cell.getNumericCellValue();
				}
			case BOOLEAN:
				return String.valueOf(cell.getBooleanCellValue());
			case FORMULA: {
				CellValue cellValue = evaluator.evaluate(cell);
				switch (cellValue.getCellType()) {
				case STRING:
					return cellValue.getStringValue();
				case NUMERIC: {
					// the calculated value, not the one saved in the cell: a file written by a program may have none
					if (DateUtil.isCellDateFormatted(cell)) {
						Date date = DateUtil.getJavaDate(cellValue.getNumberValue(), isDate1904());
						return sdf != null ? sdf.format(date) : date;
					} else {
						return cellValue.getNumberValue();
					}
				}
				case BOOLEAN:
					return String.valueOf(cellValue.getBooleanValue());
				default:
					return null;
				}
			}
			default:
				return null;
			}
		}

		protected Class<?> getValueType(Cell cell) {
			if (cell == null)
				return String.class;
			switch (cell.getCellType()) {
			case STRING:
				return String.class;
			case NUMERIC:
				if (DateUtil.isCellDateFormatted(cell)) {
					return (sdf == null ? Date.class : String.class);
				} else {
					return Double.class;
				}
			case BOOLEAN:
				return String.class;
			case FORMULA: {
				CellValue cellValue = evaluator.evaluate(cell);
				switch (cellValue.getCellType()) {
				case STRING:
					return String.class;
				case NUMERIC:
					return !DateUtil.isCellDateFormatted(cell) ? Double.class : sdf == null ? Date.class : String.class;
				default:
					return String.class;
				}
			}
			default:
				return String.class;
			}
		}

		private boolean checkIfWholeRowIsEmpty(Row sheetRow) {
			for (int j = start.getCol(); j <= end.getCol(); j++) {
				Cell cell = sheetRow.getCell(j);
				if (cell != null) {
					return false;
				}
			}

			return true;
		}

		@Override
		protected boolean fillRow(com.proclos.etl.core.node.Row row) throws Exception {
			if (currentRow > sheet.getLastRowNum() || currentRow > end.getRow())
				return false;
			Row sheetRow = sheet.getRow(currentRow);
			if (sheetRow != null) {
				boolean emptyRow = true;
				if (range.getInclusionSet().size() == 0) {
					for (int j = start.getCol(); j <= end.getCol(); j++) {
						IColumn column = row.getColumn(j - start.getCol());
						Cell cell = sheetRow.getCell(j);
						if (emptyRow && cell != null) {
							emptyRow = false;
						}
						column.setValue(ExcelUtil.ConvertToColumnType(getCellValue(cell), column));
					}
				} else {
					Iterator<Integer> iter = range.getInclusionSet().iterator();
					int i = 0;
					while (iter.hasNext()) {
						int index = iter.next() - 1;
						IColumn column = row.getColumn(i);
						Cell cell = sheetRow.getCell(index + start.getCol());
						if (emptyRow && cell != null) {
							emptyRow = false;
						}
						column.setValue(ExcelUtil.ConvertToColumnType(getCellValue(cell), column));
						i++;
					}
					if (end.getRow() == Integer.MAX_VALUE && emptyRow)
						emptyRow = checkIfWholeRowIsEmpty(sheetRow);

				}
				if (end.getRow() == Integer.MAX_VALUE && emptyRow) {
					return false;
				}
			} else {
				if (end.getRow() == Integer.MAX_VALUE) {
					return false;
				}
				// set all columns to null if sheetRow is null
				for (IColumn c : row.getColumns()) {
					c.setValue(null);
				}
			}
			currentRow++;
			return true;
		}

		@Override
		protected com.proclos.etl.core.node.Row getRow() {
			return processorRow;
		}

		private CellReference getCellReference(String cell, int defaultRows, String type) throws ComponentRuntimeException {
			try {
				if (cell.matches("\\$?[a-zA-Z]{1,}\\$?[0-9]{1,}"))
					return new CellReference(cell);
				else if (cell.matches("\\$?[a-zA-Z]{1,}"))
					return new CellReference(cell + "$" + defaultRows);
				else
					throw new ComponentRuntimeException(type + " cell needs to be in a form like $B$3 or $B");
			} catch (Exception e) {
				throw new ComponentRuntimeException(type + " cell can not be definded, maybe the cell index is too big for this excel version.", e);
			}

		}

		@Override
		protected void init() throws ComponentRuntimeException {
			evaluator = workbook.getCreationHelper().createFormulaEvaluator(); // first: a header may be a formula
			if (!range.isDefault) {
				if (range.getSheetName() != null)
					sheet = workbook.getSheet(range.getSheetName());
				else
					sheet = workbook.getSheetAt(0);
				if (sheet == null) {
					throw new ComponentRuntimeException("Excel workbook does not contain a sheet named " + range.getSheetName() + ".");
				}
				start = getCellReference(range.getStartCell(), sheet.getFirstRowNum() + 1, "Start");
				end = getCellReference(range.getEndCell(), sheet.getLastRowNum() + 1, "End");

				if (!(start.getRow() <= end.getRow() && start.getCol() <= end.getCol())) {
					throw new ComponentRuntimeException("End cell can not exist in the upper-left side of the start cell.");
				}
				if (sheet.getLastRowNum() < start.getRow()) {
					throw new ComponentRuntimeException("Starting row " + (start.getRow() + 1) + " exeeds available rows: " + (sheet.getLastRowNum() + 1));
				}
			} else {
				// get the default area
				if (range.getSheetName() != null) {
					sheet = workbook.getSheet(range.getSheetName());
					if (sheet == null)
						throw new ComponentRuntimeException("Excel workbook does not contain a sheet " + range.getSheetName());
				} else {
					sheet = workbook.getSheetAt(0);
					if (sheet == null)
						throw new ComponentRuntimeException("Excel workbook does not contain any sheet.");
				}
				log.debug("Using \"" + sheet.getSheetName() + "\" sheet.");
				int firstRowNum = sheet.getFirstRowNum();
				if (sheet.getRow(firstRowNum) == null) {
					throw new ComponentRuntimeException("Sheet named " + sheet.getSheetName() + " is empty.");
				}
				int firstColIndex = -1;
				int lastColIndex = -1;
				int maxLastColIndex = 1000;
				int count = 0;
				while (count < maxLastColIndex) {
					Cell cell = sheet.getRow(firstRowNum).getCell(count);
					if (cell == null) {
						if (firstColIndex != -1) {
							lastColIndex = count - 1;
							break;
						}
					}
					Object cellValue = getCellValue(cell);
					if (cellValue != null && firstColIndex == -1) {
						firstColIndex = count;
					} else if (cellValue == null && firstColIndex != -1) {
						lastColIndex = count - 1;
						break;
					}
					count++;
				}
				if (lastColIndex == -1 && firstColIndex != -1) {
					lastColIndex = maxLastColIndex - 1;
				}

				if (lastColIndex == -1 || firstColIndex == -1) {
					throw new ComponentRuntimeException("The columns first and last index could not be detected.");
				}

				start = new CellReference(firstRowNum, firstColIndex);
				end = new CellReference(Integer.MAX_VALUE, lastColIndex);
				log.info("Excel cell range starting at " + sheet.getSheetName() + "!" + "$" + CellReference.convertNumToColString(firstColIndex) + "$"
						+ (firstRowNum + 1));
			}

			currentRow = start.getRow();

			Row startRow = sheet.getRow(start.getRow());
			if (startRow == null && header) {
				throw new ComponentRuntimeException("The header row is empty.");
			}

			Row typeRowObj = null;
			int typeRowIndex = 0;
			if (typeRow > 0) {
				typeRowIndex = start.getRow() + typeRow;
				if (!header) {
					typeRowIndex--;
				}

				typeRowObj = sheet.getRow(typeRowIndex);
			}

			for (int i = start.getCol(); i <= end.getCol(); i++) {
				if (range.getInclusionSet().size() == 0 || range.getInclusionSet().contains(i - start.getCol() + 1)) {
					CellReference r = new CellReference(start.getRow(), i);

					Cell cell = null;
					if (startRow != null)
						cell = startRow.getCell(i);

					if (cell == null && header) {
						throw new ComponentRuntimeException("Cells in the header must not be empty.");
					}
					Object cellValue = getCellValue(cell);
					Class<?> valueType = String.class;

					if (typeRowObj == null || typeRowObj.getCell(i) == null) {
						log.debug("Type row at position " + r.getCellRefParts()[2] + "$" + (typeRowIndex + 1)
								+ " is empty and therefor can not be used as a type cell, String is used instead.");
					}

					if (typeRowObj != null && typeRowObj.getCell(i) != null) {
						valueType = getValueType(typeRowObj.getCell(i));
					}
					String name = (header && cellValue != null) ? cellValue.toString() : r.getCellRefParts()[2];
					if (header) {
						if (processorRow.getColumn(name) != null) {
							processorRow.getColumn(name).setName("column" + i);
						}
						if (name.trim().isEmpty()) {
							throw new ComponentRuntimeException("A cell value in the header is empty.");
						}
					}
					Column c = new Column(name);
					c.setValueType(valueType);
					processorRow.addColumn(c);
				}
			}
			if (typeRow > 0)
				ExcelUtil.logRowTypes(processorRow);
			if (header)
				currentRow++;
		}

		@Override
		protected void cleanUp() {
			try {
				// Huge memory consumption if Excel Workbook data is reused
				getConnection().close();
				sheet = null;
				start = null;
				end = null;
				evaluator = null;
				processorRow = null;
				workbook = null;
				range = null;
			} catch (ComponentRuntimeException e) {
				log.error("Error in closing connection for " + getName() + ": " + Errors.describe(e));
			}
		}

	}

	private static final Logger log = LogManager.getLogger(ExcelExtract.class);

	protected boolean header;
	protected int typeRow;
	protected SimpleDateFormat sdf = null;
	protected Range range;

	public ExcelExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	public TableSourceConfigurator getConfigurator() {
		return (TableSourceConfigurator) super.getConfigurator();
	}

	public ExcelConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof ExcelConnection))
			return (ExcelConnection) connection;
		throw new ComponentRuntimeException("Excel connection is needed for extract " + getName() + ".");
	}

	@Override
	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new ExcelProcessor((Workbook) getConnection().open(), range), Facets.OUTPUT);
		processor.current().setAliases(getAliasMap());
		processor.setLastRow(size);
		return processor;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			header = getParameter("header", "false").equalsIgnoreCase("true");

			if (Boolean.parseBoolean(getParameter("firstRowType", "false")))
				typeRow = 1;
			else
				typeRow = -1;
			String format = getParameter("dateTargetFormat", "");
			if (!format.isEmpty()) {
				try {
					sdf = new SimpleDateFormat(format);
				} catch (IllegalArgumentException ie) {
					throw new InitializationException("Invalid date format " + format, ie);
				}
			}

			String set = getParameter("rangeColumnSubset", "");
			ArrayList<Integer> inclusionSet = new ArrayList<Integer>();
			if (!set.isEmpty()) {
				String[] ss = set.split(",");
				for (String s : ss) {
					try {
						inclusionSet.add(Integer.parseInt(s));
					} catch (java.lang.NumberFormatException nfe) {
						throw new InitializationException("Column index has to be numeric: " + set, nfe);
					}
				}
				Collections.sort(inclusionSet);
			}
			range = new Range(getQuerySource());
			range.setInclusionSet(inclusionSet);

		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
