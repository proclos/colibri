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

package com.proclos.colibriweb.editors;

import com.proclos.etl.core.util.Errors;

import java.awt.Color;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFDataFormat;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.extensions.XSSFCellBorder.BorderSide;

import com.proclos.colibriweb.entity.olap.Layout;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.olap.CellContent;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.etl.components.load.ExcelWriter;

public class ExcelHelper {

	private static final Logger log = LogManager.getLogger(ExcelHelper.class);

	protected XSSFWorkbook wb;

	protected static final String dimHeaderCellStyle = "dimHeaderCellStyle";
	protected static final String consolidatedCellStyle = "consolidatedCellStyle";
	protected static final String leafCellStyle = "leafCellStyle";
	protected static final String sumCellStyle = "sumCellStyle";
	protected static final String dataSumCellStyle = "dataSumCellStyle";
	protected static final String dataUnevenCellStyle = "dataUnevenCellStyle";
	protected static final String dataEvenCellStyle = "dataEvenCellStyle";
	protected static final String coordinateInfoCellStyle = "coordinateInfoCellStyle";
	protected static final String previewDataNumericCellStyle = "previewDataNumericCellStyle";
	protected static final String defaultSheetStyle = "defaultSheetStyle";

	protected static final String sheetHeaderStyle = "sheetHeaderStyle";
	protected static final String sheetLabelStyle = "sheetLabelStyle";
	protected static final String sheetDescriptionStyle = "sheetDescriptionStyle";
	protected static final String tableHeaderStyle = "tableHeaderStyle";
	protected static final String noResultsStyle = "neResultsStyle";
	protected static final String dataUnevenLeft = "dataUnevenLeftStyle";
	protected static final String dataUnevenCenter = "dataUnevenCenterStyle";
	protected static final String dataUnevenRight = "dataUnevenRightStyle";
	protected static final String dataEvenLeft = "dataEvenLeftStyle";
	protected static final String dataEvenCenter = "dataEvenCenterStyle";
	protected static final String dataEvenRight = "dataEvenRightStyle";
	protected static final String placeholderStyle = "sheetHeaderStyle";

	protected static final String tableHeaderLeft = "tableHeaderLeft";
	protected static final String tableHeaderCenter = "tableHeaderCenter";
	protected static final String tableHeaderRight = "tableHeaderRight";

	protected String language;
	protected String country = LocaleUtil.getDefaultCountry();

	protected String pattern;
	protected NumberFormat numberformat;
	protected Map<String, CellStyle> numericStyles = new HashMap<>();
	protected String sheetName = "olap";

	public ExcelHelper() {
	}

	public ExcelHelper(XSSFWorkbook wb) {
		this.wb = wb;
	}

	public ExcelHelper(XSSFWorkbook wb, String sheetName) {
		this.wb = wb;
		this.sheetName = sheetName;

	}

