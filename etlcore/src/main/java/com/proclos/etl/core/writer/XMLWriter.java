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
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.Charset;
import java.util.regex.Matcher;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.XMLUtil;

import org.apache.logging.log4j.LogManager;

public class XMLWriter extends BaseWriter {

	private String dataStartTag = "<data>";
	private String dataEndTag = "</data>";
	private String headerStartTag = "<header>";
	private String headerEndTag = "</header>";
	private String rowStartTag = "<row>";
	private String rowEndTag = "</row>";
	private String valueStartTag = "<value>";
	private String valueEndTag = "</value>";
	protected String inputTemplate = valueStartTag + "%s" + valueEndTag;
	private boolean columnNameAsTagName = false;
	private boolean withProlog = false;
	private String fileToAdd = null;
	private String encoding; // of the file to add

	private static String tab1 = "\t";
	private static String tab2 = "\t\t";
	private String prolog = "<?xml version=\"1.0\" encoding=\"ENCODING_VALUE\"?>";
	private static final Logger log = LogManager.getLogger(XMLWriter.class);

	public XMLWriter(OutputStream out, String encoding) {
		super(out);
		prolog = prolog.replace("ENCODING_VALUE", getCanoncicalEncoding(encoding));
	}

	public XMLWriter(Writer out, String encoding) {
		super(out);
		prolog = prolog.replace("ENCODING_VALUE", getCanoncicalEncoding(encoding));
	}

	public XMLWriter(Writer out, String fileToAdd, String encoding) {
		super(out);
		prolog = prolog.replace("ENCODING_VALUE", getCanoncicalEncoding(encoding));
		this.fileToAdd = fileToAdd;
		this.encoding = encoding;
	}

	private String getCanoncicalEncoding(String encoding) {
		return Charset.forName(encoding).name();
	}

	public void write(IProcessor rows) throws ComponentRuntimeException {
		if (rows != null) {
			try {
				Row row = rows.current();
				checkFileToAdd();
				if (withProlog) {
					writer.println(prolog);
					withProlog = false;
				}
				if (row != null) {
					writer.println(dataStartTag);
					if (row.size() > 0 && !columnNameAsTagName) {// print header

						writer.println(tab1 + headerStartTag);
						for (int i = 0; i < row.size(); i++) {
							writer.println(tab2 + getXMLEncoding(row.getColumn(i), row.getColumn(i).getName()));
						}
						writer.println(tab1 + headerEndTag);

					}

					doFileAdd();

					row = rows.next();
					while (row != null && (row.size() > 0)) {
						writer.println(tab1 + rowStartTag);
						for (int i = 0; i < row.size(); i++) {
							writer.println(tab2 + getXMLEncoding(row.getColumn(i), getValue(row.getColumn(i).getValueAsString())));
						}
						writer.println(tab1 + rowEndTag);
						linesOut++;
						// TODO there is an empty line in this setup at the end of the file.
						row = rows.next();
					}
					writer.println(dataEndTag);
				checkWritten();
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to write to xml stream: " + Errors.describe(e), e);
			} finally {
				writer.flush();
				if (autoclose)
					close();
			}
		}
	}

	/**
	 * @throws FileNotFoundException
	 * @throws IOException
	 */
	private void doFileAdd() throws FileNotFoundException, IOException {
		if (fileToAdd != null) {
			BufferedReader bf = FileUtil.getBufferedReader(fileToAdd, encoding);
			String startString = dataStartTag;
			String endString = dataEndTag;
			if (!this.columnNameAsTagName) {
				startString = headerEndTag;
			}
			String line = null;
			boolean include = false;
			while ((line = bf.readLine()) != null) {
				if (include && line.indexOf(endString) == -1)
					writer.println(line);
				else if (!include && line.indexOf(startString) != -1) {
					include = true;
				} else {
				}
			}
			bf.close();
		}
	}

	private void checkFileToAdd() throws IOException, ComponentRuntimeException {
		if (fileToAdd != null) {
			BufferedReader bf = null;
			try {
				bf = FileUtil.getBufferedReader(fileToAdd, encoding);
				// skip the prolog
				String line = bf.readLine();
				if (line == null) {
					log.debug("The existing file is empty.");
					return;
				}
				line = bf.readLine().trim();
				if (line.indexOf(dataStartTag) == -1) {
					throw new ComponentRuntimeException("The existing file does not have the root tag " + dataStartTag + ".");
				}
				line = bf.readLine().trim();
				if (!this.columnNameAsTagName) {
					if (line.indexOf(headerStartTag) == -1) {
						throw new ComponentRuntimeException("The existing file has no header tag although columnNameAsTag is false.");
					}
				} else {
					if (line.indexOf(headerStartTag) != -1) {
						throw new ComponentRuntimeException("The existing file has a header tag although columnNameAsTag is true.");
					}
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

	protected String getXMLEncoding(IColumn iColumn, String input) {
		String encodedInput = XMLUtil.xmlEncodeString(input);
		if (!columnNameAsTagName)
			return inputTemplate.replaceFirst("%s", Matcher.quoteReplacement(encodedInput));
		else
			return "<" + iColumn.getName() + ">" + encodedInput + "</" + iColumn.getName() + ">";
	}

	public void setDataTag(String data, String defaultNamespace) {
		dataStartTag = "<" + data + (defaultNamespace != null ? " xmlns=\"" + defaultNamespace + "\"" : "") + ">";
		dataEndTag = "</" + data + ">";
	}

	public void setRowTag(String row) {
		rowStartTag = "<" + row + ">";
		rowEndTag = "</" + row + ">";
	}

	public void setColumnNameAsTagName(boolean columnNameAsTagName) {
		this.columnNameAsTagName = columnNameAsTagName;
	}

	public void setWithProlog(boolean withProlog) {
		this.withProlog = withProlog;
	}

}
