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

package com.proclos.colibriweb.modules.olap;

import java.awt.Color;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.proclos.colibriweb.editors.ExcelHelper;
import com.proclos.colibriweb.editors.olap.ChartDetail;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.etl.components.load.ExcelWriter;

public class ExcelDashboardHelper extends ExcelHelper {

	public ExcelDashboardHelper(XSSFWorkbook wb, String sheetName) {
		super(wb, sheetName);
	}

	/** Excel's limit for a sheet name. */
	static final int MAX_SHEET_NAME = 31;

	/** One applied filter of a table: the dimension's name and the selection's label. */
	public record AppliedFilter(String dimension, String selection) {
	}

	/**
	 * A sheet name Excel accepts for {@code wanted} that is not among {@code taken} (lower case; the name is added): without the
	 * characters Excel refuses and leading or trailing apostrophes, at most 31 characters, a second "Preise" becomes
	 * "Preise (2)". Excel compares sheet names ignoring case; before, a reused name cleared the first table's sheet.
	 */
	public static String sheetName(String wanted, String fallback, Set<String> taken) {
		String base = wanted == null ? "" : wanted.replaceAll("[\\[\\]*?:/\\\\]", "").replaceAll("^'+|'+$", "").trim();
		if (base.isEmpty()) {
			base = fallback;
		}
		if (base.length() > MAX_SHEET_NAME) {
			base = base.substring(0, MAX_SHEET_NAME).trim();
		}
		String name = base;
		for (int n = 2; taken.contains(name.toLowerCase(Locale.ROOT)); n++) {
			String suffix = " (" + n + ")";
			name = (base.length() + suffix.length() > MAX_SHEET_NAME ? base.substring(0, MAX_SHEET_NAME - suffix.length()).trim() : base) + suffix;
		}
		taken.add(name.toLowerCase(Locale.ROOT));
		return name;
	}

	/**
	 * The table of one dashboard widget, from A1 on: its header rows, the data, the sum row (no title, label or
	 * description above it and no applied filters beside it, so that it can be worked with at once). Returns the applied
	 * filters, which the metadata sheet lists.
	 */
	public List<AppliedFilter> createDashboardData(ChartDetail vd) {

		List<OlapDataRow> data = vd.getOlapDataWithSum();
		Map<String, XSSFCellStyle> styleMap = getStyleMap();
		String shName = getSheetName();
		XSSFSheet sheet = wb.getSheet(shName);
		if (sheet == null) {
			sheet = wb.createSheet(shName);
		} else {
			ExcelWriter.clearSheet(sheet);
		}

		setDefaultStyle(wb, sheet);

		// --- set Tab-Color -------------------------------------
		sheet.setTabColor(new XSSFColor(new Color(166, 244, 255), null));

		// the column header rows the query returned: none when it returned nothing at all, as for a portal group without data in
		// a widget's cube (before 2026-11-13 that failed the whole download with "Index 0 out of bounds for length 0")
		int headerRows = Math.min(vd.getColumns().size(), vd.getOlapData().size());
		int i = 0;
		for (i = 0; i < headerRows; i++) {
			vd.getOlapData().get(i).initFromInfo();
			XSSFRow headerRow = sheet.createRow(i);
			int colIndex = 0;
			for (int j = 0; j < vd.getRows().size(); j++) {
				String str = vd.getOlapData().get(i).getData()[j];
				str = str.replaceAll("\n", ""); // remove lineBreaks
				XSSFCell cell = headerRow.createCell(colIndex++);
				cell.setCellStyle(styleMap.get(tableHeaderLeft));
				cell.setCellValue(str);
			}

			for (int j = vd.getRows().size(); j < vd.getDataHeader().size(); j++) {
				if (i < vd.getOlapData().size()) {
					String str = vd.getOlapData().get(i).getData()[j];
					str = str.replaceAll("\n", ""); // remove lineBreaks
					XSSFCell cell = headerRow.createCell(colIndex++);
					cell.setCellStyle(styleMap.get(tableHeaderRight));
					cell.setCellValue(str);
				}
			}
		}

		// --- special care for empty tables ----------------------
		if (vd.getOlapData().size() <= headerRows) {
			XSSFRow excelRow = sheet.createRow(i);
			XSSFCell cell = excelRow.createCell(0);
			cell.setCellStyle(styleMap.get(noResultsStyle));
			cell.setCellValue("no results found");
		}

		exportOlapData(sheet, data, 0, 0);

		List<AppliedFilter> applied = new ArrayList<>();
		if (vd.getFilters() != null) {
			for (DynamicDimension dw : vd.getFilters()) {
				applied.add(new AppliedFilter(dw.getFriendlyName(), dw.getSelectedFilterElementLabel()));
			}
		}
		return applied;
	}

