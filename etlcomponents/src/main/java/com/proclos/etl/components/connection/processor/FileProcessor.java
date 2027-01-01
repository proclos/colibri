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

package com.proclos.etl.components.connection.processor;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.connection.CSVDataDescriptor;
import com.proclos.etl.core.config.connection.CSVDataDescriptor.AddFileNameColumn;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.file.IInputStreamProvider;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.PersistenceUtil;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvReader.CsvReaderBuilder;
import de.siegmar.fastcsv.reader.CsvRecord;
import de.siegmar.fastcsv.reader.CsvRecordHandler;

/**
 * @author khaddadin
 *
 */
public class FileProcessor extends Processor {

	private static final Logger log = LogManager.getLogger(FileProcessor.class);
	private Row row;
	private CsvReader<CsvRecord> reader;
	private Iterator<CsvRecord> readerRow;
	private String extraFileNameColumn = "#_FileName";
	protected CSVDataDescriptor desc = null;
	protected String fileName = null;
	private List<String> firstLine = null;
	private IInputStreamProvider location;

	public FileProcessor(IInputStreamProvider location, String fileName, CSVDataDescriptor desc) throws ComponentRuntimeException {
		this.desc = desc;
		this.fileName = fileName;
		if (this.desc.getAliasMap() == null)
			this.desc.setAliasMap(new AliasMap());
		this.location = location;
	}

	public String getLogDisplayType() {
		return (getOwner() == null || getOwner() instanceof IFileConnection) ? "file" : super.getLogDisplayType();
	}

