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

package com.proclos.etl.core.source;

import com.proclos.etl.core.util.Errors;

import java.io.StringWriter;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.execution.DataChannel;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.filter.DataFilter;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.etl.core.source.processor.FilterProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.RecodingProcessor;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.writer.CSVWriter;
import com.proclos.etl.core.writer.IWriter;
import com.proclos.etl.core.writer.LimitedStringWriter;
import com.proclos.etl.core.writer.XMLWriter;

/**
 * Abstract Base Class for DataSources. Implements base caching and execution logic. All concrete sources should inherit from this class.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class TableSource extends Component implements ISource {

	private DataFilter dataFilter;

	private IAliasMap aliasMap;
	private static final Logger log = LogManager.getLogger(TableSource.class);
	protected boolean notifyRetrieval = true;
	private IConnection connection;
	private Views format;
	private String query;
	// Maximum lines for Data Preview. toDo: constant in config
	/** The most characters of a result that is kept in memory as text; a larger one fails. Not final for its test. */
	static int maxInlineChars = 256 * 1024 * 1024;
	/** How long a stopped or failed stream offers its end to a reader that may be gone. */
	private static final long STREAM_END_MILLIS = 5_000;
	private CacheTypes cacheType;
	private IStore cacheStore;

	private class CachedProcessor extends Processor {

		private IProcessor cachedResult;
		private int size;

		public CachedProcessor(IProcessor sourceProcessor, int size) {
			if (sourceProcessor != null)
				setSourceProcessor(sourceProcessor); // else setSourceProcessor(cachedResult);
			this.size = size;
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
			cachedResult = getCachedProcessor(size);
		}

		/**
		 * gets a processor on the cached data of this source
		 * 
		 * @param query
		 *            the query to execute
		 * @param size
		 *            the sample size
		 * @return the processor for the cached data.
		 * @throws ComponentRuntimeException
		 */
		private IProcessor getCachedProcessor(int size) throws ComponentRuntimeException {
			if (isExecutable()) {
				log.debug(getName() + ": Starting querying cached data via query: " + query);
				IStore store = getStore();
				if (store == null) { // another reader wrote it and broke off
					throw new ComponentRuntimeException("There is no complete cache of source " + getName() + ".");
				}
				IProcessor result = store.getProcessor(size);
				result.current().setAliases(getAliasMap());
				log.debug(getName() + ": Finished querying cached data.");
				return result;
			}
			throw new ComponentRuntimeException("Execution of source " + getName() + " was aborted due to errors.");
		}

		@Override
		protected void cleanUp() {
			if (cachedResult != null) {
				cachedResult.close();
				cachedResult = null;
			}
		}

	}

	public TableSourceConfigurator getConfigurator() {
		return (TableSourceConfigurator) super.getConfigurator();
	}

	public Views getFormat() {
		return format;
	}

	protected String getQueryInternal() throws ComponentRuntimeException {
		// to be overritten by subclasses
		return null;
	}

	protected int getSampleSize() throws ComponentRuntimeException {
		int sample;
		try {
			sample = Integer.parseInt(getParameter("sample", "0"));
		} catch (Exception e) {
			throw new ComponentRuntimeException("Parameter sample of source " + getName() + " needs to be numeric.", e);
		}
		if (sample <= 0)
			return sample;
		else
			return sample + getSampleOffset();
	}

	protected int getSampleOffset() throws ComponentRuntimeException {
		try {
			return Integer.parseInt(getParameter("offset", "0"));
		} catch (Exception e) {
			throw new ComponentRuntimeException("Parameter offset of source " + getName() + " needs to be numeric.", e);
		}
	}

	protected void setQuerySource(String query) {
		this.query = query;
	}

	protected String getQuerySource() throws ComponentRuntimeException {
		return query;
	}

	public IAliasMap getAliasMap() {
		return aliasMap;
	}

	public void setAliasMap(IAliasMap map) {
		if (map != null)
			aliasMap = map;
	}

	/**
	 * gets a processor for the source data of this source.
	 * 
	 * @param size
	 *            the size of the data sample
	 * @return the processor for the source data.
	 * @throws ComponentRuntimeException
	 */
	protected abstract IProcessor getSourceProcessor(int size) throws ComponentRuntimeException;

	/**
	 * caches the data of a given processor in the internal cache
	 * 
	 * @param processor
	 *            the processor of the data to cache
	 * @throws ComponentRuntimeException
	 */
	protected void cache(IProcessor processor) throws ComponentRuntimeException {
		if (processor != null) {
			Tuple<IStore, Boolean> storeStatus = null;
			String signature = getPersistentSignature(isCachingExplicit(), log);
			log.info("Caching source " + getName() + " on disk.");
			PersistorDefinition d = new PersistorDefinition(getLocator(), getInternalConnection(getLocator()), signature, getQueryInternal());
			d.setConfigManager(getContext().getConfigManager());
			storeStatus = processor.addPersistor(d);
			if (storeStatus.getSecond()) {
				storeStatus.getFirst().populate(processor);
				cacheStore = storeStatus.getFirst().isDiscarded() ? null : storeStatus.getFirst();
			} else {
				log.warn("Another process is writing into the persistence for source " + getName() + ". Waiting for reuse of his data.");
			}
		} else
			throw new ComponentRuntimeException("Internal processor to cache is null.");
	}

	public CacheTypes getCacheType() {
		return cacheType;
	}

	public boolean isCached() {
		return !getCacheType().equals(CacheTypes.none);
	}

	public void setCaching(CacheTypes cacheType) {
		if (isCached() && !getCacheType().equals(cacheType)) {
			log.warn("Source " + getName() + " already has " + getCacheType().toString() + " persistence but now is set to " + cacheType.toString());
		}
		this.cacheType = cacheType;
	}

	private IProcessor getInputProcessor(int size) throws ComponentRuntimeException {
		IProcessor processor = getSourceProcessor(size);
		if (Recoder.needsRecoding(getEncoding(), Recoder.internalCoding)) {
			processor = initProcessor(new RecodingProcessor(processor, getEncoding(), Recoder.internalCoding), IProcessor.Facets.HIDDEN);
		}
		return processor;
	}

	public synchronized IProcessor getProcessor(int size) throws ComponentRuntimeException {
		if (isExecutable()) {
			if (notifyRetrieval)
				log.info("Data retrieval from " + getLocator().getType() + " " + getName());
			else
				log.debug("Data retrieval from " + getLocator().getType() + " " + getName());
			IProcessor processor = null;
			IProcessor sourceProcessor = null;
			if (isCached()) {
				if (getStore() == null) {
					sourceProcessor = getInputProcessor(size);
					if (getStore() == null) { // appropriate store might have been added by source processor
						cache(sourceProcessor);
					} else {
						log.info("Reusing cache from source " + getName());
					}
				} else {
					log.info("Reusing cache from source " + getName());
				}
				processor = initProcessor(new CachedProcessor(sourceProcessor, size), Facets.OUTPUT);
			} else {
				if (getStore() != null) {
					log.info("Reusing cache from source " + getName());
					processor = initProcessor(new CachedProcessor(sourceProcessor, size), Facets.OUTPUT);
				} else {
					processor = getInputProcessor(size);
				}
			}
			log.debug("Finishing data retrieval from " + getLocator().getType() + " " + getName());
			return processor;
		}
		return null;
	}

	public IProcessor getProcessor() throws ComponentRuntimeException {
		return getProcessor(getSampleSize());
	}

	public IConnection getConnection() throws ComponentRuntimeException {
		return connection;
	}

	public boolean hasConnection() {
		return connection != null;
	}

	protected String getEncoding() {
		if (hasConnection())
			try {
				return getConnection().getEncoding();
			} catch (ComponentRuntimeException e) {
				log.debug("No encoding from the connection of source " + getName() + ": " + Errors.describe(e));
			}
		return null;
	}

	/**
	 * the row filter given with the data request (parameter {@link DataFilter#PARAMETER}), null if there is none
	 */
	protected DataFilter getDataFilter() throws ComponentRuntimeException {
		if (dataFilter == null) {
			try {
				String definition = getParameter(DataFilter.PARAMETER, null);
				if (definition != null && !definition.isBlank()) {
					dataFilter = new DataFilter(definition);
				}
			} catch (ConfigurationException e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
		}
		return dataFilter;
	}

	private boolean isCountRequested() {
		try {
			return Boolean.parseBoolean(getParameter(DataFilter.COUNT_PARAMETER, "false"));
		} catch (Exception e) {
			return false;
		}
	}

	/**
	 * The rows of a data request. Without filter the source delivers the sample, as far as it can limit it itself.
	 * With a filter the sample is counted on the rows the filter accepts.
	 *
	 * @param all all rows the filter accepts, whatever sample and offset are
	 */
	private IProcessor getExecutionProcessor(boolean all) throws ComponentRuntimeException {
		DataFilter filter = getDataFilter();
		IProcessor processor;
		if (filter == null) {
			processor = all ? getProcessor(0) : getProcessor();
		} else {
			processor = getProcessor(0);
			try {
				RowFilter rowFilter = filter.toRowFilter();
				for (String column : rowFilter.getConditions().getFieldNames()) { // not ignored, as in a transform: the result would be wrong
					if (processor.current().getColumn(column) == null) {
						processor.close();
						throw new ComponentRuntimeException("Filter column " + column + " does not exist in " + getLocator().getType() + " " + getName());
					}
				}
				processor = initProcessor(new FilterProcessor(processor, rowFilter, null), Facets.HIDDEN);
			} catch (ConfigurationException e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
			if (!all && getSampleSize() > 0) {
				processor.setLastRow(getSampleSize());
			}
		}
		if (!all && getSampleOffset() != 0) {
			processor.setFirstRow(processor.getFirstRow() + getSampleOffset());
		}
		getContext().getState().setMetadata(processor.current());
		return processor;
	}

	private IProcessor getExecutionProcessor() throws ComponentRuntimeException {
		return getExecutionProcessor(false);
	}

	public void execute() {
		log.info("Starting source execution: " + getName());
		if (getContext().getState() != null) {
			try {
				DataTargets dataTarget = getContext().getState().getDataTarget();
				if (isCountRequested()) { // the number of rows instead of the rows
					long count = 0;
					try (IProcessor p = getExecutionProcessor(true)) {
						for (Row row = p.next(); row != null; row = p.next()) {
							count++;
						}
					}
					getContext().getState().setData(String.valueOf(count));
					log.info("Finished counting the rows of source " + getName() + ": " + count);
					return;
				}
				switch (dataTarget) {
					case CSV_PERSISTENCE: {// create temporary persistent data store, which may be queried later on
						setCaching(CacheTypes.disk);
						getExecutionProcessor().run();
						getContext().getState().setData(getStore().getKey());
						break;
					}
					case XML_STDOUT:
					case CSV_STDOUT: {// simply write to stdout. Useful only for standalone use (non server)
						IWriter writer = getCorrespondingWriter(dataTarget, null);
						writer.write(getExecutionProcessor());
						break;
					}
					case STREAM: {
						DataChannel channel = getContext().getState().getDataChannel();
						boolean templateSent = false;
						String failure = null;
						try (IProcessor p = getExecutionProcessor()) {
							Row row = p.next();
							channel.setTemplate(row != null ? row.clone() : null);
							templateSent = true;
							while (row != null) {
								channel.put(row.getColumns().stream().map(c -> c.getValue()).collect(Collectors.toList()));
								row = p.next();
							}
						} catch (Exception e) {
							failure = "Failed to stream data from source " + getName() + ": " + Errors.describe(e);
							log.error(failure, Errors.internal(e));
							// here, not through the log export: that counts the error for the execution the log belongs to,
							// for a run of a streaming TableLoop its master, and the run that broke off ended as completed
							// (stage 2026-12-23, Live)
							getContext().getState().fail(failure);
						} finally {
							if (getContext().getState().isExecutable()) { // the regular end: the reader takes it
								if (!templateSent) { // the reader waits for it first
									channel.setTemplate(null);
								}
								channel.put(null); // signal end of stream
							} else { // stopped or failed: the reader may be gone, so the end doesn't wait for good
								if (!templateSent) {
									channel.offerTemplate(null, STREAM_END_MILLIS);
								}
								if (!channel.offerEnd(failure, STREAM_END_MILLIS)) { // with a failure, rows are missing: the reader fails too
									log.info("Nobody took the end of the stream of source " + getName() + ": its reader is gone.");
								}
							}
						}
						break;
					}
					default: {// write inline to state. Be careful for data size
						StringWriter buffer = new LimitedStringWriter(maxInlineChars);
						IWriter writer = getCorrespondingWriter(dataTarget, buffer);
						writer.write(getExecutionProcessor());
						getContext().getState().setData(buffer.toString());
					}
				}
				log.info("Finished retrieving of source " + getName() + ".");
			} catch (Exception e) {
				log.error("Failed to retrieve data from source " + getName() + " : " + Errors.describe(e), e);
				// a data request does not keep its log: the requester gets the reason with the state
				getContext().getState().fail("Failed to retrieve data from source " + getName() + ": " + Errors.describe(e)); // as for a stream: this execution's own state, whoever its log counts for
			}
		}
	}

	/**
	 * @param dataTarget
	 * @param writer
	 * @return
	 * @throws Exception
	 */
	private IWriter getCorrespondingWriter(DataTargets dataTarget, StringWriter buffer) throws Exception {
		IWriter writer = null;
		switch (dataTarget) {
			case CSV_STDOUT:
			case CSV_INLINE: {
				if (buffer != null)
					writer = new CSVWriter(buffer);
				else
					writer = new CSVWriter(System.out);
				break;
			}
			case XML_STDOUT:
			case XML_INLINE: {
				if (buffer != null)
					writer = new XMLWriter(buffer, Recoder.internalCoding);
				else
					writer = new XMLWriter(System.out, Recoder.internalCoding);
				break;
			}
			default:
				throw new Exception("Writer can not be issued with DataTarget: " + dataTarget);
		}
		return writer;
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		IProcessor processor = getProcessor(10);
		processor.setLastRow(10);
		StringWriter buffer = new StringWriter();
		CSVWriter writer = new CSVWriter(buffer);
		writer.write(processor);
		if (getContext().getState() != null)
			getContext().getState().setData(buffer.toString());
	}

	public void invalidate() {
		cacheStore = null;
	}

	public boolean isCachingExplicit() {
		return !CacheTypes.none.equals(getConfigurator().getCacheType());
	}

	public IStore getStore() {
		try {
			return cacheStore != null ? cacheStore : DatastoreManager.getInstance().get(getPersistentSignature(isCachingExplicit(), log));
		} catch (ComponentRuntimeException e) {
			return null;
		}
	}

	public void injectExternalStore(IStore externalStore) {
		this.cacheStore = externalStore;
	}

	public boolean hasOwnStore() {
		return cacheStore != null;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (getQueryInternal() == null) { // no change in layout
			IProcessor p = getSourceProcessor(1);
			return p.getOutputDescription();
		}
		return getProcessor(1).getOutputDescription();
	}

	public void init() throws InitializationException {
		try {
			super.init();
			setAliasMap(getConfigurator().getAliasMap());
			connection = getConfigurator().getConnection();
			if (connection != null) {
				ConnectionManager manager = new ConnectionManager();
				manager.add(connection);
				addManager(manager);
			}
			format = getConfigurator().getFormat();
			query = getConfigurator().getQuery();
			cacheType = getConfigurator().getCacheType();
			getSampleSize();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	protected CacheTypes getDefaultCacheType() {
		String setting = Settings.getInstance().getStorage();
		try {
			return CacheTypes.valueOf(setting);
		} catch (Exception e) {
			return CacheTypes.disk;
		}
	}

}