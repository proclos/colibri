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

import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import org.json.JSONObject;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

public class JsonWriter extends BaseWriter {

	private String fileToAdd = null;
	private String encoding; // of the file to add
	private String customRoot = "data";

	public JsonWriter(OutputStream out) {
		super(out);
	}

	public JsonWriter(Writer out) {
		super(out);
	}

	public JsonWriter(Writer out, String fileToAdd, String encoding) {
		super(out);
		this.fileToAdd = fileToAdd;
		this.encoding = encoding;
	}

	public void write(IProcessor rows) throws ComponentRuntimeException {
		try {
			if (rows != null) {
				checkFileToAdd();
				Row row = rows.current();
				if (row.size() > 0) {
					writer.println("{\"" + customRoot + "\":[");
				}
				boolean firstLine = !doFileAdd();
				row = rows.next();
				while (row != null && (row.size() > 0)) {
					if (!firstLine) {
						writer.print(",");
					}
					writer.print("{");
					for (int i = 0; i < row.size() - 1; i++) {
						writer.print(
								JSONObject.quote(row.getColumn(i).getName()) + ":" + JSONObject.quote(getValue(row.getColumn(i).getValueAsString())) + ",");
					}
					writer.println(JSONObject.quote(row.getColumn(row.size() - 1).getName()) + ":"
							+ JSONObject.quote(getValue(row.getColumn(row.size() - 1).getValueAsString())) + "}");
					linesOut++;
					// TODO there is an empty line in this setup at the end of the file.
					row = rows.next();
					firstLine = false;
				}

				writer.println("]}");
				checkWritten();
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to write to JSON stream: " + Errors.describe(e), e);
		} finally {
			if (autoclose)
				close();
		}
	}

	/** Writes the rows of the existing file. @return if there are any */
	private boolean doFileAdd() throws IOException {
		boolean added = false;
		if (fileToAdd != null) {
			BufferedReader bf = FileUtil.getBufferedReader(fileToAdd, encoding);
			String line = bf.readLine(); // ignores the first line
			while ((line = bf.readLine()) != null && !line.trim().equals("]}")) {
				writer.println(line);
				added = added || !line.isBlank();
			}
			bf.close();
		}
		return added;
	}

	private void checkFileToAdd() throws IOException, ComponentRuntimeException {
		if (fileToAdd != null) {
			BufferedReader bf = null;
			try {
				bf = FileUtil.getBufferedReader(fileToAdd, encoding);
				// skip the prolog
				String line = bf.readLine();
				if (line == null) {
					throw new ComponentRuntimeException("The existing file is empty.");
				}
				int index = line.trim().indexOf('[');
				if (index == -1 || !line.trim().substring(0, index + 1).matches("\\{\\s*\"" + customRoot + "\"\\s*:\\s*\\[")) {
					throw new ComponentRuntimeException(
							"The start line does not include the root as expected. The first line should start with {\"" + customRoot + "\":[");
				}
				bf.close();
			} catch (ComponentRuntimeException e) {
				throw e;
			} finally {
				if (bf != null)
					bf.close();
			}
		}

	}

	public void setCustomRoot(String customRoot) {
		this.customRoot = customRoot;
	}

}
