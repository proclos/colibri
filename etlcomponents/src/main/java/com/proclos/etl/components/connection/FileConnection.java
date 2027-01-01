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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.Arrays;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.connection.processor.FileProcessor;
import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.connection.CSVDataDescriptor;
import com.proclos.etl.core.config.connection.CSVDataDescriptor.AddFileNameColumn;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.processor.ColumnNameProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.writer.CSVWriter;

public class FileConnection extends RelationalConnection implements IFileConnection {

	private static final Logger log = LogManager.getLogger(FileConnection.class);
	protected String quote = "\"";
	protected CSVDataDescriptor desc = new CSVDataDescriptor();
	protected String fileName = null;
	protected IFileLocation location;

	private class CachedProcessor extends Processor {

		private IProcessor cachedResult;
		private int cacheSize;
		private int size;
		private String query;
		private PersistorDefinition definition;

		public CachedProcessor(PersistorDefinition definition, String query, int cacheSize, int size) {
			this.definition = definition;
			this.cacheSize = cacheSize;
			this.size = size;
			this.query = query;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			return cachedResult.next() != null;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return cachedResult.current();
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			IStore store = checkStore();
			log.debug("Getting cached result for:" + getName());
			cachedResult = store.getProcessor(query, size);
			log.debug("Finished getting result for:" + getName());
		}

		private IStore checkStore() throws ComponentRuntimeException {
			IStore store = getStore(definition);
			if (store == null) {
				log.debug("Caching File Connection " + getName() + " to internal persistence (lines: " + cacheSize + ")");
				IProcessor processor = getFileProcessor(new AliasMap(), cacheSize);
				Tuple<IStore, Boolean> storeDef = processor.addPersistor(definition);
				if (storeDef.getSecond()) {
					processor.run();
					// add to state to close at end of execution
					getState().addStoresToClose(Arrays.asList(storeDef.getFirst()));
					log.info("Filled persistence for " + getName());
				}
				processor.close();
				store = storeDef.getFirst();
			} else {
				log.info("Reusing persistence for " + getName());
			}
			return store;
		}

		@Override
		protected void cleanUp() {
			if (cachedResult != null) {
				cachedResult.close();
			}
		}
	}

	@Override
	protected java.sql.Connection connect2Relational() throws ComponentRuntimeException {
		return getInternalConnection(getLocator()).open();
	}

	@Override
	protected String getPersistentSignature(boolean explicitCache, Logger log) throws ComponentRuntimeException {
		String baseSignature = super.getPersistentSignature(explicitCache, log);
		return NamingUtil.internal(ITypes.Connections) + baseSignature; // prepend discriminator for connection to distinguish form sources
	}

	@Override
	public CSVWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException {

		CSVWriter writer = null;
		try {
			if (bufferSizeInKB == 0) {
				writer = new CSVWriter(new OutputStreamWriter(createOutputStream(append), getFileEncoding()));
			} else {
				writer = new CSVWriter(new OutputStreamWriter(new BufferedOutputStream(createOutputStream(append), bufferSizeInKB), getFileEncoding()));
			}
			writer.setDelimiter(desc.getDelimiter());
			boolean withHeader = (append ? false : desc.isHeader());
			writer.setHeader(withHeader);
			writer.setQuote(quote);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to open file " + fileName + " for writing: " + Errors.describe(e), e);
		}
		return writer;
	}