	protected Map<String, XSSFCellStyle> getStyleMap() {

		XSSFDataFormat format = wb.createDataFormat();
		short decimalFormat = format.getFormat("#" + getGroupingSeperator() + "##0" + getDecimalSperator() + "00");
		Map<String, XSSFCellStyle> result = new HashMap<>();
		XSSFCellStyle dimHeader = wb.createCellStyle();
		dimHeader.setFillForegroundColor(new XSSFColor(new Color(144, 238, 144), null));
		dimHeader.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(dimHeaderCellStyle, dimHeader);

		XSSFCellStyle consolidated = wb.createCellStyle();
		consolidated.setFillForegroundColor(new XSSFColor(new Color(173, 216, 230), null));
		consolidated.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		XSSFFont boldFont = wb.createFont();
		boldFont.setFontName("Arial");
		boldFont.setFontHeightInPoints((short) 10);
		boldFont.setBold(true);
		consolidated.setFont(boldFont);
		consolidated.setAlignment(HorizontalAlignment.LEFT);
		result.put(consolidatedCellStyle, consolidated);

		XSSFCellStyle leaf = wb.createCellStyle();
		leaf.setFillForegroundColor(new XSSFColor(new Color(242, 249, 247), null));
		leaf.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(leafCellStyle, leaf);
		XSSFCellStyle sum = wb.createCellStyle();
		sum.setFillForegroundColor(new XSSFColor(new Color(255, 245, 204), null));
		sum.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		sum.setFont(boldFont);
		result.put(sumCellStyle, sum);
		XSSFCellStyle dataSum = wb.createCellStyle();
		dataSum.setFillForegroundColor(new XSSFColor(new Color(255, 245, 204), null));
		dataSum.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		dataSum.setFont(boldFont);
		dataSum.setAlignment(HorizontalAlignment.RIGHT);
		dataSum.setDataFormat(decimalFormat);
		result.put(dataSumCellStyle, dataSum);

		XSSFCellStyle dataUneven = wb.createCellStyle();
		dataUneven.setFillForegroundColor(new XSSFColor(new Color(247, 247, 247), null));
		dataUneven.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		dataUneven.setAlignment(HorizontalAlignment.RIGHT);
		dataUneven.setDataFormat(decimalFormat);
		result.put(dataUnevenCellStyle, dataUneven);

		XSSFCellStyle dataEven = wb.createCellStyle();
		dataEven.setFillForegroundColor(new XSSFColor(new Color(255, 255, 255), null));
		dataEven.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		dataEven.setAlignment(HorizontalAlignment.RIGHT);
		dataEven.setDataFormat(decimalFormat);
		result.put(dataEvenCellStyle, dataEven);

		XSSFCellStyle coordinateInfo = wb.createCellStyle();
		coordinateInfo.setFillForegroundColor(new XSSFColor(new Color(242, 249, 247), null));
		coordinateInfo.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		XSSFFont grayedFont = wb.createFont();
		grayedFont.setColor(new XSSFColor(new Color(221, 221, 221), null));
		grayedFont.setFontName("Arial");
		grayedFont.setFontHeightInPoints((short) 10);
		coordinateInfo.setFont(grayedFont);
		result.put(coordinateInfoCellStyle, coordinateInfo);

		XSSFCellStyle previewDataNumeric = wb.createCellStyle();
		previewDataNumeric.setAlignment(HorizontalAlignment.RIGHT);
		result.put(previewDataNumericCellStyle, previewDataNumeric);

		XSSFCellStyle style;
		XSSFFont font;

		XSSFCellStyle defaultBackground = wb.createCellStyle();
		defaultBackground.setFillForegroundColor(IndexedColors.WHITE.getIndex());
		defaultBackground.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		defaultBackground.setFont(font);
		result.put(defaultSheetStyle, defaultBackground);

		style = wb.createCellStyle();
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setIndention((short) 0);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 15);
		style.setFont(font);
		style.setFillForegroundColor(new XSSFColor(new Color(255, 255, 255), null));
		style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(sheetHeaderStyle, style);

		style = wb.createCellStyle();
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setIndention((short) 0);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setFillForegroundColor(new XSSFColor(new Color(255, 255, 255), null));
		style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(sheetLabelStyle, style);

		style = wb.createCellStyle();
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setIndention((short) 0);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setFillForegroundColor(new XSSFColor(new Color(255, 255, 255), null));
		style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(sheetDescriptionStyle, style);

		style = wb.createCellStyle();
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setVerticalAlignment(VerticalAlignment.CENTER);
		style.setIndention((short) 0);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setFillForegroundColor(new XSSFColor(new Color(220, 220, 220), null));
		style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

		BorderStyle bs;
		XSSFColor borderColor;
		bs = BorderStyle.HAIR;
		borderColor = new XSSFColor(new Color(220, 220, 220), null);
		style.setBorderColor(BorderSide.TOP, borderColor);
		style.setBorderColor(BorderSide.RIGHT, borderColor);
		style.setBorderColor(BorderSide.BOTTOM, borderColor);
		style.setBorderColor(BorderSide.LEFT, borderColor);
		style.setBorderTop(bs);
		style.setBorderRight(bs);
		style.setBorderBottom(bs);
		style.setBorderLeft(bs);
		result.put(tableHeaderStyle, style);

