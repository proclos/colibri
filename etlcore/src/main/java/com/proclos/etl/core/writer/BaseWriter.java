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

import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;

import com.proclos.etl.core.component.ComponentRuntimeException;

public abstract class BaseWriter implements IFileWriter {

	protected PrintWriter writer;

	protected String defaultValue = "";
	protected int linesOut = 0;
	protected boolean autoclose = true;

	public BaseWriter(OutputStream out) {
		autoclose = !out.equals(System.out);
		writer = new PrintWriter(out);
	}

	public BaseWriter(Writer out) {
		writer = new PrintWriter(out);
	}

	public void setAutoClose(boolean autoclose) {
		this.autoclose = autoclose;
	}

	public int getLinesOut() {
		return linesOut;
	}

	protected String getValue(Object value) {
		if (value == null)
			return defaultValue;
		// Display of numerical values
		if (value instanceof Number) {
			Number number = (Number) value;
			DecimalFormat format;
			if (number.intValue() != 0 && (Math.abs(number.floatValue()) < 0.00001) || Math.abs(number.floatValue()) > 1E+10) {
				format = new DecimalFormat("0.######E0");
			} else {
				format = new DecimalFormat("0.######");
			}
			DecimalFormatSymbols symbols = format.getDecimalFormatSymbols();
			symbols.setDecimalSeparator('.');
			format.setDecimalFormatSymbols(symbols);
			return format.format(number.doubleValue());
		}
		String str = value.toString();
		return str;
	}

	public int writeFromReader(BufferedReader reader, int start, int end) throws ComponentRuntimeException {
		int lines = 1;
		try {
			String tmp;
			for (; (tmp = reader.readLine()) != null && lines <= end; lines++) {
				if (lines >= start)
					writer.println(tmp);
			}
			reader.close();
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to write from reader: " + Errors.describe(e), e);
		}
		checkWritten();
		return lines;
	}

	public void writeEmptyLines(int lines) {
		for (int i = 0; i < lines; i++) {
			writer.println();
		}
		writer.flush();
	}

	/** A PrintWriter keeps an error of its stream (disk full, connection lost) to itself: without this, an incomplete file looks complete. */
	protected void checkWritten() throws ComponentRuntimeException {
		if (writer.checkError()) { // flushes first
			throw new ComponentRuntimeException("Not all data could be written: the target is full or the connection to it is lost.");
		}
	}

	public void setDefaultValue(String defaultValue) {
		this.defaultValue = defaultValue;
	}

	public void close() {
		writer.close();
		if (writer.checkError()) { // an upload may fail only now
			LogManager.getLogger(BaseWriter.class).error("The file is not complete: the target is full or the connection to it is lost.");
		}
	}

}
