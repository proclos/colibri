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

package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackagingURIHelper;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ExcelSheetParserTest {

	private static OPCPackage open(XSSFWorkbook workbook) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		workbook.write(out);
		return OPCPackage.open(new ByteArrayInputStream(out.toByteArray()));
	}

	private static List<?> parse(OPCPackage file, String range) throws Exception {
		ExcelSheetParser parser = new ExcelSheetParser(file, new ExcelExtract().new Range(range), new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"));
		parser.process();
		return parser.getData().stream().map(row -> row.stream().map(v -> v == null ? null : v + ":" + v.getClass().getSimpleName()).toList()).toList();
	}

	private static XSSFWorkbook dates(boolean date1904) {
		XSSFWorkbook workbook = new XSSFWorkbook();
		workbook.getCTWorkbook().getWorkbookPr().setDate1904(date1904);
		CellStyle style = workbook.createCellStyle();
		style.setDataFormat((short) 14);
		Row row = workbook.createSheet("S").createRow(0);
		LocalDate[] days = { LocalDate.of(1931, 5, 1), LocalDate.of(2026, 12, 20), LocalDate.of(2075, 1, 2) };
		for (int i = 0; i < days.length; i++) {
			row.createCell(i).setCellStyle(style);
			row.getCell(i).setCellValue(days[i].atTime(14, 30, 5));
		}
		return workbook;
	}

	/** By way of a text with a two-digit year the first and the last came out a century off. */
	@Test
	void datesKeepTheirCentury() throws Exception {
		List<?> expected = List.of(List.of("1931-05-01 14:30:05:String", "2026-12-20 14:30:05:String", "2075-01-02 14:30:05:String"));
		assertEquals(expected, parse(open(dates(false)), null));
		assertEquals(expected, parse(open(dates(true)), null));
	}

	/** Texts in the cells themselves, formatted ones in several parts, cells without a reference, an empty number. */
	@Test
	void textsInTheCells() throws Exception {
		XSSFWorkbook workbook = new XSSFWorkbook();
		workbook.createSheet("S");
		OPCPackage file = open(workbook);
		String sheet = """
				<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
				<row r="1"><c r="A1" t="inlineStr"><is><r><t>Wien </t></r><r><t>Mitte</t></r><rPh sb="0" eb="1"><t>reading</t></rPh></is></c><c r="B1"><v>5</v></c></row>
				<row r="2"><c t="inlineStr"><is><t>a</t></is></c><c><v>1.5</v></c><c t="b"><v></v></c></row>
				<row r="3"><c r="B3"><v></v></c><c r="C3"><v>7</v></c></row>
				</sheetData></worksheet>""";
		try (OutputStream out = file.getPart(PackagingURIHelper.createPartName("/xl/worksheets/sheet1.xml")).getOutputStream()) {
			out.write(sheet.getBytes(StandardCharsets.UTF_8));
		}
		assertEquals(List.of(List.of("Wien Mitte:String", "5:Integer"), List.of("a:String", "1.5:NumberText", "TRUE:String"), Arrays.asList(null, null, "7:Integer")), parse(file, null));
		assertEquals(List.of(List.of("5:Integer"), List.of("1.5:NumberText")), parse(file, "S!b1:b2"));
	}
}
