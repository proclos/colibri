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

package com.proclos.etl.core.persistence;

import com.proclos.etl.core.util.Errors;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.extract.IRelationalExtract;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.generic.PersistenceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.SQLUtil;

/**
 * Datastores provide a permanent relational storage for data, which is intended for further use e.g. for Drillthrough operations on cubes. They provide means for synchronization
 * with external data back-ends (such as OLAP-Cubes), when they are manipulated by the ETL-Server. Additionally the output from arbitrary {@link com.proclos.etl.core.source.ISource
 * datasources} may be persisted in Datastores for later data retrieval.
 * 
 * @author Christian Schwarzinger
 *
 */

public abstract class Datastore implements IStore {

	private class DatastoreProcessor extends Processor {

		private IProcessor sourceProcessor;
		private IRelationalConnection connection;

		public DatastoreProcessor(IProcessor sourceProcessor, IRelationalConnection connection) {
			this.sourceProcessor = sourceProcessor;
			this.connection = connection;
			setSourceProcessor(sourceProcessor);
			sourceProcessor.setFacet(Facets.HIDDEN);
		}

		public String getLogDisplayType() {
			return (getOwner() == null || getOwner() instanceof IConnection) ? "datastore" : super.getLogDisplayType();
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			return sourceProcessor.next() != null;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return sourceProcessor.current();
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			// nothing to do here
		}

		public String getName() {
			return Locator.parse(getLocator()).getName();
		}

		@Override
		protected void cleanUp() {
			connection.close();
		}

	}

	private static final Logger log = LogManager.getLogger(Datastore.class);
	private static final String tablealias = "s";
	/*
	 * private static enum BackendType { HBM, GEN, NONE }
	 */

	public static enum ConnectorTypes {
		TEMPORARY, PERSISTED_INTERN, PERSISTED_EXTERN, DIRECT
	}

	protected String queryTable;
	private PersistorDefinition definition;
	private ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
	private IStoreBackend backend = null;
	private String identifierQuote = null;
	private boolean isWriteable = false;
	private IPersistence persistence;

	public Datastore() {
	}

	protected Datastore(PersistorDefinition definition) throws ComponentRuntimeException {
		setDefinition(definition);
	}

	protected ConfigManager getConfigManager() throws ConfigurationException {
		return definition != null ? definition.getConfigManager() : ConfigManager.getInstance();
	}

	/**
	 * Initializes this Datastore by its Definition object. A Datastore can only set writable, when provided with such a definition object.
	 * 
	 * @param definition the Datastore definition object.
	 */
	public void setDefinition(PersistorDefinition definition) {
		try { // lock this Datastore when setting a definition
			lock.writeLock().lock();
			this.definition = definition;
			this.queryTable = null; // this have to be build again since the context changed
		} finally {
			lock.writeLock().unlock();
		}
	}

	public String getConnector() {
		if (definition != null) {
			return definition.getDirectSource() != null ? definition.getDirectSource().getLocator().toString()
					: definition.getConnection().getLocator().toString();
		}
		return null;
	}

	public String getLocator() {
		return getLocatorObject() != null ? getLocatorObject().toString() : null;
	}

	public String getSchemaName() {
		return definition != null ? definition.getLocator().getPersistentSchema() : null;
	}

	public String getTableName() {
		return definition != null ? definition.getLocator().getPersistentTable() : null;
	}

	protected boolean isInternalConnection() {
		ConnectorTypes type = getConnectorType();
		return definition != null ? !(type.equals(ConnectorTypes.PERSISTED_EXTERN) || type.equals(ConnectorTypes.DIRECT)) : true;
	}

	protected Boolean isPlain() {
		return definition != null ? definition.isPlain() : true;
	}

	/**
	 * gets the PersistorDefintion of this Datastore.
	 * 
	 * @return the PersistorDefinition
	 * @throws ComponentRuntimeException, if no definition is set.
	 */
	public PersistorDefinition getDefinition() throws ComponentRuntimeException {
		if (definition == null)
			throw new ComponentRuntimeException("Datastore is not writeable since no PersistorDefinition is provided.");
		return definition;
	}

	public boolean hasDefinition() {
		return definition != null;
	}

