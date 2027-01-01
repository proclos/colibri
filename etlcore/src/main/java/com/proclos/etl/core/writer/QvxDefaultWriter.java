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

import java.nio.ByteBuffer;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.io.Writer;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.XMLUtil;

public class QvxDefaultWriter extends BaseWriter {

	private String tableName;
	private String filename;

	public QvxDefaultWriter(Writer out, String filename) {
		super(out);
		this.filename = filename;
	}

	private void addChild(Element el, String tag, String content) {
		Element element = new Element(tag);
		element.addContent(content);
		el.addContent(element);
	}

	private boolean isNumericalColumn(IColumn column) {
		return Number.class.isAssignableFrom(column.getValueType());
	}

	private String createMetadataHeader(Row row) throws IOException {
		Element header = new Element("QvxTableHeader");
		addChild(header, "MajorVersion", "1");
		addChild(header, "MinorVersion", "0");
		addChild(header, "TableName", tableName);
		addChild(header, "UsesSeparatorByte", "true");
		addChild(header, "BlockSize", "0");

		Element fields = new Element("Fields");
		header.addContent(fields);

		for (int i = 0; i < row.size(); i++) {
			Element field = new Element("QvxFieldHeader");
			addChild(field, "FieldName", row.getColumn(i).getName());

			if (isNumericalColumn(row.getColumn(i))) {
				addChild(field, "Type", "QVX_IEEE_REAL");
				addChild(field, "Extent", "QVX_FIX");
				addChild(field, "NullRepresentation", "QVX_NULL_FLAG_SUPPRESS_DATA");
				addChild(field, "CodePage", "65001");
				addChild(field, "ByteWidth", "8");
				addChild(field, "FixPointDecimals", "0");
				addChild(field, "BigEndian", "true");
				Element fieldFormat = new Element("FieldFormat");
				addChild(fieldFormat, "Type", "REAL");
				addChild(fieldFormat, "nDec", "0");
				addChild(fieldFormat, "UseThou", "0");
				addChild(fieldFormat, "Fmt", "");
				addChild(fieldFormat, "Dec", ".");
				addChild(fieldFormat, "Thou", ",");
				field.addContent(fieldFormat);
			} else {
				addChild(field, "Type", "QVX_TEXT");
				addChild(field, "Extent", "QVX_ZERO_TERMINATED");
				addChild(field, "NullRepresentation", "QVX_NULL_FLAG_SUPPRESS_DATA"); // recommended by Qlik
				addChild(field, "CodePage", "65001");
				addChild(field, "ByteWidth", "0");
				addChild(field, "FixPointDecimals", "0");
				addChild(field, "BigEndian", "false");

			}
			fields.addContent(field);
		}
		String headerString = XMLUtil.jdomToString(header);
		headerString = headerString.replaceFirst("encoding=\"UTF-8\"\\?>", "encoding=\"UTF-8\" standalone=\"yes\"?>");
		return headerString.strip(); // write() ends it
	}

	private byte[] convNumToByteArray(String input) {
		return ByteBuffer.allocate(Double.BYTES).putDouble(Double.parseDouble(input)).array();
	}

	private byte[] convStringToByteArray(String input) throws UnsupportedEncodingException {
		return input.getBytes("UTF-8");
	}

	@Override
	public void write(IProcessor rows) throws ComponentRuntimeException {
		Row row = rows.current();
		if (row == null) {
			throw new ComponentRuntimeException("No data to write.");
		}

		try {
			writer.print(createMetadataHeader(row));
			writer.flush();
			writer.close();

			try (OutputStream output = new BufferedOutputStream(new FileOutputStream(filename, true))) {
				output.write(0x0d);
				output.write(0x0a);
				output.write(0x00);

				linesOut = 0;
				row = rows.next();
				while (row != null && (row.size() > 0)) {
					output.write(0x1e);
					for (int i = 0; i < row.size(); i++) {
						String value = row.getColumn(i).getValueAsString();

						if (isNumericalColumn(row.getColumn(i))) {
							if (value == null || value.isBlank()) {
								output.write(0x01);
							} else {
								output.write(0x00);
								output.write(convNumToByteArray(value));
							}
						} else {
							if (value == null || value.isEmpty()) {
								output.write(0x01);
							} else {
								output.write(0x00);
								output.write(convStringToByteArray(value));
								output.write(0x00);
							}
						}
					}
					linesOut++;
					row = rows.next();
				}
				output.write(0x1c);
			}

		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to write to qvx stream: " + Errors.describe(e), e);
		} finally {
			if (autoclose) {
				close();
			}
		}
	}

	public String getTableName() {
		return tableName;
	}

	public void setTableName(String tableName) {
		this.tableName = tableName;
	}
}
