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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.connection.ExcelConnection;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.context.Context;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.impl.TransientExecutionState;
import com.proclos.etl.core.file.FileSystemHandler;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/** What the loads Excel and ExcelMulti write, and that they keep a workbook that is already there. */
class ExcelLoadTest {

	/** A location that stores a file when its stream is closed, as S3 and the file manager do. */
	private static class Store extends FileSystemHandler {
		private byte[] content;
		private boolean unreachable;
		private SSLModes usedSslMode;

		@Override
		public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			if (unreachable) {
				throw new ComponentRuntimeException("no connection");
			}
			return content != null;
		}

		@Override
		public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) {
			return new ByteArrayInputStream(content);
		}

		@Override
		public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) {
			usedSslMode = sslMode;
			return new ByteArrayOutputStream() {
				@Override
				public void close() {
					content = toByteArray();
				}
			};
		}

		@Override
		public String getName() {
			return "S3";
		}
	}

	private static class StoreConnection extends ExcelConnection {
		StoreConnection(Store store) {
			location = store;
			sslMode = SSLModes.verify;
			outputSslMode = SSLModes.verify;
		}

		@Override
		public String getDatabase() {
			return "sftp://host/folder/report.xlsx";
		}

		@Override
		protected String getParameter(String name, String defaultValue) {
			return defaultValue;
		}
	}

	private static class Rows extends Processor {
		private final int size;
		private final IntFunction<Object> values;
		private Row row;
		private int next = 0;

		Rows(int size, IntFunction<Object> values) {
			this.size = size;
			this.values = values;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			row = PersistenceUtil.getColumnDefinition(new String[] { "Value" });
		}

		@Override
		protected Row getRow() {
			return row;
		}

		@Override
		protected boolean fillRow(Row row) {
			if (next >= size) {
				return false;
			}
			row.getColumn(0).setValue(values.apply(next++));
			return true;
		}

		@Override
		protected void cleanUp() {
		}
	}

	private static IProcessor rows(Object... values) throws Exception {
		return rows(values.length, i -> values[i]);
	}

	private static IProcessor rows(int size, IntFunction<Object> values) throws Exception {
		Rows rows = new Rows(size, values);
		rows.initialize();
		return rows;
	}

	/** Runs the load; the state of its run. */
	private static ExecutionState load(Store store, Modes mode, String sheet, Object... values) throws Exception {
		Context context = new Context();
		context.setState(new TransientExecutionState(Locator.parse("Test.loads.Excel")));
		IProcessor rows = rows(values);
		StoreConnection connection = new StoreConnection(store);
		ExcelLoad load = new ExcelLoad() {
			@Override
			public IContext getContext() {
				return context;
			}

			@Override
			public ExcelConnection getConnection() {
				return connection;
			}

			@Override
			protected IProcessor getProcessor() {
				return rows;
			}
		};
		load.setMode(mode);
		load.sheet = sheet;
		load.executeLoad();
		return context.getState();
	}

	private static String text(Workbook workbook, String sheet, int row) {
		return workbook.getSheet(sheet).getRow(row).getCell(0).getStringCellValue();
	}

	@Test
	void updateAndInsertKeepTheOtherSheets() throws Exception {
		Store store = new Store();
		load(store, Modes.CREATE, "First", "a", "b");
		assertEquals(SSLModes.verify, store.usedSslMode);
		load(store, Modes.INSERT, "Second", "c");
		load(store, Modes.UPDATE, "First", "d");
		try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(store.content))) {
			assertEquals(2, workbook.getNumberOfSheets());
			assertEquals("d", text(workbook, "First", 0));
			assertNull(workbook.getSheet("First").getRow(1));
			assertEquals("c", text(workbook, "Second", 0));
		}
	}

	/** A sheet with a single row kept it: without new rows, or when they went to an area elsewhere. */
	@Test
	void updateClearsASheetOfOneRow() throws Exception {
		Store store = new Store();
		load(store, Modes.CREATE, "First", "old");
		load(store, Modes.UPDATE, "First");
		try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(store.content))) {
			assertEquals(0, workbook.getSheet("First").getPhysicalNumberOfRows());
		}
		for (Workbook created : List.of(new XSSFWorkbook(), new HSSFWorkbook())) {
			try (Workbook workbook = created) {
				workbook.createSheet("s");
				ExcelWriter.clearSheet(workbook.getSheet("s")); // no rows yet
				workbook.getSheet("s").createRow(0).createCell(0).setCellValue("old");
				new ExcelWriter().exportProcessor(workbook, "s", "B3:B4", rows("new"), true, false);
				assertNull(workbook.getSheet("s").getRow(0));
				assertEquals("new", workbook.getSheet("s").getRow(2).getCell(1).getStringCellValue());
			}
		}
	}

	@Test
	void updateCreatesAMissingWorkbook() throws Exception {
		Store store = new Store();
		load(store, Modes.UPDATE, "First", "a");
		try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(store.content))) {
			assertEquals("a", text(workbook, "First", 0));
		}
	}

	/** Not a workbook, or a location that can't be reached: the file stays as it is. */
	@Test
	void aWorkbookThatCannotBeOpenedIsNotReplaced() throws Exception {
		Store store = new Store();
		byte[] content = "not a workbook".getBytes();
		for (boolean unreachable : new boolean[] { false, true }) {
			store.content = content;
			store.unreachable = unreachable;
			for (Modes mode : List.of(Modes.UPDATE, Modes.INSERT)) {
				assertTrue(load(store, mode, "First", "a").isFailed());
				assertArrayEquals(content, store.content);
			}
		}
	}

	@Test
	void theFormatFollowsTheFileName() throws Exception {
		for (String name : List.of("a.xls", "folder/a.xls@bucket", "a.XLS")) {
			assertTrue(ExcelOutput.create(name) instanceof HSSFWorkbook, name);
		}
		for (String name : List.of("a.xlsx", "folder/a.xlsx@bucket@host", "a")) {
			assertTrue(ExcelOutput.create(name) instanceof XSSFWorkbook, name);
		}
	}

	@Test
	void sheetNamesAreDifferentAfterShortening() {
		assertEquals(List.of("Quarterly report of Vienna 2026", "Quarterly report of Vienna  (2)", "Total", "total (2)", "a b"),
				ExcelOutput.sheetNames(List.of("Quarterly report of Vienna 2026 A", "Quarterly report of Vienna 2026 B", "Total", "total", "a/b")));
	}

	@Test
	void datesAreDatesInEveryLocale() throws Exception {
		LocalDateTime time = LocalDateTime.of(2026, 12, 28, 10, 15);
		LocalDate day = time.toLocalDate();
		java.sql.Timestamp timestamp = java.sql.Timestamp.valueOf(time);
		java.util.Date date = new java.util.Date(timestamp.getTime());
		Locale former = Locale.getDefault();
		Locale.setDefault(Locale.GERMANY);
		try (Workbook workbook = new XSSFWorkbook()) {
			new ExcelWriter().exportProcessor(workbook, "s", null, rows(timestamp, date, date.toString(), time, java.sql.Date.valueOf(day), day), false, false);
			for (int i = 0; i < 6; i++) {
				Cell cell = workbook.getSheet("s").getRow(i).getCell(0);
				assertTrue(DateUtil.isCellDateFormatted(cell), "row " + i);
				assertEquals(i < 4 ? time : day.atStartOfDay(), cell.getLocalDateTimeCellValue(), "row " + i);
				assertEquals(i < 4 ? "dd.MM.yyyy HH:mm" : "dd.MM.yyyy", cell.getCellStyle().getDataFormatString(), "row " + i);
			}
		} finally {
			Locale.setDefault(former);
		}
	}

	@Test
	void timesAndDatesOutsideExcelsYearsStayText() throws Exception {
		try (Workbook workbook = new XSSFWorkbook()) {
			new ExcelWriter().exportProcessor(workbook, "s", null, rows(java.sql.Time.valueOf("10:15:00"), LocalDate.of(1899, 12, 31), null), false, false);
			assertEquals("10:15:00", text(workbook, "s", 0));
			assertEquals("1899-12-31", text(workbook, "s", 1));
			assertNotNull(workbook.getSheet("s").getRow(2));
		}
	}

	/** Each date had a style of its own: after 4,000 of them (.xlsx 64,000) the rest was text. */
	@Test
	void manyDatesShareOneStyle() throws Exception {
		LocalDate day = LocalDate.of(2026, 12, 28);
		try (Workbook workbook = new HSSFWorkbook()) {
			int styles = workbook.getNumCellStyles();
			new ExcelWriter().exportProcessor(workbook, "s", null, rows(5000, i -> day), false, false);
			assertEquals(CellType.NUMERIC, workbook.getSheet("s").getRow(4999).getCell(0).getCellType());
			assertEquals(styles + 1, workbook.getNumCellStyles());
		}
	}
}