	@SuppressWarnings("resource")
	protected IRelationalConnection getConnectionObject() throws ComponentRuntimeException {
		try {
			if (getConnector() == null) { // no connector was ever set.
				throw new ComponentRuntimeException("Datastore does not exist.");
			}
			if (!getConnector().isEmpty() && !isInternalConnection()) { // project connection
				IComponent component = getConfigManager().getComponent(Locator.parse(getConnector()), IContext.defaultName);
				if (component instanceof IRelationalExtract)
					component = ((IRelationalExtract) component).getConnection();
				if (component instanceof IRelationalConnection) {
					IRelationalConnection global = (IRelationalConnection) component;
					ConnectionManager m = new ConnectionManager();
					m.setLocator(global.getLocator().clone().reduce(), global.getContext());
					IRelationalConnection temporary = (IRelationalConnection) m.add(global.getConfigurator().getXML());
					temporary.keep(false); // do not keep open, we want to manually close after usage
					return temporary;
				} else
					throw new ComponentRuntimeException(
							"Connector " + component.getName() + " in Datastore " + getLocator().toString() + " is not a relational connection.");
			} else { // use temporary instance of internal connection since h2 does not support multiple connections on same thread; do NOT set connectionObject
				IRelationalConnection connection;
				switch (getConnectorType()) {
				case PERSISTED_INTERN:
					connection = InternalConnectionManager.getInstance().getDrillthroughConnectionInstance();
					break;
				case TEMPORARY:
					connection = InternalConnectionManager.getInstance().getGlobalConnectionInstance(getDefinition().getConnection());
					break;
				default:
					throw new ComponentRuntimeException("Unable to find connection for connector: " + getConnector());
				}
				connection.keep(false);
				return connection;
			}
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		} catch (CreationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	private List<String> adaptColumnNames(String[] names, IRelationalConnection connection) throws ComponentRuntimeException {

		if (getConnectorType().equals(ConnectorTypes.DIRECT)) {
			IRelationalExtract directDrillthroughExtract = null;
			;
			try {
				directDrillthroughExtract = (IRelationalExtract) getConfigManager().getComponent(Locator.parse(getConnector()), IContext.defaultName);
			} catch (ConfigurationException e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
			IAliasMap map = directDrillthroughExtract.getAliasMap();
			if (!map.isEmpty()) {
				// Rename filter name to column if it differs only in upper/lower case
				Set<String> origins = map.getAliasesOrigin();
				for (int i = 0; i < names.length; i++) {
					boolean found = false;
					for (String key : map.getAliases()) {
						if (map.getElement(key).getName().equalsIgnoreCase(names[i])) {
							names[i] = map.getElement(key).getOrigin();
							found = true;
							break;
						}
					}
					if (!found) {
						for (String origin : origins) {
							if (origin.equalsIgnoreCase(names[i])) {
								names[i] = origin;
								found = true;
								break;
							}
						}
					}
					if (!found)
						throw new ComponentRuntimeException("Column " + names[i] + " not found in Relational Extract " + Locator.parse(getConnector()).getName());
				}
				return null;
			} else {
				log.info(
						"Drillthrough query performance can be increased by using an AliasMap in RelationalExtract " + Locator.parse(getConnector()).getName());
			}
		}
		// For Persisted Drillthrough and Direct Drillthrough without Alias Map
		// gets select names (all but internal key)
		Row selects = connection.getProcessor("select " + tablealias + ".* from " + getQueryTable(), true, 1).current();
		connection.close();

		// Rename filter name to column if it differs only in upper/lower case
		List<String> columnNames = selects.getColumnNames();
		for (int i = 0; i < names.length; i++) {
			if (!selects.containsColumn(names[i])) {
				for (String columnName : columnNames) {
					if (names[i].equalsIgnoreCase(columnName)) {
						log.debug("Column name " + names[i] + " changed to " + columnName + " for request on table " + getQueryTable());
						names[i] = columnName;
						continue;
					}
				}
			}
		}
		if (columnNames.get(0).equals(NamingUtil.internalKeyName()))
			return columnNames.subList(1, columnNames.size());
		else
			return columnNames;
	}

	/**
	 * gets the Locator of this Datastore. From the serialized from the Locator object is built via {@link #getLocator()}, {@link #getContext()}, {@link #getSchemaName()}
	 * 
	 * @return the locator object.
	 */
	protected Locator getLocatorObject() {
		return definition != null ? definition.getLocator() : null;
	}

	public String getPersistentName() {
		String quote = "";
		try {
			quote = getQuote();
		} catch (Exception e) {
			// no quote character: the name unquoted
		}
		;
		return getLocatorObject().getPersistentName(quote);
	}

	public IProcessor getProcessor(int lines) throws ComponentRuntimeException {
		String query = null;
		if (definition != null && definition.getInnerQuery() != null) {
			query = "select " + tablealias + ".* from (" + definition.getInnerQuery() + ") " + tablealias;
		} else {
			query = "select * from " + getQueryTable();
		}
		return getProcessor(query, lines);
	}

	/**
	 * gets a Processor on this Datastore, which conforms to the given query
	 * 
	 * @param query the query. the table name used in any from clauses has to be the value specified by {@link NamingUtil#internalDatastoreName()} and will be substituted by the
	 *              correct value for this datastore.
	 * @param lines the number of lines to return
	 * @return the processor holding the data
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getProcessor(String query, int lines) throws ComponentRuntimeException {
		IRelationalConnection connection = null;
		try {
			if (this.isWriteable())
				log.debug("trying to lock " + getDefinition().getLocator().getName());
			lock.readLock().lock();
			if (discarded) { // this reader waited for the write
				throw new ComponentRuntimeException("The cache of " + getLocator() + " is not complete, its source could not be read to the end.");
			}
			if (this.isWriteable())
				log.debug("locked " + getDefinition().getLocator().getName());
			log.debug("Execute SQL-Query: " + query);
			connection = getConnectionObject();
			IProcessor result = connection.getProcessor(query, false, lines);
			if (result != null) {
				log.debug("got processor " + result.getName() + " " + getQueryTable());
				return connection.initProcessor(new DatastoreProcessor(result, connection), Facets.CONNECTION);
			} else
				throw new ComponentRuntimeException("Query is not valid for datastore " + getLocator() + ": " + query);
		} catch (Exception e) {
			if (connection != null) {
				connection.close();
			}
			throw new ComponentRuntimeException(e);
		} finally {
			log.debug("Unlocking schema:" + getSchemaName());
			lock.readLock().unlock();
		}
	}

	private String[] getNamesFromRow(IRelationalConnection connection) throws ComponentRuntimeException {
		// get names from datastore
		Row row = getDataColumns(connection);
		String[] names = new String[row.size()];
		// coordinates
		for (int i = 0; i < names.length - 1; i++) {
			names[i] = row.getColumn(i).getName();
		}
		// value -- info nodes are between coordinates and values and thus are ignored.
		names[names.length - 1] = row.getColumn(row.size() - 1).getName();
		return names;
	}

	/**
	 * gets a Processor on this Datastore delivering all (non-internal) columns and rows complying to equality criteria. Each given column name must have a value given for an exact
	 * match.
	 * 
	 * @param names   the names of the columns to apply the equality criteria.
	 * @param values  the values of the equality criteria.
	 * @param lengths the number of values for each dimension in values array.
	 * @param lines   the maximum number of lines to return
	 * @return the Processor holding the data.
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getFilteredProcessor(String[] names, String[] values, int[] lengths, int lines) throws ComponentRuntimeException {
		log.info("Reading datastore " + getLocator() + " of type " + getConnectorType()
				+ (getConnector().equals("Drillthrough") ? "" : " with Connector: " + getConnector())
				+ (getSchemaName() == null ? "" : " Schema: " + getSchemaName()) + (getTableName() == null ? "" : " Table: " + getTableName()));
		String query = null;
		try (IRelationalConnection connectionObject = getConnectionObject();) {
			// get names from row, if not specified.
			if (names == null)
				names = getNamesFromRow(connectionObject);
			if (values == null)
				values = new String[] {};

			List<String> selects = adaptColumnNames(names, connectionObject);

			List<Integer> len = new ArrayList<Integer>();
			String lengthMessage = "Number of values requested:";
			for (int l : lengths) {
				len.add(l);
				lengthMessage = lengthMessage.concat(" " + l);
			}
			log.info(lengthMessage);

			List<String> prefixSelects = new ArrayList<String>();
			if (getConnectorType().equals(ConnectorTypes.DIRECT)) {
				prefixSelects.add("*");
			} else {
				prefixSelects = SQLUtil.prefixNames(selects, tablealias, getQuote());
			}

			List<String> prefixNames = SQLUtil.prefixNames(Arrays.asList(names), tablealias, getQuote());
			query = SQLUtil.buildQuery(getQueryTable(), SQLUtil.enumNames(prefixSelects),
					SQLUtil.getWhereCondition(prefixNames, SQLUtil.quoteValues(Arrays.asList(values)), len, connectionObject.getMaxInStatement()), "", "");
		}
		return getProcessor(query, lines);
	}

	public String getQueryTable() throws ComponentRuntimeException {
		try {
			if (queryTable == null) { // try to build from persistent properties
				if (!getConnector().isEmpty() && !isInternalConnection()) { // project connection
					IComponent component = getConfigManager().getComponent(Locator.parse(getConnector()), IContext.defaultName);
					if (component instanceof IRelationalExtract) {
						String sqlquery = ((IRelationalExtract) component).getSQLQuery().trim();
						if (sqlquery.endsWith(";"))
							sqlquery = sqlquery.substring(0, sqlquery.length() - 1);
						// starting with "(" will be used in API as a check to know when direct drillthrough is used
						queryTable = "( " + sqlquery + " )" + " " + tablealias;
					} else if (component instanceof IRelationalConnection) {
						queryTable = getLocatorObject().getPersistentName(getQuote()) + " " + tablealias;
					} else
						throw new ComponentRuntimeException("Connector " + component.getName() + " in Datastore " + getLocator() + " is not a relational connection.");
				} else {
					queryTable = getLocatorObject().getPersistentName(getQuote()) + " " + tablealias;
				}

			}
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
		return queryTable;
	}

	/**
	 * gets all externally filled data columns. Omits all internally created columns such as the primary auto-generated key.
	 * 
	 * @return the Row containing the data columns
	 * @throws ComponentRuntimeException
	 */
	public Row getDataColumns(IRelationalConnection connection) throws ComponentRuntimeException {
		Row result = connection.getProcessor("select " + tablealias + ".* from " + getQueryTable(), true, 1).current();
		result.removeColumn(NamingUtil.internalKeyName());
		return result;
	}

	public String escapeName(String name) throws ComponentRuntimeException {
		String result = SQLUtil.quoteName(name, getQuote());
		return result;
	}

	private String getQuote() throws ComponentRuntimeException {
		if (identifierQuote == null) {
			try (IRelationalConnection connection = getConnectionObject()) {
				identifierQuote = connection.getIdentifierQuote();
				if (identifierQuote == null) {
					identifierQuote = "";
				}
			}
		}
		return identifierQuote;
	}

	/**
	 * sets this Datastore writeable. Needs {@link #setDefinition(PersistorDefinition)} to be set.
	 * 
	 * @throws ComponentRuntimeException
	 */
	public void setWriteable() throws ComponentRuntimeException {
		try {
			log.debug("Entering datastore setWriteable " + getLocator());
			lock.writeLock().lock(); // lock datastore until commit
			PersistorDefinition definition = getDefinition();
			backend = PersistenceSelection.select(definition);
			discarded = false;
			isWriteable = true;
		} catch (Exception e) {
			lock.writeLock().unlock();
			throw new ComponentRuntimeException(e);
		} finally {
			log.debug("Leafing datastore setWriteable " + getLocator());
		}
	}

	/**
	 * Ends a write that won't happen, e.g. because the store couldn't be registered after {@link #setWriteable()}: closes the
	 * backend (a streaming backend ends its COPY without rows, which is rolled back) and releases the write lock, so no
	 * connection is left waiting for data and holding the table.
	 */
	public void abortWrite() {
		try {
			if (backend != null) {
				backend.close();
			}
		} catch (Exception e) {
			log.warn("Cannot close the aborted write of " + getLocator() + ": " + Errors.describe(e), Errors.internal(e));
		} finally {
			isWriteable = false;
			backend = null;
			if (definition != null) {
				definition.clearInput();
			}
			while (lock.isWriteLockedByCurrentThread()) {
				lock.writeLock().unlock();
			}
		}
	}

	public void write() throws ComponentRuntimeException {
		if (backend != null)
			backend.write();
		else
			throw new ComponentRuntimeException("Datastore not initialized for writing.");
	}

	private volatile String failure;
	private volatile boolean discarded = false;

	@Override
	public boolean isDiscarded() {
		return discarded;
	}

	private boolean isCache() {
		return isTransientStore() && Modes.TEMPORARY.equals(definition.getMode());
	}

	/** Takes a cache that lacks rows out of use, before the write lock is released: the next reader reads the source again. */
	private void discard() {
		discarded = true;
		log.info("The cache of " + getLocator() + " is discarded, as it doesn't hold all rows.");
		try {
			backend.getPersistence().dropTable(definition.getLocator());
		} catch (Exception e) {
			log.warn("Cannot drop the incomplete cache of " + getLocator() + ": " + Errors.describe(e), Errors.internal(e));
		}
		try {
			DatastoreManager.getInstance().remove(this);
		} catch (Exception e) {
			log.warn("Cannot remove the incomplete cache of " + getLocator() + ": " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public String getFailure() {
		return failure;
	}

	public void commit() throws ComponentRuntimeException {
		commit(true);
	}

	@Override
	public void commit(boolean complete) throws ComponentRuntimeException {
		if (backend != null) {
			boolean committed = false;
			try {
				if (definition != null) {
					definition.setComplete(complete);
				}
				backend.commit();
				committed = true;
			} finally { // unlock datastore
				failure = backend.getFailure();
				if (isCache() && !(complete && committed && failure == null)) {
					discard();
				}
				isWriteable = false;
				if (definition != null) { // unlink processor input -> garbage collection optimization
					definition.clearInput();
				}
				try {
					lock.writeLock().unlock();
				} catch (IllegalMonitorStateException e) {
					throw new ComponentRuntimeException("Trying to commit Datastore without locking it before.", e);
				}
			}
		} else
			throw new ComponentRuntimeException("Trying to commit Datastore which is not initialized for writing.");

		// TEST CODE TO BE REMOVED

	}

	@Override
	public long getCurrentRowCount() throws ComponentRuntimeException {
		try (IRelationalConnection connection = getConnectionObject();) {
			Row result = connection.getProcessor("select count(*) from " + getQueryTable(), true, 1).next(); // current() has no values yet
			return Long.parseLong(result.getColumn(0).getValueAsString());
		}
	}

	protected boolean isTransientStore() {
		return definition != null ? definition.isTransientStore() : false;
	}

	@Override
	public void close() throws ComponentRuntimeException {
		try { // lock this Datastore when closing
			lock.writeLock().lock();
			if (isCache() && !discarded) { // its key may belong to a newer one
				DatastoreManager.getInstance().remove(this);
			}
			if (backend != null) {
				backend.close();
			}
			if (definition != null) { // unlink processor input -> garbage collection optimization
				definition.clearInput();
			}
		} finally {
			queryTable = null;
			isWriteable = false;
			backend = null;
			persistence = null;
			lock.writeLock().unlock();
		}
	}

	public ConnectorTypes getConnectorType() {
		String connector = getConnector();
		if (connector.equals(InternalConnectionManager.temporaryConnection))
			return ConnectorTypes.TEMPORARY;
		if (connector.equals(InternalConnectionManager.drillthroughConnection))
			return ConnectorTypes.PERSISTED_INTERN;
		Locator loc = Locator.parse(connector);
		if (loc == null)
			return null;
		if (loc.getManager().equals("connections"))
			return ConnectorTypes.PERSISTED_EXTERN;
		if (loc.getManager().equals("extracts"))
			return ConnectorTypes.DIRECT;
		return null;
	}

	public void populate(IProcessor processor) throws ComponentRuntimeException {
		if (backend != null)
			backend.populate(processor);
	}

	public String getKey() {
		return definition != null ? definition.getId() : getLocator();
	}

	public boolean isWriteable() {
		return isWriteable;
	}

	public synchronized IPersistence getPersistence() throws ComponentRuntimeException {
		if (persistence == null) {
			if (backend == null) {
				persistence = PersistenceManager.getPersistence(getDefinition().getConnection());
				persistence.setPlainNames(getDefinition().isPlain());
				persistence.setBulkSize(getDefinition().getBulkSize());
				persistence.setLogging(getDefinition().isLogging());
			} else {
				persistence = backend.getPersistence();
			}
		}
		return persistence;
	}

	public void dropData() throws ComponentRuntimeException {
		if (Boolean.TRUE.equals(getDistributed())) {
			return; // it passes requests on to other stores and has no table of its own
		}
		try (IRelationalConnection connectionObject = getConnectionObject()) {
			connectionObject.open().createStatement().execute("drop table " + getLocatorObject().getPersistentName());
			connectionObject.commit();
		} catch (SQLException e) {
			throw new ComponentRuntimeException(e);
		}
	}
}