	public OutputStream createOutputStream(boolean append) throws ComponentRuntimeException {
		try {
			if (append && FileLocation.FILESYSTEM.equals(desc.getLocation())) {
				return new FileOutputStream(fileName, append);
			} else {
				return location.getOutputStream(fileName, desc.getSslMode(), desc.getUser(), desc.getPassword());
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	protected int getFirstRow() {
		try {
			int startLine = Math.max(desc.getStart() - 1, 0);
			return startLine;
		} catch (NumberFormatException e) {
			log.error("Failed to parse number of start line in connection " + getName() + ": " + Errors.describe(e));
		}
		return 0;
	}

	protected int getLastRow() throws ComponentRuntimeException {
		try {
			int lastLine = desc.getEnd();
			if (lastLine < getFirstRow() && lastLine != 0) {
				throw new ComponentRuntimeException("In File connection " + getName() + " end line number can be either 0 or smaller than start line.");
			} else {
				return (lastLine == 0) ? Integer.MAX_VALUE : lastLine;
			}
		} catch (NumberFormatException e) {
			log.error("Failed to parse number of end line: " + Errors.describe(e));
		}
		return 0;
	}

	@Override
	public String getServerName() {
		return "internal";
	}

	public String getFileEncoding() {
		return super.getEncoding();
	}

	@Override
	public String getEncoding() {
		// Data is internally stored in utf8 database no matter what the original file encoding was.
		return Recoder.internalCoding;
	}

	public String getDatabaseString() {
		return super.getDatabase();
	}

	@Override
	public String getDatabase() {
		return location.convertFilename(desc.getSslMode(), getDatabaseString());
	}

	@Override
	public void test() throws ComponentRuntimeException {
		testFile();
	}

	protected PersistorDefinition getStoreDefinition() throws ComponentRuntimeException {
		// Generate locator for Filestore Persistor
		Locator loc = getLocator().clone();
		loc.setUseContextAsDefaultSchema(false); // connection name space is default to separate from sources
		loc.setPersistentSchema(getContextName() + "C");
		PersistorDefinition d = new PersistorDefinition(loc, getInternalConnection(getLocator()), getPersistentSignature(true, log), null);
		d.setConfigManager(getContext().getConfigManager());
		return d;
	}

	protected IProcessor getFileProcessor(IAliasMap aliasMap, int size) throws ComponentRuntimeException {
		desc.setAliasMap(aliasMap);
		IProcessor processor = initProcessor(createFileProcessor(fileName, desc), Facets.CONNECTION);
		processor.setFirstRow(getFirstRow());
		size = (size == 0) ? getLastRow() : size;
		processor.setLastRow(Math.min(getLastRow(), getFirstRow() + size));
		return processor;
	}

	protected FileProcessor createFileProcessor(String fileName, CSVDataDescriptor desc) throws ComponentRuntimeException {
		return new FileProcessor(location, fileName, desc);
	}

	protected IStore getStore(PersistorDefinition definition) throws ComponentRuntimeException {
		return DatastoreManager.getInstance().get(getPersistentSignature(true, log));
	}

	@Override
	public synchronized IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size)
			throws ComponentRuntimeException {
		// checkSSL();
		// if we have no query and thus are able to use direct access, there is no need to cache, but we use cache if it is available
		PersistorDefinition definition = getStoreDefinition();
		if (query == null || query.isEmpty()) {
			IStore store = getStore(definition);
			if (store == null) { // use direct access if not already cached
				return getFileProcessor(aliasMap, size);
			} else {
				return store.getProcessor(size);
			}
		} else { // we need to cache since we have a query.
			try {
				testFile();
				IStore store = getStore(definition);
				if (store != null) { // check if already cached and take over cached definition to get correct schema on reuse.
					definition = store.getDefinition();
				}
				// replace query table name with context qualified persistent name
				query = query.replaceAll("(?<!\\.)" + Pattern.quote(escapeName(getName())), // behind a dot it is a column of this name
						Matcher.quoteReplacement(definition.getLocator().getPersistentName(getInternalConnection(getLocator()).getIdentifierQuote())));
				IProcessor result = initProcessor(new CachedProcessor(definition, query, 0, size), Facets.CONNECTION);
				result.current().setAliases(aliasMap);
				return result;
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to read data from file: " + Errors.describe(e), e);
			} finally {
			}
		}
	}

	protected void testFile() throws ComponentRuntimeException {
		location.test(fileName, true, desc.getSslMode(), desc.getUser(), desc.getPassword());
	}

	@Override
	public String getConnectionUrl() throws ComponentRuntimeException {
		return getInternalConnection(getLocator()).getConnectionUrl();
	}

	@Override
	public void init() throws InitializationException {
		super.init();
		try {
			desc.setLocation(FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase()));
			location = FileLocationManager.getHandler(desc.getLocation(), getExecutionUserName()); // TODO NPE
			desc.setSslMode(SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString())));
			super.init();
			if (super.getDatabase().trim().isEmpty()) {
				throw new InitializationException("File name is empty in connection " + getName());
			}
			this.fileName = getDatabase(); // Relative();
			// check not Excel File:
			FileUtil.checkNotExcel(getDatabaseString());

			// Delimiter should be set in File-Connection. In forthcoming release it will be obligatory via xsd
			if (getParameter("delimiter", "").isEmpty()) {
				log.warn("No Delimiter is set in Connection " + getName() + ". Default value \",\" is used");
			}
			String delimiterStr = getParameter("delimiter", ",").replaceAll(NamingUtil.spaceValue(), " ");
			char delimiter = ';';

			if (delimiterStr.isEmpty()) {
				delimiter = ' ';
			} else {
				delimiter = delimiterStr.toCharArray()[0];
				if (delimiterStr.equals("\\t")) {
					delimiter = '\t';
				} else if (delimiterStr.startsWith("\\u")) {
					delimiter = FileUtil.convertUniCodeToChar(delimiterStr);
				} else {
					if (delimiterStr.length() > 1) {
						log.warn("Delimiter length should not be longer than one character. The file " + getName() + " may not be parsed as expected.");
					}
				}
			}
			desc.setDelimiter(delimiter);
			// Quote should be set in File-Connection. In forthcoming release it will be obligatory via xsd
			if (getParameter("quote", "").isEmpty()) {
				log.info("No Enclosure Character (quote) is set in Connection " + getName() + ". Default value \" is used");
			}
			this.quote = getParameter("quote", "\"");
			// TODO deactivated with new csv reader. TO be tested, how it behaves
			// desc.setEscapeQuote((getParameter("enableEscape","false").equalsIgnoreCase("true") ? CSVParser.DEFAULT_ESCAPE_CHARACTER : com.opencsv.CSVWriter.NO_ESCAPE_CHARACTER));
			desc.setReadingQuote(quote);
			if (quote.equalsIgnoreCase(NamingUtil.internal("none")) || quote.equalsIgnoreCase("NONE")) {
				// CSV reader has bug if no quote is defined (Inputs starting with "), so use not-used special character instead
				// For compatibility reasons keep value NONE
				desc.setReadingQuote("\u263A");
				this.quote = "";
			}
			desc.setHeader(getParameter("header", "true").equalsIgnoreCase("true"));
			desc.setSkip(getParameter("skip", "0"));
			desc.setColumns(getParameter("columns", "0"));
			desc.setEnd(getParameter("end", "0"));
			desc.setStart(getParameter("start", "1"));
			String addFileNameColumnStr = getParameter("addFileNameColumn", "none").toLowerCase();
			switch (addFileNameColumnStr) {
			case "none":
				desc.setAddFileNameColumn(AddFileNameColumn.none);
				break;
			case "name":
				desc.setAddFileNameColumn(AddFileNameColumn.name);
				break;
			case "path":
				desc.setAddFileNameColumn(AddFileNameColumn.path);
				break;
			default:
				throw new InitializationException("addFileNameColumn can only have values: none, name, path.");
			}
			desc.setEncoding(super.getEncoding());
			desc.setUser(getUser());
			desc.setPassword(getPassword());
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		try (IFileConnection c = this) {
			if (selector.equals("columns")) {
				Row firstRow = c.getProcessor(null, null, true, true, 1).getOutputDescription();
				return initProcessor(new ColumnNameProcessor(firstRow, "Column"), Facets.OUTPUT);
			} else {
				throw new ComponentRuntimeException("Invalid value " + selector + " for Property 'selector'.");
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get columns of connection " + getName() + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		MetadataCriteria[] crit = new MetadataCriteria[1];
		crit[0] = new MetadataCriteria("columns");
		return crit;
	}

	@Override
	public IProcessor getProcessor(IAliasMap map, int size, long timeout) throws ComponentRuntimeException {
		return getFileProcessor(map, size);
	}

	@Override
	protected String getRelationalMode() {
		return JDBCModes.Embedded.toString();
	}

	@Override
	public CSVDataDescriptor getFileConnectionDescriptor() {
		return desc;
	}

	@Override
	public boolean exists() throws ComponentRuntimeException {
		return location.exists(fileName, desc.getSslMode(), desc.getUser(), desc.getPassword());
	}

	@Override
	public boolean delete() throws ComponentRuntimeException {
		return FileLocation.FILESYSTEM.equals(desc.getLocation()) && FileUtil.delete(fileName);
	}

	@Override
	public IFileLocation getLocation() {
		return location;
	}

	@Override
	public boolean isWriteable() {
		return location.isWriteable();
	}

	@Override
	public void close() {
		super.close();
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

}
