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

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.ExternalJdbcDrivers;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.TableProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.NamingUtil;

public class RelationalConnection extends Connection implements IRelationalConnection {

	public enum MetadataSelectors {
		catalog, schema, table, column, procedure, procedureParameter, primaryKey, foreignKey
	}

	public enum MetadataFilters {
		catalogPattern, schemaPattern, tablePattern, tableTypes, columnPattern, procedurePattern
	}

	public enum JDBCModes {
		Embedded, Server, Memory
	}

	protected java.sql.Connection connection;
	private String quoteString = null;
	private boolean readOnlySession = false;
	private static final Logger log = LogManager.getLogger(RelationalConnection.class);

	@Override
	public String getDatabase() {
		return super.getDatabase();
	}

	protected String getConnectionString(String parameter) {
		String connectionString = getProtocol();
		if (getHost() != null) {
			connectionString += "//" + getHost();
		}
		if (getPort() != null) {
			connectionString += ":" + getPort();
		}
		if (getHost() != null) {
			connectionString += "/";
		}
		if (getDatabase() != null) {
			connectionString += getDatabase();
		}
		if (parameter.length() > 0) {
			connectionString += ";" + parameter;
		}
		return connectionString;
	}

	private String getConnectionString() {
		// is connection URL set explicitly?
		if (getURL() == null) {
			Properties properties = getConnectionParameters();
			Iterator<Object> i = properties.keySet().iterator();
			StringBuffer p = new StringBuffer();
			while (i.hasNext()) {
				String n = (String) i.next();
				String v = properties.getProperty(n);
				if (!n.startsWith(NamingUtil.internalPrefix())) {
					p.append(n + "=" + v + ";");
				}
			}
			if (p.length() != 0) {
				p.deleteCharAt(p.length() - 1);
			}
			String parameterString = p.toString();
			return getConnectionString(parameterString);
		}
		return getURL();
	}

	@Override
	public String getConnectionUrl() throws ComponentRuntimeException {
		return getConnectionString();
	}

	@Override
	public java.sql.Connection getConnectionFromDriver(String connectionString, String user, String password) throws SQLException {
		return DriverManager.getConnection(connectionString, user, password);
	}