	protected void init() throws ComponentRuntimeException {
		log.debug("Start reading file " + fileName + " with encoding" + desc.getEncoding());
		reader = getReader();
		readerRow = reader.iterator();
		try {
			// do the skip before building the header
			skip(readerRow);
			firstLine = readerRow.hasNext() ? readerRow.next().getFields() : null;
			row = getHeader(firstLine, desc.getColumns());
			if (desc.isHeader()) {
				firstLine = null;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Error when starting reading the file " + fileName + ": " + Errors.describe(e), e);
		}
	}

	protected CsvReader<CsvRecord> getReader() throws ComponentRuntimeException {
		CsvReader<CsvRecord> reader;
		InputStream s = location.getInputStream(fileName, desc.getSslMode(), desc.getUser(), desc.getPassword());
		try {
			CsvRecordHandler handler = CsvRecordHandler.builder().maxFields(16_384).maxFieldSize(16_777_216).build();
			CsvReaderBuilder builder = CsvReader.builder().fieldSeparator(desc.getDelimiter()).quoteCharacter(desc.getReadingQuote().toCharArray()[0])
					.allowExtraFields(true).allowMissingFields(true);
			reader = builder.build(handler, new InputStreamReader(s, desc.getEncoding()));
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to initialise CSV Reader: " + Errors.describe(e), e);
		}
		return reader;
	}

	private Row getHeader(List<String> line, int columns) throws ComponentRuntimeException {
		if (line == null) {
			if (desc.isHeader())
				throw new ComponentRuntimeException("File is empty but header row is required.");
			else {
				if (columns == 0)
					throw new ComponentRuntimeException("File is empty and number of columns is not specified.");
				else {
					line = new ArrayList<>(columns);
					for (int i = 0; i < columns; i++)
						line.add("");
				}
			}
		}
		if (columns == 0) {
			columns = line.size();
		}
		if (line.size() > 0) {
			line = new ArrayList<>(line); // neded be to modifiable
			String firstline = line.get(0);
			// header name from file, remove Unicode Byte Order Mark
			line.set(0, firstline.replaceFirst("^[\uFEFF]", ""));
			if (!line.get(0).equals(firstline))
				log.debug("Trimming the BOM character from the beginning of the file.");
		}

		List<String> columnNames = new ArrayList<String>();
		List<String> origNames = new ArrayList<String>();
		HashSet<String> names = new HashSet<String>();
		boolean headerValuesFound = false;
		for (int i = 0; i < columns; i++) {
			String name = null;
			// original default name for no header
			String origName = "column" + Integer.toString(i + 1);
			// default name based on alias for no header
			String defaultName = desc.getAliasMap().getAlias(i + 1, origName);
			if ((desc.isHeader()) && (i < line.size())) {
				String headerName = line.get(i).trim();

				if (!headerName.isEmpty()) {
					origName = headerName;
					headerValuesFound = true;
				}
				name = desc.getAliasMap().getAlias(i + 1, headerName);
				if (name.isEmpty())
					name = defaultName;
				if (name.length() > 128) {
					log.warn("Column name: " + name + " contains more than 128 charaters, hence it will be cut to only 128.");
					name = name.substring(0, 127);
				}
				if (names.contains(name.toLowerCase())) {
					String substitute = defaultName;
					if (names.contains(substitute)) {
						substitute = NamingUtil.internal(defaultName);
					}
					log.warn("Header name " + name + " is duplicate in file " + getName() + ". Using name " + substitute + " instead.");
					name = substitute;
				}
			} else
				name = defaultName;
			columnNames.add(name);
			names.add(name.toLowerCase());
			origNames.add(origName);
		}
		if (desc.isHeader() && !headerValuesFound)
			log.warn("Header line is empty");

		if (!desc.getAddFileNameColumn().equals(AddFileNameColumn.none)) {
			if (columnNames.contains(extraFileNameColumn)) {
				throw new ComponentRuntimeException("Column " + extraFileNameColumn + " already exists in file " + getName());
			}
			columnNames.add(0, extraFileNameColumn);
		}

		Row row = PersistenceUtil.getColumnDefinition(columnNames);
		// set orignal names in aliases
		for (int i = 0; i < origNames.size(); i++) {
			String origName = origNames.get(i);
			if (!row.getColumn(i).getName().equals(origName)) {
				if (!desc.getAliasMap().hasAlias(i + 1)) {
					AliasMapElement m = new AliasMapElement();
					m.setOrigin(origName);
					m.setColumn(i + 1);
				} else {
					for (String key : desc.getAliasMap().getAliases()) {
						AliasMapElement m = desc.getAliasMap().getElement(key);
						if (m.getColumn() == i + 1) {
							m.setOrigin(origName);
							break;
						}
					}
				}
			}
		}

		return row;
	}

	private void skip(Iterator<CsvRecord> iterator) {
		for (int i = 0; i < desc.getSkip(); i++) {
			if (iterator.hasNext())
				iterator.next();
		}
	}

	protected boolean fillRow(Row row) throws Exception {
		if (reader == null) {
			throw new ComponentRuntimeException("Reader is already closed.");
		}
		List<String> line = null;
		if (firstLine != null) {
			line = firstLine;
			firstLine = null;
		} else {
			line = readerRow.hasNext() ? readerRow.next().getFields() : null;
		}
		if (line == null) {
			reader.close();
			return false;
		}
		int add = (!desc.getAddFileNameColumn().equals(AddFileNameColumn.none) ? 1 : 0);
		if (line.size() > 0) {
			for (int i = 0; i < Math.min(row.size() - add, line.size()); i++) {
				String value = line.get(i);
				// A single occurence of the quote in the file is not allowed. CSV Reader returns complete file in that case, so this line contains a Carriage Return
				// if(value != null && value.contains("\n") && value.contains(readingQuote) && value.indexOf(readingQuote)<value.indexOf("\n")){
				// log.warn("Single occurence of enclosure character "+ quote +" is not allowed in data of file extract " + getName() + " in line starting with " +
				// NamingUtil.removeIllegalWhiteSpaces(line[0]) +",... The rest of the file is
				// ignored.");
				// break;
				// }
				// else{
				row.getColumn(i + add).setValue(value);
			}
			for (int i = Math.min(row.size() - add, line.size()); i < row.size() - add; i++)
				row.getColumn(i + add).setValue(null);

			if (!desc.getAddFileNameColumn().equals(AddFileNameColumn.none)) {
				String name = null;
				if (desc.getAddFileNameColumn().equals(AddFileNameColumn.path)) {
					name = fileName;
				} else {
					name = Paths.get(fileName).getFileName().toString();
				}
				row.getColumn(extraFileNameColumn).setValue(name);
			}
		}
		return true;
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void cleanUp() {
		log.debug("Closing file processor " + getName());
		try {
			if (reader != null) {
				reader.close();
				reader = null;
			}
		} catch (Exception e) {
			log.debug(e.getMessage());
		}
		;

	}

}
