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

package com.proclos.etl.core.writer;

import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.util.Collection;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

import de.siegmar.fastcsv.writer.CsvWriter;
import de.siegmar.fastcsv.writer.CsvWriter.CsvWriterBuilder;
import de.siegmar.fastcsv.writer.QuoteStrategies;

public class CSVWriter extends BaseWriter {

	private char delimiter = ';';
	protected String quote = "\"";
	protected boolean header = true;
	private CsvWriter csvWriter;

	public CSVWriter(OutputStream out) {
		super(out);
	}

	public CSVWriter(Writer out) {
		super(out);
	}

	private CsvWriter getWriter() {
		if (csvWriter == null) {
			CsvWriterBuilder builder = CsvWriter.builder().fieldSeparator(delimiter).quoteCharacter('"').quoteStrategy(QuoteStrategies.ALWAYS); // Always quote for backward compatibility
			csvWriter = builder.build(writer);
		}
		return csvWriter;
	}

	public void write(IProcessor rows) throws ComponentRuntimeException {
		if (rows != null) {
			try {
				CsvWriter csv = getWriter();
				Row row = rows.current();
				if (row != null) {
					if (header && (row.size() > 0)) {// print header
						csv.writeRecord(row.getColumnNames());
					}
					row = rows.next();
					while (row != null && (row.size() > 0)) {
						csv.writeRecord(row.getColumnValues());
						linesOut++;
						// TODO there is an empty line in this setup at the end of the file.
						row = rows.next();
					}
				}
				csv.flush();
				checkWritten();
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to write to csv stream: " + Errors.describe(e), e);
			} finally {
				if (autoclose) {
					close();
				}
			}
		}
	}

	public void setQuote(String quote) {
		this.quote = quote;
	}

	public void setDelimiter(char delimiter) {
		this.delimiter = delimiter;
	}

	public void println(Collection<String> values) {
		if (values.size() > 0) {
			getWriter().writeRecord(values);
		}
	}

	public void setHeader(boolean header) {
		this.header = header;
	}

	public void close() {
		if (csvWriter != null) {
			try {
				csvWriter.close();
			} catch (IOException e) {
				// ignore
			}
			csvWriter = null;
		}
		super.close();
	}

}
