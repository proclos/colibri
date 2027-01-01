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

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.lang3.math.NumberUtils;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.AreaReference;
import org.apache.poi.ss.util.WorkbookUtil;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.source.processor.IProcessor;

/** Writes rows into a sheet of an Excel workbook: numbers and dates as such, everything else as text. */
public class ExcelWriter {

	/** The text of a java.util.Date, which is English in every locale. */
	private final SimpleDateFormat sdf = new SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH);
	private static final String DATE_FORMAT = "dd.MM.yyyy";
	private static final String DATE_TIME_FORMAT = "dd.MM.yyyy HH:mm";
	/** One style per date format: a workbook holds 64,000 styles (.xls 4,000). */
	private final Map<String, CellStyle> dateStyles = new HashMap<>();
	private Workbook dateStylesWorkbook;

	/** Writes the rows into the sheet, created if missing; into the area ("A1:C10") only, if there is one. */
	public void exportProcessor(Workbook wb, String sheetName, String area, IProcessor processor, boolean clearSheet, boolean autoSizeCells)
			throws ComponentRuntimeException {
		sheetName = WorkbookUtil.createSafeSheetName(sheetName);
		Sheet sheet = wb.getSheet(sheetName);
		if (sheet == null) {
			sheet = wb.createSheet(sheetName);
		}
		if (clearSheet) {
			clearSheet(sheet);
		}
		if (area != null) {
			AreaReference aref = new AreaReference(area, wb.getSpreadsheetVersion());
			clearArea(sheet, aref);
			writeArea(wb, sheet, aref, processor);
		} else {
			com.proclos.etl.core.node.Row row = processor.next();
			int i = 0;
			while (row != null) {
				Row excelRow = sheet.createRow(i++);
				for (int j = 0; j < row.size(); j++) {
					Cell cell = excelRow.createCell(j, CellType.BLANK);
					setCellValue(wb, cell, row.getColumn(j));
				}
				row = processor.next();
			}
		}
		if (autoSizeCells && sheet.getRow(sheet.getFirstRowNum()) != null) { // no rows: nothing to size
			autosize(sheet, sheet.getFirstRowNum(), sheet.getRow(sheet.getFirstRowNum()).getFirstCellNum());
		}
	}

	private void clearArea(Sheet sheet, AreaReference aref) {
		int startCol = aref.getFirstCell().getCol();
		int startRow = aref.getFirstCell().getRow();
		int endCol = aref.getLastCell().getCol();
		int endRow = aref.getLastCell().getRow();
		// create cells if necessary
		for (int y = startRow; y <= endRow; y++) {
			Row row = sheet.getRow(y);
			if (row == null) {
				row = sheet.createRow(y);
			}
			for (int x = startCol; x <= endCol; x++) {
				Cell cell = row.getCell(x);
				if (cell == null) {
					row.createCell(x, CellType.BLANK);
				} else {
					cell.setBlank();
				}
			}
		}
	}

	private void writeArea(Workbook wb, Sheet sheet, AreaReference aref, IProcessor processor) throws ComponentRuntimeException {
		int startCol = aref.getFirstCell().getCol();
		int startRow = aref.getFirstCell().getRow();
		int endCol = aref.getLastCell().getCol();
		int endRow = aref.getLastCell().getRow();
		for (int y = startRow; y <= endRow; y++) {
			com.proclos.etl.core.node.Row row = processor.next();
			if (row != null) {
				for (int x = startCol; x <= endCol; x++) {
					int i = x - startCol;
					if (i < row.size()) {
						setCellValue(wb, sheet.getRow(y).getCell(x), row.getColumn(i));
					} else {
						break;
					}
				}
			} else {
				break;
			}
		}
	}

	private void setCellValue(Workbook wb, Cell cell, IColumn column) {
		Object value = column.getValue();
		LocalDateTime date = dateOf(value);
		if (date != null && date.getYear() >= 1900 && date.getYear() <= 9999) { // Excel has no other years
			setDate(wb, cell, date, value instanceof java.sql.Date || value instanceof LocalDate ? DATE_FORMAT : DATE_TIME_FORMAT);
		} else {
			setText(wb, cell, column.getValueAsString());
		}
	}

	/** The date and time a value stands for, in the server's time zone; null for anything else, also for a time of day. */
	static LocalDateTime dateOf(Object value) {
		return switch (value) {
		case java.sql.Time _ -> null;
		case java.sql.Date d -> d.toLocalDate().atStartOfDay();
		case java.sql.Timestamp t -> t.toLocalDateTime();
		case Date d -> LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
		case LocalDate d -> d.atStartOfDay();
		case LocalDateTime d -> d;
		case Instant i -> LocalDateTime.ofInstant(i, ZoneId.systemDefault());
		case ZonedDateTime d -> LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
		case OffsetDateTime d -> LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
		case null, default -> null;
		};
	}

	private void setDate(Workbook wb, Cell cell, LocalDateTime date, String format) {
		if (dateStylesWorkbook != wb) {
			dateStyles.clear();
			dateStylesWorkbook = wb;
		}
		cell.setCellStyle(dateStyles.computeIfAbsent(format, f -> {
			CellStyle style = wb.createCellStyle();
			style.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat(f));
			return style;
		}));
		cell.setCellValue(date);
	}

	private void setText(Workbook wb, Cell cell, String value) {
		Double number = plainNumber(value);
		if (number != null) {
			cell.setCellValue(number);
			return;
		}
		try {
			setDate(wb, cell, dateOf(sdf.parse(value)), DATE_TIME_FORMAT);
		} catch (Exception e) {
			cell.setCellValue(value);
		}
	}

	/**
	 * The number a text stands for, or null: digits, sign, point and exponent, but not Java's "10d", "0x1F" or "5L". Codes stay text:
	 * leading zeros ("0123"), and whole numbers of more than the 15 digits that Excel keeps.
	 */
	public static Double plainNumber(String value) {
		if (!NumberUtils.isCreatable(value) || !value.matches("[-+0-9.eE]+") || value.matches("[-+]?(0[0-9].*|[0-9]{16,})")) {
			return null;
		}
		return Double.valueOf(value);
	}

	/** Removes all rows of the sheet. */
	public static void clearSheet(Sheet sheet) {
		for (int i = sheet.getLastRowNum(); i >= 0; i--) { // -1 without rows, 0 with one
			Row row = sheet.getRow(i);
			if (row != null) {
				sheet.removeRow(row);
			}
		}
	}

	public static void autosize(Sheet sheet, int startRow, int startCol) {
		if (sheet.getLastRowNum() > 0) {
			for (int i = startCol; i < sheet.getRow(startRow).getLastCellNum(); i++) {
				sheet.autoSizeColumn(i);
			}
		}
	}
}