	/**
	 * The metadata sheet, the workbook's last, ending with the applied filters per table: {@code appliedFilters}
	 * maps a table's sheet name to its filters; with several tables each one's filters come under its sheet name.
	 */
	public void createDashboardMetaData(Dashboard dash, Integer Ncharts, String group, ColibriUser user, Map<String, List<AppliedFilter>> appliedFilters) {

		// --- create or clear sheet -----------------------
		XSSFSheet sheet = wb.getSheet(getSheetName());
		if (sheet == null) {
			sheet = wb.createSheet(getSheetName());
		} else {
			ExcelWriter.clearSheet(sheet);
		}
		setDefaultStyle(wb, sheet);

		// --- add one column on the left side (1cm) -------------
		int leftCols = 1;
		sheet.setColumnWidth(0, 1041);

		// --- set Tab-Color -------------------------------------
		sheet.setTabColor(new XSSFColor(new Color(149, 219, 229), null));

		// --- create MetaaData ----------------------------
		XSSFRow row;
		XSSFCell cell;
		Integer Nrow = 1;

		int Ncol = leftCols;

		if (dash.getName() != null && !dash.getName().isEmpty()) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("Dashboard");

			cell = row.createCell(Ncol++);
			cell.setCellValue(dash.getName());
		}

		if (dash.getTags() != null && !dash.getTags().isEmpty()) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("Tags");

			cell = row.createCell(Ncol++);
			cell.setCellValue(dash.getTags());
		}

		if (dash.getDescription() != null && !dash.getDescription().isEmpty()) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("Description");

			cell = row.createCell(Ncol++);
			cell.setCellValue(dash.getDescription());
		}

		if (dash.getProject() != null) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("Project");

			cell = row.createCell(Ncol++);
			cell.setCellValue(dash.getProject().getName());
		}

		if (group != null && !group.isEmpty()) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("Producer");

			cell = row.createCell(Ncol++);
			cell.setCellValue(group);
		}

		if (Ncharts != null) {
			// ------------------------------
			row = sheet.createRow(Nrow++);
			Ncol = leftCols;
			// ------------------------------
			cell = row.createCell(Ncol++);
			cell.setCellValue("#Charts");

			cell = row.createCell(Ncol++);
			cell.setCellValue(Ncharts);
		}

		// ------------------------------
		Nrow++;
		row = sheet.createRow(Nrow++);
		Ncol = leftCols;
		// ------------------------------
		cell = row.createCell(Ncol++);
		cell.setCellValue("Export Date");

		cell = row.createCell(Ncol++);
		SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyy");
		Date d = new Date();
		cell.setCellValue(dateFormat.format(d));
		// ------------------------------
		row = sheet.createRow(Nrow++);
		Ncol = leftCols;
		// ------------------------------
		cell = row.createCell(Ncol++);
		cell.setCellValue("Export Time");

		cell = row.createCell(Ncol++);
		dateFormat = new SimpleDateFormat("HH:mm:ss");
		cell.setCellValue(dateFormat.format(d));
		// ------------------------------
		row = sheet.createRow(Nrow++);
		Ncol = leftCols;
		// ------------------------------
		cell = row.createCell(Ncol++);
		cell.setCellValue("Export User");

		cell = row.createCell(Ncol++);
		cell.setCellValue(user.getCompleteName());
		// ------------------------------

		// --- applied filters ------------------------------
		if (appliedFilters != null && appliedFilters.values().stream().anyMatch(f -> !f.isEmpty())) {
			Map<String, XSSFCellStyle> styleMap = getStyleMap();
			Nrow++;
			row = sheet.createRow(Nrow++);
			cell = row.createCell(leftCols);
			cell.setCellValue("Applied Filters");
			cell.setCellStyle(styleMap.get(tableHeaderLeft));
			boolean severalTables = appliedFilters.size() > 1;
			for (Map.Entry<String, List<AppliedFilter>> table : appliedFilters.entrySet()) {
				if (table.getValue().isEmpty()) {
					continue;
				}
				if (severalTables) {
					row = sheet.createRow(Nrow++);
					cell = row.createCell(leftCols);
					cell.setCellValue(table.getKey());
					cell.setCellStyle(styleMap.get(sheetLabelStyle));
				}
				for (AppliedFilter filter : table.getValue()) {
					row = sheet.createRow(Nrow++);
					XSSFCellStyle style = styleMap.get(Nrow % 2 == 0 ? dataEvenLeft : dataUnevenLeft);
					cell = row.createCell(leftCols);
					cell.setCellValue(filter.dimension());
					cell.setCellStyle(style);
					cell = row.createCell(leftCols + 1);
					cell.setCellValue(filter.selection());
					cell.setCellStyle(style);
				}
			}
		}

		sheet.autoSizeColumn(leftCols + 0);
		sheet.autoSizeColumn(leftCols + 1);

	}

}