		style = wb.createCellStyle();
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setIndention((short) 0);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(80, 80, 80), null));
		font.setFontName("Arial");
		font.setItalic(true);
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setFillForegroundColor(new XSSFColor(new Color(200, 200, 200), null));
		style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		result.put(noResultsStyle, style);

		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataUnevenCellStyle));
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setVerticalAlignment(VerticalAlignment.CENTER);
		bs = BorderStyle.HAIR;
		borderColor = new XSSFColor(new Color(220, 220, 220), null);
		style.setBorderColor(BorderSide.TOP, borderColor);
		style.setBorderColor(BorderSide.RIGHT, borderColor);
		style.setBorderColor(BorderSide.BOTTOM, borderColor);
		style.setBorderColor(BorderSide.LEFT, borderColor);
		style.setBorderTop(BorderStyle.NONE);
		style.setBorderRight(bs);
		style.setBorderBottom(BorderStyle.NONE);
		style.setBorderLeft(bs);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		result.put(dataUnevenLeft, style);
		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataUnevenCellStyle));
		style.setAlignment(HorizontalAlignment.CENTER);
		result.put(dataUnevenCenter, style);
		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataUnevenLeft));
		style.setAlignment(HorizontalAlignment.RIGHT);
		style.setVerticalAlignment(VerticalAlignment.CENTER);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		result.put(dataUnevenRight, style);

		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataEvenCellStyle));
		style.setAlignment(HorizontalAlignment.LEFT);
		style.setVerticalAlignment(VerticalAlignment.CENTER);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setBorderColor(BorderSide.TOP, borderColor);
		style.setBorderColor(BorderSide.RIGHT, borderColor);
		style.setBorderColor(BorderSide.BOTTOM, borderColor);
		style.setBorderColor(BorderSide.LEFT, borderColor);
		style.setBorderTop(BorderStyle.NONE);
		style.setBorderRight(bs);
		style.setBorderBottom(BorderStyle.NONE);
		style.setBorderLeft(bs);
		result.put(dataEvenLeft, style);
		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataEvenCellStyle));
		style.setAlignment(HorizontalAlignment.CENTER);
		result.put(dataEvenCenter, style);
		// -------------------------------------------------------------
		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(dataEvenLeft));
		style.setAlignment(HorizontalAlignment.RIGHT);
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		result.put(dataEvenRight, style);
		// -------------------------------------------------------------

		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(tableHeaderStyle));
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setAlignment(HorizontalAlignment.LEFT);
		result.put(tableHeaderLeft, style);

		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(tableHeaderStyle));
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setAlignment(HorizontalAlignment.CENTER);
		result.put(tableHeaderCenter, style);

		style = wb.createCellStyle();
		style.cloneStyleFrom(result.get(tableHeaderStyle));
		font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		style.setFont(font);
		style.setAlignment(HorizontalAlignment.RIGHT);
		result.put(tableHeaderRight, style);

		return result;
	}

	/** A number of the preview: read with the pattern, if there is one; a text that is no number stays text. */
	private void setNumberOrText(Cell cell, String value, CellStyle style) {
		Double number;
		try {
			number = getPattern() != null ? Double.valueOf(parseWhole(getNumberFormat(), value).doubleValue()) : ExcelWriter.plainNumber(value);
		} catch (Exception e) {
			number = null;
		}
		if (number != null) {
			cell.setCellValue(number);
			cell.setCellStyle(style);
		} else {
			cell.setCellValue(value);
		}
	}

	/** The number the whole text stands for: NumberFormat itself takes "12 Monkeys" for 12. */
	static Number parseWhole(NumberFormat format, String value) throws ParseException {
		ParsePosition position = new ParsePosition(0);
		String text = value.trim();
		Number number = format.parse(text, position);
		if (number == null || position.getIndex() < text.length()) {
			throw new ParseException("Not a number: " + value, position.getIndex());
		}
		return number;
	}

	private void setNumericCellValue(Workbook wb, Cell cell, Double value, CellStyle style, DecimalFormat format) {
		if (value != null && Double.isFinite(value)) { // else the cell stays empty: Excel has no such number
			cell.setCellValue(new BigDecimal(value).setScale(10, RoundingMode.HALF_UP).doubleValue());
		}
		if (style != null && format != null) {
			String key = format.toPattern() + style.toString();
			CellStyle numericStyle = numericStyles.get(key);
			if (numericStyle == null) {
				numericStyle = wb.createCellStyle();
				numericStyle.cloneStyleFrom(style);
				DataFormat f = wb.createDataFormat();
				short decimalFormat = f.getFormat(LocaleUtil.getInstance().checkPattern(format, getLocale()));
				numericStyle.setDataFormat(decimalFormat);
				numericStyles.put(key, numericStyle);
			}
			cell.setCellStyle(numericStyle);
		}
	}

	protected void writeOlapCell(OlapDataRow row, XSSFCell cell, String value, int x, int y, Map<String, XSSFCellStyle> styleMap) {
		CellContent t = row.getCellContent(x - row.getRawDataOffset());
		if (row.isData(x) && t != null) {
			CellStyle style = null;
			if (row.isSum()) {
				style = styleMap.get(dataSumCellStyle);
			} else if (y % 2 == 1) {
				style = styleMap.get(dataUnevenCellStyle);
			} else {
				style = styleMap.get(dataEvenCellStyle);
			}
			setNumericCellValue(wb, cell, t.getValue(), style, t.getFormat());
		} else {
			if (row.isSum()) {
				cell.setCellStyle(styleMap.get(sumCellStyle));
			} else if (row.isPlaceholder(x)) {
				cell.setCellStyle(styleMap.get(coordinateInfoCellStyle));
			} else if (row.isAction(x)) {
				cell.setCellStyle(styleMap.get(consolidatedCellStyle));
			} else {
				cell.setCellStyle(styleMap.get(leafCellStyle));
			}
			cell.setCellValue(value);
		}
	}

	public void exportOlapData(List<OlapDataRow> data) {
		XSSFSheet sheet = wb.getSheet(getSheetName());
		if (sheet == null) {
			sheet = wb.createSheet(getSheetName());
		} else {
			ExcelWriter.clearSheet(sheet);
		}
		setDefaultStyle(wb, sheet);
		exportOlapData(sheet, data, 0, 0);
	}

	public void exportOlapData(XSSFSheet sheet, List<OlapDataRow> data, int startRow, int startCol) {
		Map<String, XSSFCellStyle> styleMap = getStyleMap();
		for (int y = 0; y < data.size(); y++) {
			OlapDataRow row = data.get(y);
			row.initFromInfo();
			XSSFRow excelRow = sheet.createRow(y + startRow);
			int attributeOffset = 0;
			for (int x = 0; x < row.getHeader().size(); x++) {
				XSSFCell cell = excelRow.createCell(x + attributeOffset + startCol);
				String value = row.getData()[x];
				if (row.isPlaceholder(x)) {
					value = row.getElementInfo(x).getLabel(); // the export repeats the coordinates the table leaves blank
				}
				writeOlapCell(row, cell, value, x, y, styleMap);
			}
		}
		ExcelWriter.autosize(sheet, startRow, startCol);
	}

	public void exportPreviewData(String name, List<? extends DataRow> data, List<HeaderColumn> headerNames) {
		Map<String, XSSFCellStyle> styleMap = getStyleMap();
		XSSFSheet sheet = wb.createSheet(WorkbookUtil.createSafeSheetName(name));
		XSSFRow headerRow = sheet.createRow(0);
		for (int x = 0; x < headerNames.size(); x++) {
			XSSFCell nameCell = headerRow.createCell(x);
			nameCell.setCellValue(headerNames.get(x).getName());
			nameCell.setCellStyle(styleMap.get(dimHeaderCellStyle));
		}
		for (int y = 0; y < data.size(); y++) {
			DataRow row = data.get(y);
			XSSFRow excelRow = sheet.createRow(y + 1);
			for (int x = 0; x < row.getHeader().size(); x++) {
				XSSFCell cell = excelRow.createCell(x);
				String value = row.getData()[x];
				if (Number.class.isAssignableFrom(headerNames.get(x).getType())) {
					setNumberOrText(cell, value, styleMap.get(previewDataNumericCellStyle));
				} else {
					cell.setCellValue(value);
				}
			}
		}
	}

	protected void setDefaultStyle(XSSFWorkbook wb, XSSFSheet sheet) {
		XSSFCellStyle defaultStyle = wb.getCellStyleAt((short) 0);

		defaultStyle.setFillForegroundColor(IndexedColors.WHITE.getIndex());
		defaultStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		defaultStyle.setAlignment(HorizontalAlignment.LEFT);
		defaultStyle.setIndention((short) (0));

		XSSFFont font = wb.createFont();
		font.setColor(new XSSFColor(new Color(0, 0, 0), null));
		font.setFontName("Arial");
		font.setFontHeightInPoints((short) 10);
		defaultStyle.setFont(font);

		org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCol cTCol = ((XSSFSheet) sheet).getCTWorksheet().getColsArray(0).addNewCol();
		cTCol.setMin(1);
		cTCol.setMax(16384);
		cTCol.setWidth(10);
		cTCol.setStyle(defaultStyle.getIndex());
	}

	public void createFilterSheet(List<DynamicDimension> filterDimensions) {
		XSSFSheet dimSheet = wb.getSheet("FilterDimensions");
		if (dimSheet == null) {
			dimSheet = wb.createSheet("FilterDimensions");
		} else {
			ExcelWriter.clearSheet(dimSheet);
		}
		setDefaultStyle(wb, dimSheet);

		Map<String, XSSFCellStyle> styleMap = getStyleMap();
		XSSFRow row = dimSheet.createRow(0);
		XSSFCell nameCell = row.createCell(0);
		nameCell.setCellValue("Dimension");
		nameCell.setCellStyle(styleMap.get(dimHeaderCellStyle));
		XSSFCell valueCell = row.createCell(1);
		valueCell.setCellStyle(styleMap.get(dimHeaderCellStyle));
		valueCell.setCellValue("Element");
		for (int i = 0; i < filterDimensions.size(); i++) {
			row = dimSheet.createRow(i + 1);
			nameCell = row.createCell(0);
			DynamicDimension w = filterDimensions.get(i);
			nameCell.setCellValue(w.getName());
			nameCell.setCellStyle(styleMap.get(consolidatedCellStyle));
			valueCell = row.createCell(1);
			valueCell.setCellValue(w.getSelectionHandler().getSelectedFilterElement().toString(w.getSelectionHandler().getAttribute()));
		}
		dimSheet.autoSizeColumn(0);
		dimSheet.autoSizeColumn(1);
	}

	public void createMetaData(Layout view, ColibriUser user) {
		XSSFSheet dimSheet = wb.getSheet("MetaData");
		if (dimSheet == null) {
			dimSheet = wb.createSheet("MetaData");
		} else {
			ExcelWriter.clearSheet(dimSheet);
		}
		setDefaultStyle(wb, dimSheet);

		XSSFRow row = dimSheet.createRow(0);
		XSSFCell nameCell = row.createCell(0);
		nameCell.setCellValue("View-Name");
		XSSFCell valueCell = row.createCell(1);
		valueCell.setCellValue(view.getName());

		row = dimSheet.createRow(1);

		nameCell = row.createCell(0);
		nameCell.setCellValue("Export-Date");
		valueCell = row.createCell(1);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyy, HH:mm:ss");
		Date d = new Date();
		valueCell.setCellValue(dateFormat.format(d));

		row = dimSheet.createRow(2);

		nameCell = row.createCell(0);
		nameCell.setCellValue("Export-User");
		valueCell = row.createCell(1);
		valueCell.setCellValue(user.getCompleteName());

		dimSheet.autoSizeColumn(0);
		dimSheet.autoSizeColumn(1);
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	private Locale getLocale() {
		Locale locale = language != null ? new Locale(language, country) : Locale.UK;
		return locale;
	}

	private char getDecimalSperator() {
		DecimalFormatSymbols symbol = new DecimalFormatSymbols(Locale.UK);
		return symbol.getDecimalSeparator();
	}

	private char getGroupingSeperator() {
		DecimalFormatSymbols symbol = new DecimalFormatSymbols(Locale.UK);
		return symbol.getGroupingSeparator();
	}

	public String getPattern() {
		return pattern;
	}

	public void setPattern(String pattern) {
		this.pattern = pattern;
	}

	private NumberFormat getNumberFormat() {
		if (numberformat == null) {
			numberformat = new DecimalFormat(getPattern() != null ? getPattern() : "0.00", new DecimalFormatSymbols(getLocale()));
		}
		return numberformat;
	}

	public void recalculateFormulas() {
		try {
			XSSFFormulaEvaluator.evaluateAllFormulaCells(wb);
		} catch (Exception e) {
			log.error("Failed to calculate excel template formulas: " + Errors.describe(e), Errors.internal(e));
		} finally {
			wb.setForceFormulaRecalculation(true);
		}
	}

	public String getSheetName() {
		return sheetName;
	}

	public void setSheetName(String sheetName) {
		this.sheetName = WorkbookUtil.createSafeSheetName(sheetName);
	}

	public String getCountry() {
		return country;
	}

	public void setCountry(String country) {
		if (country != null) {
			this.country = country;
		}
	}

}