	protected java.sql.Connection connect2Relational() throws ComponentRuntimeException {
		String connectionString = getConnectionUrl();
		log.debug("Opening connection " + getName());
		// the driver from the application or from the administrator's drivers directory (ExternalJdbcDrivers); without a
		// class name a JDBC 4 driver is found by the URL, also one of the directory
		try {
			ExternalJdbcDrivers.load(getDriver());
		} catch (ClassNotFoundException cnfe) {
			throw new ComponentRuntimeException("JDBC driver " + getDriver() + " not found for connection " + getName() + ": " + cnfe.getMessage(), cnfe);
		}
		try {
			java.sql.Connection connection = getConnectionFromDriver(connectionString, getUser(), getPassword());
			setTranactionIsolationLevel(connection);
			setAutoCommit(connection);
			if (readOnlySession) {
				makeReadOnly(connection);
			}
			log.debug("Connection " + getName() + " is open: " + connectionString);
			return connection;
		} catch (SQLException sqle) {
			throw new ComponentRuntimeException("Failed to open Relational connection " + getName() + " with URL " + connectionString
					+ ". Please check your connection specification. " + Errors.describe(sqle), sqle);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Unexpected error on opening Relational connection " + getName() + " with URL " + connectionString
					+ ". Please check your connection specification. " + Errors.describe(e), e);
		}

	}

	protected void setAutoCommit(java.sql.Connection connection) throws ComponentRuntimeException, SQLException {

		// setting auto commit to connection if needed
		String autoCommit = "";
		try {
			autoCommit = getParameter("autoCommit", "");
		} catch (ConfigurationException e1) {
			throw new ComponentRuntimeException(e1);
		}

		if (!autoCommit.isEmpty()) {
			boolean i = false;

			if (!autoCommit.equals("true") && !autoCommit.equals("false")) {
				throw new ComponentRuntimeException("Autocommit in components.xml can only have values \"true\" or \"false\".");
			}
			i = Boolean.parseBoolean(autoCommit);

			log.info("Setting autoCommit for connection " + getName() + " to \"" + i + "\" .");
			connection.setAutoCommit(i);
		} else {
			try {
				connection.setAutoCommit(false);
			} catch (Exception e) {
				// some drivers does not support this, like in excel
				log.debug(e.getMessage());
			}
		}
	}

	protected void setTranactionIsolationLevel(java.sql.Connection connection) throws ComponentRuntimeException, SQLException {

		// setting transaction Isolation Level to connection if needed
		String transactionIsolationLevel = "";
		try {
			transactionIsolationLevel = getParameter("transactionIsolationLevel", "");
		} catch (ConfigurationException e1) {
			throw new ComponentRuntimeException(e1);
		}

		if (!transactionIsolationLevel.isEmpty()) {
			int i = 0;
			try {
				i = Integer.parseInt(transactionIsolationLevel);
			} catch (Exception e) {
				throw new ComponentRuntimeException("Transaction Isolation Level in components.xml can only have values 0,1,2,4 and 8.", e);
			}
			if (i != 0 && i != 1 && i != 2 && i != 4 & i != 8) {
				throw new ComponentRuntimeException("Transaction Isolation Level in components.xml can only have values 0,1,2,4 and 8.");
			}
			log.info("Setting transactionIsolationLevel for connection " + getName() + " to \"" + i + "\".");
			connection.setTransactionIsolation(i);
		}
	}

	/**
	 * From now on every JDBC connection this component opens reads only, and so does the one that is open: an ad-hoc read
	 * of the ETL API sets it on the connection of its extract, which opens and closes JDBC connections during the read
	 * (output description, data). Each is a connection of its own ({@link #getConnectionFromDriver}, no pool), closed with
	 * the component, so the setting does not reach other users of the database.
	 */
	@Override
	public synchronized void setReadOnlySession(boolean readOnlySession) {
		this.readOnlySession = readOnlySession;
		try {
			if (readOnlySession && connection != null && !connection.isClosed()) {
				makeReadOnly(connection);
			}
		} catch (SQLException e) {
			log.warn("Connection " + getName() + ": the open session could not be made read-only: " + Errors.describe(e));
		}
	}

	public boolean isReadOnlySession() {
		return readOnlySession;
	}

	/**
	 * The JDBC read-only flag, and for PostgreSQL, MySQL and MariaDB the statement that makes the database refuse writes in
	 * the session (the flag alone does not, with auto-commit on). A failure is logged, not thrown: the caller's own check
	 * of what it runs still applies.
	 */
	static void makeReadOnly(java.sql.Connection connection) {
		try {
			connection.setReadOnly(true);
			String product = connection.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT);
			String statement = product.contains("postgres") ? "SET SESSION CHARACTERISTICS AS TRANSACTION READ ONLY"
					: product.contains("mysql") || product.contains("mariadb") ? "SET SESSION TRANSACTION READ ONLY" : null;
			if (statement != null) {
				// without auto-commit the statement is part of a transaction (PostgreSQL rolls a SET back with it) and applies
				// from the next one: end the open transaction before, and commit the statement after
				boolean autoCommit = connection.getAutoCommit();
				if (!autoCommit) {
					connection.commit();
				}
				try (Statement s = connection.createStatement()) {
					s.execute(statement);
				}
				if (!autoCommit) {
					connection.commit();
				}
			}
		} catch (Exception e) {
			log.warn("The session could not be made read-only: " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public synchronized java.sql.Connection open() throws ComponentRuntimeException {
		try {
			if ((connection == null) || (connection.isClosed())) {
				connection = connect2Relational();
			}
		} catch (SQLException e) {
			throw new ComponentRuntimeException(e);
		}
		return connection;
	}

	@Override
	public synchronized void commit() throws ComponentRuntimeException {
		try {
			if ((connection != null) && (!connection.isClosed())) {
				connection.commit();
			}
		} catch (SQLException e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	@Override
	public synchronized void close() {
		try {
			if (!isKept() && (connection != null)) {
				log.debug("Closing connection " + getName());
				try {
					connection.rollback();
				} catch (Exception e) {
					// rolling back on close is best effort
				}
				connection.close();
				connection = null;
			}
		} catch (Exception e) {
			// closing is best effort
		}
		;
	}

	@Override
	public String getServerName() {
		return getDBType().split(":")[0];
	}

	/** The rows of a metadata call. The connection is closed after them, not before: not every driver has read them by then. */
	private IProcessor metadataRows(ResultSet rows) throws ComponentRuntimeException {
		return initProcessor(new TableProcessor(null, rows, true) {
			@Override
			protected void cleanUp() {
				super.cleanUp();
				RelationalConnection.this.close();
			}
		}, Facets.OUTPUT);
	}

	@Override
	public IProcessor getCatalogs() throws ComponentRuntimeException {
		log.info("Getting Catalogs from connection: " + getName());
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getCatalogs());
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get catalogs: " + Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getSchemas() throws ComponentRuntimeException {
		log.info("Getting Schemas from connection: " + getName());
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getSchemas());
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get schemas: " + Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getTables(String catalogPattern, String schemaPattern, String tablePattern, String types) throws ComponentRuntimeException {
		log.info("getting tables from connection: " + getName());
		if ("*".equals(catalogPattern)) {
			catalogPattern = null;
		}
		if ("*".equals(schemaPattern)) {
			schemaPattern = null;
		}
		if ("*".equals(tablePattern)) {
			tablePattern = null;
		}
		if ("*".equals(types)) {
			types = null;
		}
		String[] allTypes = { "TABLE", "VIEW", "SYSTEM TABLE", "GLOBAL TEMPORARY", "LOCAL TEMPORARY", "ALIAS", "SYNONYM" };
		String[] typesSelected = null;
		if (types == null) {
			typesSelected = allTypes;
		} else {
			typesSelected = types.split(",");
		}
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getTables(catalogPattern, schemaPattern, tablePattern, typesSelected));
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get tables for catalog " + catalogPattern + " schema " + schemaPattern + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getColumns(String catalogPattern, String schemaPattern, String tablePattern, String columnPattern) throws ComponentRuntimeException {
		log.info("Getting Columns from connection: " + getName() + " and table: " + tablePattern);
		if ("*".equals(catalogPattern)) {
			catalogPattern = null;
		}
		if ("*".equals(schemaPattern)) {
			schemaPattern = null;
		}
		if ("*".equals(tablePattern)) {
			tablePattern = null;
		}
		if ("*".equals(columnPattern)) {
			columnPattern = null;
		}
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getColumns(catalogPattern, schemaPattern, tablePattern, columnPattern));
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get columns for catalog " + catalogPattern + " schema " + schemaPattern + " table " + tablePattern + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public final IProcessor getProcessor(String query, Boolean onlyHeader, int size) throws ComponentRuntimeException {
		return getProcessor(query, null, onlyHeader, true, size);
	}

	@Override
	public synchronized IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size)
			throws ComponentRuntimeException {
		try {
			Statement stmt = createStatement(size);
			IProcessor processor = initProcessor(new TableProcessor(aliasMap, stmt, query, ignoreInternalKey), Facets.CONNECTION);
			return processor;
		} catch (SQLException e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	protected Statement createBufferedStatementInternal() throws SQLException, ComponentRuntimeException {
		return open().createStatement(java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY);
	}

	protected Statement createStatement(int size) throws SQLException, ComponentRuntimeException {
		Statement statement;
		switch (getFetchMode()) {
		case BUFFERED: {
			statement = createBufferedStatementInternal();
			// some databases (such as derby) complain, when fetchsize is greate setMaxRows...
			try {
				int s = (size <= 0) ? Integer.MAX_VALUE : size;
				statement.setFetchSize(Math.min(500, s));
			} catch (Exception e) {
				// using driver like "MicoSoft Access Driver" or drivers from DSN drivers list
				log.info("Setting fetch size for connection " + getName() + " is not possible.");
			}
			break;
		}
		default:
			statement = open().createStatement();
		}
		statement.setMaxRows(size);
		return statement;
	}

	@Override
	public String getDriver() {
		return super.getDriver();
	}

	@Override
	public String getUser() {
		return super.getUser();
	}

	@Override
	public String getPassword() {
		return super.getPassword();
	}

	@Override
	public String getIdentifierQuote() throws ComponentRuntimeException {
		if (quoteString == null) {
			try {
				quoteString = open().getMetaData().getIdentifierQuoteString();
			} catch (SQLException e) {
				throw new ComponentRuntimeException(e);
			}
		}
		return quoteString;
	}

	@Override
	public boolean autoCreateSchemata() {
		return getConnectionParameters().getProperty(NamingUtil.internal("createSchemata"), "false").equalsIgnoreCase("true");
	}

	@Override
	public boolean isSingleton() {
		return getParameter().getProperty(NamingUtil.internal("singleton"), "false").equalsIgnoreCase("true");
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		String[] tableFilters = { "catalogPattern", "schemaPattern", "tablePattern", "tableTypes" };
		String[] columnFilters = { "catalogPattern", "schemaPattern", "tablePattern", "columnPattern" };
		String[] procedureFilters = { "catalogPattern", "schemaPattern", "procedurePattern" };
		String[] procedureParameterFilters = { "catalogPattern", "schemaPattern", "procedurePattern", "columnPattern" };
		String[] keyFilters = { "catalogPattern", "schemaPattern", "tablePattern" };

		ArrayList<MetadataCriteria> criterias = new ArrayList<MetadataCriteria>();
		for (MetadataSelectors s : MetadataSelectors.values()) {
			MetadataCriteria c = new MetadataCriteria(s.toString());
			switch (s) {
			case table: {
				c.setFilters(tableFilters);
				break;
			}
			case column: {
				c.setFilters(columnFilters);
				break;
			}
			case procedure: {
				c.setFilters(procedureFilters);
				break;
			}
			case procedureParameter: {
				c.setFilters(procedureParameterFilters);
				break;
			}
			case primaryKey:
			case foreignKey: {
				c.setFilters(keyFilters);
				break;
			}
			default:
			}
			criterias.add(c);
		}
		return criterias.toArray(new MetadataCriteria[criterias.size()]);
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		String catalogPattern = properties.getProperty("catalogPattern");
		String schemaPattern = properties.getProperty("schemaPattern");
		String tablePattern = properties.getProperty("tablePattern");
		String tableTypes = properties.getProperty("tableTypes");
		String columnPattern = properties.getProperty("columnPattern");
		String procedurePattern = properties.getProperty("procedurePattern");

		MetadataSelectors sel;
		try {
			sel = MetadataSelectors.valueOf(selector);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Property 'selector' must be one of: " + getMetadataSelectorValues(), e);
		}
		switch (sel) {
		case catalog:
			return getCatalogs();
		case schema:
			return getSchemas();
		case table:
			return getTables(catalogPattern, schemaPattern, tablePattern, tableTypes);
		case column:
			return getColumns(catalogPattern, schemaPattern, tablePattern, columnPattern);
		case procedure:
			return getProcedures(catalogPattern, schemaPattern, procedurePattern);
		case procedureParameter:
			return getProcedureParameters(catalogPattern, schemaPattern, procedurePattern, columnPattern);
		case primaryKey:
			return getKeys(false, catalogPattern, schemaPattern, tablePattern);
		case foreignKey:
			return getKeys(true, catalogPattern, schemaPattern, tablePattern);
		default:
			return null;
		}
	}

	/**
	 * The primary keys ({@code DatabaseMetaData.getPrimaryKeys}) or the foreign keys ({@code getImportedKeys}: each column
	 * with the table and column it refers to) of a table; "*" or no table: of every table the driver reports (not every
	 * driver does; then name the table). Catalog and schema are names here, not patterns, as JDBC takes them for keys.
	 */
	public IProcessor getKeys(boolean foreign, String catalog, String schema, String table) throws ComponentRuntimeException {
		log.info("Getting " + (foreign ? "foreign" : "primary") + " keys from connection: " + getName() + " and table: " + table);
		if ("*".equals(catalog)) {
			catalog = null;
		}
		if ("*".equals(schema)) {
			schema = null;
		}
		if ("*".equals(table)) {
			table = null;
		}
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(foreign ? meta.getImportedKeys(catalog, schema, table) : meta.getPrimaryKeys(catalog, schema, table));
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get " + (foreign ? "foreign" : "primary") + " keys for catalog " + catalog + " schema " + schema
					+ " table " + table + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getProcedureParameters(String catalogPattern, String schemaPattern, String procedurePattern, String columnPattern)
			throws ComponentRuntimeException {
		log.info("Getting procedure parameters from connection: " + getName() + " and procedure pattern: " + procedurePattern);
		if ("*".equals(catalogPattern)) {
			catalogPattern = null;
		}
		if ("*".equals(schemaPattern)) {
			schemaPattern = null;
		}
		if ("*".equals(procedurePattern)) {
			procedurePattern = null;
		}
		if ("*".equals(columnPattern)) {
			columnPattern = null;
		}
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getProcedureColumns(catalogPattern, schemaPattern, procedurePattern, columnPattern));
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get procedure parameters for catalog " + catalogPattern + " schema " + schemaPattern + " procedure "
					+ procedurePattern + ": " + Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getProcedures(String catalogPattern, String schemaPattern, String procedurePattern) throws ComponentRuntimeException {
		log.info("Getting procedures from connection: " + getName() + " and procedure pattern: " + procedurePattern);
		if ("*".equals(catalogPattern)) {
			catalogPattern = null;
		}
		if ("*".equals(schemaPattern)) {
			schemaPattern = null;
		}
		if ("*".equals(procedurePattern)) {
			procedurePattern = null;
		}
		try {
			DatabaseMetaData meta = open().getMetaData();
			return metadataRows(meta.getProcedures(catalogPattern, schemaPattern, procedurePattern));
		} catch (Exception e) {
			close();
			throw new ComponentRuntimeException("Failed to get procedures for catalog " + catalogPattern + " schema " + schemaPattern + " procedure " + procedurePattern
					+ ": " + Errors.describe(e), e);
		}
	}

	@Override
	public boolean isSchemaSupported() {
		return true;
	}

	@Override
	public boolean allowInRelationalSP() {
		return false;
	}

	@Override
	public void init() throws InitializationException {
		super.init();
	}

	@Override
	public void postInit() throws InitializationException {
		super.postInit();
	}

	protected String getRelationalMode() {
		String mode = getConfigurator().getXML().getChildText("mode");
		return mode != null ? mode : "Server";
	}

	@Override
	public boolean checkDrop(boolean doDrop) {
		if (doDrop) {
			keep(false);
			close();
		}
		return false;
	}

	@Override
	public int getMaxInStatement() {
		return Integer.MAX_VALUE;
	}

	@Override
	public String getPersistorClassName() {
		return getConfigurator().getDescriptor().getPersistorClassName();
	}

	@Override
	public String getDefaultSchema() {
		return "";
	}

	@Override
	public boolean hasTransientStore() {
		return true;
	}
}
