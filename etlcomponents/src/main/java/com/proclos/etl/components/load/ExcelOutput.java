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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbookFactory;

import com.proclos.etl.components.connection.ExcelConnection;
import com.proclos.etl.core.component.ComponentRuntimeException;

/** The workbook that the Excel loads write: opened or created, and stored at its connection's location. */
final class ExcelOutput {

	private static final int MAX_SHEET_NAME = 31;

	private ExcelOutput() {
	}

	/** An empty workbook; S3 names its files {@code key@bucket}. */
	static Workbook create(String database) {
		return database.matches("(?i)[^@]*\\.xls(@.*)?") ? new HSSFWorkbook() : new XSSFWorkbook();
	}

	/** The connection's workbook, or an empty one if there is none yet. One that can't be opened is an error: it would be replaced. */
	static Workbook openOrCreate(ExcelConnection connection) throws ComponentRuntimeException, IOException {
		if (!connection.exists()) {
			return create(connection.getDatabase());
		}
		Object content = connection.open();
		return content instanceof OPCPackage pkg ? XSSFWorkbookFactory.createWorkbook(pkg) : (Workbook) content;
	}

	/** Stores the workbook. It is complete before its file is opened: that file may be the one the workbook was read from. */
	static void write(Workbook workbook, ExcelConnection connection) throws ComponentRuntimeException, IOException {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		workbook.write(content);
		// S3 and the file manager store the file when the stream is closed
		try (OutputStream out = connection.getLocation().getOutputStream(connection.getDatabase(), connection.getOutputSslMode(), connection.getUser(),
				connection.getPassword())) {
			content.writeTo(out);
			out.flush();
		}
	}

	/** Excel's names for these sheets, in their order: valid, at most 31 characters, and different also without regard to case. */
	static List<String> sheetNames(Collection<String> names) {
		List<String> result = new ArrayList<>();
		Set<String> used = new HashSet<>();
		for (String name : names) {
			String safe = WorkbookUtil.createSafeSheetName(name);
			String unique = safe;
			for (int i = 2; !used.add(unique.toLowerCase(Locale.ROOT)); i++) {
				String suffix = " (" + i + ")";
				unique = safe.substring(0, Math.min(safe.length(), MAX_SHEET_NAME - suffix.length())) + suffix;
			}
			result.add(unique);
		}
		return result;
	}
}
