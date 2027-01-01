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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.proclos.etl.components.connection.ExcelSAXConnection;
import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.source.processor.IProcessor;

/** firstRowType: the columns' types from the first data row, whichever way the workbook is read. */
class ExcelColumnTypesTest {

	private static byte[] budget() throws Exception {
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			CellStyle day = workbook.createCellStyle();
			day.setDataFormat((short) 14);
			Sheet sheet = workbook.createSheet("Budget");
			Object[][] rows = { { "Customer", "Number", "Date", "Amount" }, { "Miller", 4711, LocalDate.of(2026, 12, 1), 1250.5 },
					{ "Huber", 12345678901d, LocalDate.of(2026, 12, 2), 900 }, { "Maier", 3, LocalDate.of(2026, 12, 3), "n/a" } };
			for (Object[] values : rows) {
				Row row = sheet.createRow(sheet.getPhysicalNumberOfRows());
				for (Object v : values) {
					var cell = row.createCell(Math.max(0, row.getLastCellNum()));
					if (v instanceof Number n) {
						cell.setCellValue(n.doubleValue());
					} else if (v instanceof LocalDate d) {
						cell.setCellValue(d);
						cell.setCellStyle(day);
					} else {
						cell.setCellValue((String) v);
					}
				}
			}
			workbook.write(out);
			return out.toByteArray();
		}
	}

	private static List<List<Object>> read(boolean asStream, boolean types) throws Exception {
		byte[] file = budget();
		Object opened = asStream ? OPCPackage.open(new ByteArrayInputStream(file)) : new XSSFWorkbook(new ByteArrayInputStream(file));
		ExcelSAXExtract extract = new ExcelSAXExtract() {
			private final ExcelSAXConnection connection = new ExcelSAXConnection() {
				@Override
				public Object open() {
					return opened;
				}

				@Override
				public boolean isMemoryOptimised() {
					return asStream;
				}

				@Override
				public void close() {
				}
			};

			@Override
			public ExcelSAXConnection getConnection() {
				return connection;
			}
		};
		extract.header = true;
		extract.typeRow = types ? 1 : 0;
		extract.range = extract.new Range("Budget!$A$1:$D$4");
		extract.range.setInclusionSet(new ArrayList<>());
		extract.setAliasMap(new AliasMap());
		IProcessor rows = extract.getSourceProcessor(0);
		List<List<Object>> result = new ArrayList<>();
		result.add(new ArrayList<>(rows.current().getColumns().stream().map(c -> c.getValueType().getSimpleName()).toList()));
		while (rows.next() != null) {
			List<Object> values = new ArrayList<>();
			for (IColumn c : rows.current().getColumns()) {
				values.add(c.getValue() instanceof Date d ? new java.sql.Date(d.getTime()).toString() : c.getValue());
			}
			result.add(values);
		}
		return result;
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void theFirstRowGivesTheTypes(boolean asStream) throws Exception {
		List<List<Object>> rows = read(asStream, true);
		assertEquals(List.of("String", "Double", "Date", "Double"), rows.get(0));
		assertEquals(List.of("Miller", 4711d, "2026-12-01", 1250.5), rows.get(1));
		assertEquals(List.of("Huber", 12345678901d, "2026-12-02", 900d), rows.get(2));
		assertEquals(java.util.Arrays.asList("Maier", 3d, "2026-12-03", null), rows.get(3));
	}

	@Test
	void withoutItNumbersAreTextAsTheFileWritesThem() throws Exception {
		List<List<Object>> rows = read(true, false);
		assertEquals(List.of("String", "String", "String", "String"), rows.get(0));
		assertEquals("4711.0", rows.get(1).get(1)); // what POI writes; Excel itself writes 4711
		assertEquals("1250.5", rows.get(1).get(3));
		assertEquals(Double.valueOf(12345678901d), Double.valueOf(rows.get(2).get(1).toString()));
		assertEquals("n/a", rows.get(3).get(3));
	}
}
