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

package com.proclos.colibriweb.modules;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.util.List;
import java.util.function.Consumer;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.editors.ExcelHelper;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.etl.HeaderColumn;

public class DataExporter {

	private static final Logger log = LogManager.getLogger(DataExporter.class);

    public static StreamedContent getPreviewXLSX(String fileName, List<HeaderColumn> dataHeader, List<? extends DataRow> data, Consumer<String> errorHandler) {
        try {
            XSSFWorkbook wb = new XSSFWorkbook();
            ExcelHelper excelHelper = new ExcelHelper(wb);
            String resultFileName = fileName;
            excelHelper.exportPreviewData(resultFileName, data, dataHeader);
            resultFileName += ".xlsx";

            final byte[] bytes;
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                wb.write(out);
                out.flush();
                wb.close();
                out.close();
                bytes = out.toByteArray();

                StreamedContent file = DefaultStreamedContent.builder().name(resultFileName.replaceAll("\\s+", ""))
                        .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").stream(() -> new ByteArrayInputStream(bytes)).build();
                return file;
            }
        } catch (Exception e) {
            errorHandler.accept(Errors.describe(e));
            log.warn("XLSX export failed: " + Errors.describe(e), e);
        }
        return null;
    }

    public static StreamedContent getPreviewCSV(String fileName, List<HeaderColumn> dataHeader, List<? extends DataRow> data, Consumer<String> errorHandler) {

        try {
            String resultFileName = fileName;
            resultFileName += ".csv";

            final byte[] bytes;
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                OutputStreamWriter w = new OutputStreamWriter(out);
                PrintWriter pw = new PrintWriter(w);

                // --- write TableHeader -----------------------
                for (HeaderColumn c : dataHeader) {
                    pw.write(csv(c.getName()));
                    pw.write(";");
                }
                pw.println();

                // --- write TableData -------------------------
                for (DataRow r : data) {
                    String line = csvLine(r.getData(), r.size());
                    if (line != null) {
                        pw.println(line);
                    }
                }

                // --- complete response -----------------------
                pw.flush();
                out.flush();
                out.close();
                bytes = out.toByteArray();

                StreamedContent file = DefaultStreamedContent.builder().name(resultFileName.replaceAll("\\s+", "")).contentType("text/csv")
                        .stream(() -> new ByteArrayInputStream(bytes)).build();
                return file;
            } catch (Exception e) {
                log.warn("CSV export failed: " + Errors.describe(e), e);
                errorHandler.accept(Errors.describe(e));
            }
        } catch (Exception e) {
            errorHandler.accept(Errors.describe(e));
        }
        return null;
    }

    /** A row as a CSV line, an empty value as an empty field so that the next ones stay in their columns; null for a row without values. */
    static String csvLine(String[] values, int size) {
        StringBuilder line = new StringBuilder();
        boolean empty = true;
        for (int i = 0; i < size; i++) {
            if (values[i] != null) {
                line.append(csv(values[i]));
                empty = false;
            }
            line.append(';');
        }
        return empty ? null : line.toString();
    }

    /** A value as a CSV field: in quotes if it holds the separator, a quote or a line break. */
    static String csv(String value) {
        if (value == null) {
            return "";
        }
        return value.matches("(?s).*[;\"\\r\\n].*") ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }

}
