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

package com.proclos.etl.core.persistence.generic;

import com.proclos.etl.core.util.Errors;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.LinkedList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.persistence.IPersistence;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.generic.module.DeleteModule;
import com.proclos.etl.core.persistence.generic.module.InsertModule;
import com.proclos.etl.core.persistence.generic.module.MetadataModule;
import com.proclos.etl.core.persistence.generic.module.PersistenceModule;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.TableProcessor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.SQLUtil;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etl.core.util.TypeConversionUtil;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

/**
 * Abstract base class for relational persistence back-ends, sharing all functionality common to specialized relational back-ends. This class is used to provide
 * {{@link com.proclos.etl.core.source.ISource datasources} with the capability to temporary store their data internally for further processing. Also permanent
 * {@link PersistentStore Datastores} use this back-end adapter.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class GenericPersistor implements IPersistence {

	private static final Tracer TRACER = GlobalOpenTelemetry.getTracer("etl.persistence");

	protected static final Logger log = LogManager.getLogger(GenericPersistor.class);
	private Connection connection = null;
	protected LinkedList<String> schemas = new LinkedList<String>();
	protected boolean isShutDown = false;
	private boolean plainNames = false;
	private MetadataModule metadataModule;
	private InsertModule insertModule;
	private DeleteModule deleteModule;
	private int bulkSize = 100;
	protected boolean isLogging = false;
	private volatile String failure;

	protected abstract Connection setupConnection() throws ComponentRuntimeException;

	/**
	 * gets the syntax for the auto-increment primary key generation.
	 * 
	 * @return the syntax string (back-end dependent)
	 */
	protected abstract String getGeneratedKeySyntax();

	protected abstract String getPrimaryKeySyntax();

	protected abstract Hashtable<String, String> getLookUp();

	/**
	 * hook for the creation and use of triggers. E.g. Oracle needs this for auto-increment primary key generation using sequences and insert triggers.
	 * 
	 * @param persistentName the persistent name (schema and table)
	 * @param columnName     the name of the column
	 */
	protected void createInsertTrigger(String persistentName, String columnName) throws ComponentRuntimeException {
		// override this in specific databases if needed. e.g. Oracle needs this
	}

	/**
	 * gets the persistence log
	 * 
	 * @return the persistence log
	 */
	protected Logger getLog() {
		return log;
	}

	/**
	 * gets the number of max rows acceptable by Statement#setMaxRows(Integer);
	 * 
	 * @return number of max rows acceptable
	 */
	protected int getMaxRows() {
		return Integer.MAX_VALUE;
	}

	private void checkModule(PersistenceModule module) throws ComponentRuntimeException {
		if (module == null)
			getConnection();
	}

	protected MetadataModule getMetadataModule() throws ComponentRuntimeException {
		checkModule(metadataModule);
		return metadataModule;
	}

	protected InsertModule getInsertModule() throws ComponentRuntimeException {
		checkModule(insertModule);
		return insertModule;
	}

	protected DeleteModule getDeleteModule() throws ComponentRuntimeException {
		checkModule(deleteModule);
		return deleteModule;
	}

	public String escapeName(String name) throws ComponentRuntimeException {
		return usePlainNames() ? name : NamingUtil.escape(name, getMetadataModule().getQuote());
	}

	protected boolean hasConnection() {
		return connection != null;
	}

	public Connection getConnection() throws ComponentRuntimeException {
		try {
			if ((connection == null) || connection.isClosed()) {
				connection = setupConnection();
				metadataModule = new MetadataModule(connection.getMetaData(), getLookUp());
				insertModule = new InsertModule(connection);
				insertModule.setBulkSize(bulkSize);
				insertModule.setLogging(isLogging);
				deleteModule = new DeleteModule(connection);
				deleteModule.setBulkSize(bulkSize);
				deleteModule.setLogging(isLogging);
			}
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Lost connection: " + Errors.describe(e), e);
		}
		return connection;
	}

	/** Logs why rows are missing and keeps the first reason: this class doesn't know the run, who commits the store asks for it. */
	private void rowsLost(String reason, Exception e) {
		if (failure == null) {
			failure = reason;
		}
		log.error(reason, e);
	}

	@Override
	public String getFailure() {
		return failure;
	}

	protected void commit() {
		try {
			if (!getConnection().getAutoCommit()) { // with autocommit there is nothing to commit, and drivers refuse it
				getConnection().commit();
			}
		} catch (Exception e) {
			rowsLost("Commit failed, the rows written may be lost: " + Errors.describe(e), e); // before: swallowed
		}
	}

	protected void closeStatements(Locator locator) {
		try {
			String persistentName = getPersistentName(locator);
			if (insertModule != null) {
				insertModule.closeStatement(persistentName);
			}
			if (deleteModule != null) {
				getDeleteModule().closeStatement(persistentName);
			}
		} catch (Exception e) {
			rowsLost("The last rows of " + locator + " were not written: " + (e instanceof SQLException s ? describeBatch(s) : Errors.describe(e)), e);
			try {
				if (hasConnection() && !connection.getAutoCommit()) {
					connection.rollback();
				}
			} catch (SQLException e2) {
				log.debug("Rollback after a failed batch: " + e2.getMessage());
			}
		}
	}

	public void commit(Locator locator) {
		closeStatements(locator);
		commit();
	}

	public void close() {
		metadataModule = null;
		insertModule = null;
		deleteModule = null;
	}

	public void copyTable(Locator source, Locator target, Row columnDefinition, boolean temporary) throws ComponentRuntimeException {
		String sourceName = getPersistentName(source);
		String targetName = getPersistentName(target);
		StringBuffer columns = new StringBuffer();
		for (IColumn c : columnDefinition.getColumns()) {
			if (!c.getName().equals(NamingUtil.internalKeyName()))
				columns.append(escapeName(c.getName()) + ",");
		}
		columns.deleteCharAt(columns.length() - 1);
		try (Statement stm = getConnection().createStatement()) {
			createTable(target, columnDefinition, temporary);
			String sql = "INSERT INTO " + targetName + " (" + columns.toString() + ") SELECT " + columns.toString() + " FROM " + sourceName;
			log.debug("Starting to copy data from " + source + " to " + target);
			stm.execute(sql);
			log.debug("The number of updated row from \"" + sql + "\" is " + stm.getUpdateCount());
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to copy data from " + source + " to " + "target: " + Errors.describe(e), e);
		}
	}

	public void renameTable(Locator source, Locator target, Row columnDefinition, boolean recreateEmptySource) throws ComponentRuntimeException {
		copyTable(source, target, columnDefinition, false); // not temporary: in Oracle such a table's rows end with the session
		if (recreateEmptySource) {
			clear(source);
		} else if (!dropTable(source)) {
			dropTable(target);
			throw new ComponentRuntimeException("Table " + getPersistentName(source) + " can't be dropped after copying it.");
		}
	}

	public void setPlainNames(boolean usePlain) {
		this.plainNames = usePlain;
	}

	/**
	 * determines if we are using plain (non-escaped) names for table and column naming. Not recommended for most use cases!
	 * 
	 * @return true, we we use plain names
	 */
	protected boolean usePlainNames() {
		return plainNames;
	}

	/**
	 * builds the persistent name for a storage object in the back-end
	 * 
	 * @param schema the name of the schema to use. if null, the default schema is used.
	 * @param table  the name of the table to use
	 * @return the persistent name.
	 */
	protected String buildPersistentName(String schema, String table) {
		return (schema == null) ? table : schema + "." + table;
	}

	public String getPersistentName(Locator locator) throws ComponentRuntimeException {
		String tableName = escapeName(locator.getPersistentTable());
		String schemaName = getSchema(locator);
		return buildPersistentName(schemaName, tableName);
	}

	private List<String> getColumnNames(Row row, boolean includeKey) throws ComponentRuntimeException {
		List<String> names = new ArrayList<String>();
		// insert for all columns
		for (IColumn c : row.getColumns()) {
			names.add(escapeName(c.getName()));
		}
		if (!includeKey) {
			// do not insert for auto generated key
			names.remove(escapeName(NamingUtil.internalKeyName()));
		}
		return names;
	}

	/**
	 * creates a SQL-PreparedStatement with the syntax for a given locator and columnDefintion
	 * 
	 * @param locator          the locator addressing the back-end object
	 * @param columnDefinition the columns to use in the insert.
	 * @return the PreparedStatement ready to use for insertion.
	 * @throws SQLException
	 */
	protected PreparedStatement createInsertStatement(Locator locator, Row columnDefinition) throws ComponentRuntimeException {
		return getInsertModule().createInsertStatement(getPersistentName(locator), getColumnNames(columnDefinition, false));
	}

	/**
	 * gets a SQL-PreparedStatement with the syntax for a given locator and columnDefintion. If the back-end table does not yet exist, it is created. Existing statements for a given
	 * locator are reused.
	 * 
	 * @param locator          the locator addressing the back-end object
	 * @param columnDefinition the columns to use in the insert.
	 * @return the PreparedStatement ready to use for insertion.
	 * @throws SQLException
	 */
	protected PreparedStatement getInsertStatement(Locator locator, Row row) throws ComponentRuntimeException {
		PreparedStatement insert = getInsertModule().getStatement(getPersistentName(locator));
		if (insert == null) {
			insert = createInsertStatement(locator, row);
		}
		return insert;
	}

	/**
	 * creates a statement for the deletion of values. Existing statements for a given locator are reused.
	 * 
	 * @param locator the locator addressing the back-end object
	 * @param row     the columns to use as delete criteria
	 * @return the PreparedStatement ready to delete.
	 * @throws ComponentRuntimeException
	 */
	protected PreparedStatement getDeleteStatement(Locator locator, Row row) throws ComponentRuntimeException {
		PreparedStatement delete = getDeleteModule().getStatement(getPersistentName(locator));
		if (delete == null) {
			delete = getDeleteModule().createStatement(getPersistentName(locator), getColumnNames(row, true));
		}
		return delete;
	}

	/**
	 * fills the placeholder variables of a PreparedStatement with the value provided by a column
	 * 
	 * @param statement the statement to fill
	 * @param column    the column to take the value from
	 * @param pos       the position of the placeholder variable to fill.
	 * @throws ComponentRuntimeException
	 */
	protected void fillStatement(PreparedStatement statement, IColumn column, int pos) throws ComponentRuntimeException {
		// cschw: null values cannot be set with setObject returns error. numeric null values are needed for denormalization
		try {
			Object value = toDatabase(TypeConversionUtil.convert(column));
			Integer sqlType = getMetadataModule().getSQLConstant(column.getValueType().getCanonicalName());
			if (value == null) {
				statement.setNull(pos, sqlType);
			} else
				statement.setObject(pos, value, sqlType);
		} catch (Exception e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	/** The value as it is given to the driver. */
	protected Object toDatabase(Object value) {
		return value;
	}

	private void handleException(String mode, Exception e, Row row, Locator locator) throws ComponentRuntimeException {
		// For Exceptions in insert, update or delete the name of table and columns is logged; for the first occurrence also the values are logged
		String tableName = " ";
		try {
			tableName = getPersistentName(locator);
		} catch (Exception e2) {
			// the message names no table then
		}
		String message1 = "Failed to " + mode + " values in columns " + NamingUtil.removeIllegalWhiteSpaces(SQLUtil.enumNames(row.getColumnNames()))
				+ " of table " + tableName + ": " + e.getMessage();
		log.warn(message1);
	}

	/** A batch of rows, up to the bulk size, was refused: the table is incomplete. Rolled back, as some databases refuse everything that follows else. */
	private void batchFailed(String what, PreparedStatement statement, SQLException e, Locator locator) throws ComponentRuntimeException {
		try {
			statement.clearBatch();
			if (!statement.getConnection().getAutoCommit()) {
				statement.getConnection().rollback();
			}
		} catch (SQLException e2) {
			log.debug("Rollback after a failed batch: " + e2.getMessage());
		}
		rowsLost("Rows not " + what + " table " + getPersistentName(locator) + " (a batch of up to " + bulkSize + "): " + describeBatch(e), e);
	}

	/** The first error's own text: a BatchUpdateException only says that an entry was aborted. */
	private static String describeBatch(SQLException e) {
		String result = Errors.describe(e);
		SQLException next = e.getNextException();
		return next == null || result.contains(String.valueOf(next.getMessage())) ? result : result + " " + Errors.describe(next);
	}

	public void insert(Locator locator, Row row) throws ComponentRuntimeException {
		// insert into existing table.
		PreparedStatement insertStatement = getInsertStatement(locator, row);
		if (insertStatement != null) {
			try {
				for (int i = 0; i < row.size(); i++) {
					fillStatement(insertStatement, row.getColumn(i), i + 1);
				}
			} catch (Exception e) {
				handleException("insert", e, row, locator); // a value doesn't fit its column: this row only
				return;
			}
			try {
				getInsertModule().addBatch(insertStatement);
			} catch (SQLException e) {
				batchFailed("inserted into", insertStatement, e, locator);
			}
		}
	}

	@Override
	public void clear(Locator locator) throws ComponentRuntimeException {
		delete(locator, new Row(), false);
	}

	public void delete(Locator locator, Row row, boolean useBatch) throws ComponentRuntimeException {
		if (useBatch) {
			deleteLine(locator, row);
		} else {
			List<String> names = new ArrayList<String>();
			List<String> values = new ArrayList<String>();
			List<Integer> lengths = new ArrayList<Integer>();

			// Columns of the relational table which are not in the row will not be part of the WHERE Statement

			for (IColumn col : row.getColumns()) {
				names.add(escapeName(col.getName()));
				values.add(col.getValueAsString());
				lengths.add(1);
			}

			String delete = getDeleteModule().createStatement(getPersistentName(locator), names, SQLUtil.quoteValues(values), lengths);
			try (Statement state = connection.createStatement()) {
				int linesDeleted = state.executeUpdate(delete);
				commit();
				if (linesDeleted > 1)
					log.info("Deleted " + linesDeleted + " records from table " + getPersistentName(locator) + ".");
			} catch (SQLException e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
		}
	}

	public void deleteLine(Locator locator, Row row) throws ComponentRuntimeException {
		// delete from existing table.
		PreparedStatement deleteStatement = getDeleteStatement(locator, row);
		if (deleteStatement != null) {
			try {
				for (int i = 0; i < row.size(); i++) {
					fillStatement(deleteStatement, row.getColumn(i), i + 1);
				}
			} catch (Exception e) {
				handleException("delete", e, row, locator);
				return;
			}
			try {
				getDeleteModule().addBatch(deleteStatement);
			} catch (SQLException e) {
				batchFailed("deleted from", deleteStatement, e, locator);
			}
		}
	}

	public void populate(Locator locator, IProcessor rows, boolean append) throws ComponentRuntimeException {
		// simply runs the processor as default action. This triggers inserts into datastores, which finally write into the persistence here as they think appropriate
		rows.run();
	}

	protected void checkCommitBeforeCreate() {
		// to be overritten by subclasses (such as postgres, which needs to commit)
	}

	protected String getCustomEngine() {
		return "";
	}

	protected void createPersistentTable(Locator locator, Row columnDefinition) throws ComponentRuntimeException {
		checkCommitBeforeCreate();
		String persistentName = getPersistentName(locator);
		log.debug("creating internal table: " + persistentName);
		String generatedKey = null;
		StringBuffer create = new StringBuffer("CREATE TABLE " + persistentName + " (");
		for (int i = 0; i < columnDefinition.size(); i++) {
			RelationalNode c = columnDefinition.getColumn(i, RelationalNode.class);
			String name = escapeName(c.getName());
			// test for generated key
			if (UpdateModes.primary.equals(c.getRole())) {
				if (NamingUtil.internalKeyName().equalsIgnoreCase(c.getName())) { // auto generated key
					generatedKey = name;
					create.append(name + " " + getGeneratedKeySyntax() + ",");
				} else {
					create.append(name + " " + getPrimaryKeySyntax() + ",");
				}
			} else
				create.append(name + " " + getMetadataModule().getDataType(c.getValueType().getCanonicalName(), c.getScale()) + ",");
		}
		create.deleteCharAt(create.length() - 1);
		create.append(")" + getCustomEngine());

		Span span = TRACER.spanBuilder("db.create_table").setSpanKind(SpanKind.CLIENT).setAttribute("db.sql.table", persistentName).startSpan();
		try (Scope scope = span.makeCurrent(); Statement statement = getConnection().createStatement()) {
			// now create new table

			statement.execute(create.toString());
			commit();
			log.debug("Created table " + persistentName + " by " + create.toString());
			// Info messages only in case of Loads but not for internal persistence
			// todo: find better general logic
			if (isLogging)
				log.info("Created relational table " + persistentName);
			if (generatedKey != null)
				createInsertTrigger(persistentName, generatedKey);
		} catch (SQLException e) {
			span.recordException(e);
			throw new ComponentRuntimeException("Failed to create table " + persistentName + ": " + Errors.describe(e), e);
		} finally {
			span.end();
		}
	}

	protected void createTemporaryTable(Locator locator, Row columnDefinition) throws ComponentRuntimeException {
		createPersistentTable(locator, columnDefinition); // to be overwritten by db specific logic in subclasses
	}

	protected void createTableInternal(Locator locator, Row columnDefinition, boolean temporary) throws ComponentRuntimeException {
		if (temporary) {
			createTemporaryTable(locator, columnDefinition);
		} else {
			createPersistentTable(locator, columnDefinition);
		}
	}

	public void createTable(Locator locator, Row columnDefinition, boolean temporary) throws ComponentRuntimeException {
		getConnection();
		dropTable(locator);
		createTableInternal(locator, columnDefinition, temporary);
	}

	/**
	 * Ensures that the table is there. That it can't be read may have another reason than that it doesn't exist (a timeout, a
	 * lock, a lost connection): it is created without dropping one, so the database refuses if there is a table after all.
	 */
	/**
	 * Before the first change to an existing table: rows with a column it doesn't have can't be written, and mode update would only
	 * notice after it has emptied the table. Not by case, which some databases don't distinguish.
	 */
	private void checkColumns(Locator locator, List<String> present, Row columnDefinition) throws ComponentRuntimeException {
		for (String name : columnDefinition.getColumnNames()) {
			if (present.stream().noneMatch(name::equalsIgnoreCase)) {
				throw new ComponentRuntimeException("Data column '" + name + "' is not present in existing table " + getPersistentName(locator) + ". Nothing was changed. It has: "
						+ String.join(", ", present));
			}
		}
	}

	public void getTable(Locator locator, Row columnDefinition) throws ComponentRuntimeException {
		List<String> present = null;
		try {
			IProcessor table = getTableResult(locator, 1);
			try {
				present = table.current().getColumnNames();
			} finally {
				table.close();
			}
		} catch (ComponentRuntimeException e) {
			log.debug("Table " + getPersistentName(locator) + " can't be read. Creating it. " + Errors.describe(e));
			try {
				closeStatements(locator);
				createTableInternal(locator, columnDefinition, false);
			} catch (ComponentRuntimeException e2) {
				e2.addSuppressed(e);
				throw new ComponentRuntimeException("Table " + getPersistentName(locator) + " can neither be read nor created. It is left as it is. "
						+ Errors.describe(e) + " " + Errors.describe(e2), e2);
			}
		}
		if (present != null) {
			checkColumns(locator, present, columnDefinition);
		}
	}

	public IProcessor getQueryResult(Locator locator, String query, int size) throws ComponentRuntimeException {
		Statement stm;
		Span span = TRACER.spanBuilder("db.query").setSpanKind(SpanKind.CLIENT)
				.setAttribute("db.statement", query.length() > 2000 ? query.substring(0, 2000) : query).startSpan();
		// get Data
		try (Scope scope = span.makeCurrent()) {
			stm = getConnection().createStatement(java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY);
			int sizemax = getMaxRows();
			if (size <= 0 || size > sizemax)
				size = sizemax;
			stm.setMaxRows(size);
			stm.setFetchSize(Math.min(1000, size));
			TableProcessor processor = new TableProcessor(null, stm, query, true);
			processor.initialize();
			return processor;
		} catch (SQLException e) {
			span.recordException(e);
			throw new ComponentRuntimeException("Failed to retrieve data from internal table: " + query + ", " + Errors.describe(e), e);
		} finally {
			span.end();
		}
	}

	public IProcessor getTableResult(Locator locator, int size) throws ComponentRuntimeException {
		return getQueryResult(locator, "select * from " + getPersistentName(locator), size);
	}

	private String getSchema(Locator locator) throws ComponentRuntimeException {
		if (locator.getPersistentSchema() != null) {
			String schema = escapeName(locator.getPersistentSchema());
			if (!schemas.contains(schema))
				addSchema(schema, false);
			return schema;
		}
		return null;
	}

	protected void createSchemaInternal(String name) throws SQLException, ComponentRuntimeException {
		boolean found = false;

		try {
			// to avoid messages in h2 trace log
			ResultSet res = getConnection().getMetaData().getSchemas();
			while (res.next()) {
				String schema = res.getString("TABLE_SCHEM");
				if (escapeName(schema).equals(name)) {
					found = true;
					break;
				}
			}
		} catch (Exception e) {
			log.debug(e.getMessage());
		}

		if (!found) {
			try (Statement statement = getConnection().createStatement()) {
				statement.execute("CREATE SCHEMA " + name);
				getConnection().commit();
			}
		}
	}

	public void dropSchema(Locator locator) throws ComponentRuntimeException {
		if (hasConnection()) { // do not open a new connection for schema drop, since we have no reason for cleanup
			String schema = escapeName(locator.getPersistentSchema());
			if (schemas.contains(schema)) {
				dropSchemaInternal(schema);
				schemas.remove(schema);
			}
		}
	}

	protected void dropSchemaInternal(String name) throws ComponentRuntimeException {
		try (Statement statement = getConnection().createStatement()) {
			commit();
			statement.execute("DROP SCHEMA " + name);
			commit();
		} catch (SQLException e) {
			log.debug("Failed to drop schema " + name + ": " + e.getMessage());
		}
	}

	protected void addSchema(String name, boolean dropExisting) throws ComponentRuntimeException {
		if (dropExisting) {
			dropSchemaInternal(name);
		}
		try {
			schemas.add(name);
			createSchemaInternal(name);
		} catch (SQLException e) {
			log.debug("Failed to create schema for project: " + name);
		}
	}

	private void dropSchemas() throws ComponentRuntimeException {
		for (String schemaName : schemas) {
			dropSchemaInternal(schemaName);
		}
		schemas.clear();
	}

	public boolean dropTable(Locator locator) throws ComponentRuntimeException {
		if (hasConnection()) { // do not open a new connection for a drop operation, but ignore drop when we are not connected to a db.
			String persistentName = getPersistentName(locator);
			log.debug("dropping internal table: " + persistentName);
			Span span = TRACER.spanBuilder("db.drop_table").setSpanKind(SpanKind.CLIENT).setAttribute("db.sql.table", persistentName).startSpan();
			try (Scope scope = span.makeCurrent()) {
				closeStatements(locator);
				commit();
				try (Statement statement = getConnection().createStatement()) {
					statement.execute("DROP TABLE " + persistentName);
				}
				commit();
				if (isLogging)
					log.info("Dropped relational table " + persistentName);
				return true;
			} catch (SQLException e) {
				span.recordException(e);
				try {
					getConnection().rollback();
				} catch (SQLException e1) {
					e.addSuppressed(e1); // the first error is the reason
				}
				log.debug(e.getMessage());
			} finally {
				span.end();
			}
		}
		return false;
	}

	public synchronized void disconnect() {
		if (!isShutDown && hasConnection()) {
			try {
				dropSchemas();
				commit();
				isShutDown = true;
			} catch (Exception e) {
				log.warn(Errors.describe(e), Errors.internal(e));
			}
			;
		}
	}

	public void setBulkSize(int bulkSize) {
		this.bulkSize = bulkSize;
	}

	public void setLogging(boolean isLogging) {
		this.isLogging = isLogging;
	}

	public String linkPersistence(ISource target, ISource source, IProcessor sourceProcessor, String tableQuery) throws ComponentRuntimeException {
		try {
			target.getStore().getProcessor("select * from " + tableQuery, 1).close(); // test if query resolves in database
			return tableQuery;
		} catch (ComponentRuntimeException e) {
			if (!tableQuery.equalsIgnoreCase(source.getLocator().getPersistentName())) {
				try {
					target.getStore().getProcessor("select * from " + source.getLocator().getPersistentName(), 1).close(); // test if table is already created in database
					return source.getLocator().getPersistentName();
				} catch (ComponentRuntimeException e1) {
					// not there either: it is created below
				}
			}
			// create table via persistor on processor
			String tempStoreLocator = NamingUtil.internal(target.getStore().getDefinition().getConnection().getDatabase() + "_" + source.getContextName() + "_"
					+ source.getLocator().toString() + "_" + System.currentTimeMillis()); // just a unique name, since we want this datastore only be available for this special view source
			PersistorDefinition def = new PersistorDefinition(source.getLocator(), target.getStore().getDefinition().getConnection(), tempStoreLocator, null);
			def.setConfigManager(source.getContext().getConfigManager());
			Tuple<IStore, Boolean> storeStatus = sourceProcessor.addPersistor(def);
			if (storeStatus.getSecond()) {
				storeStatus.getFirst().populate(sourceProcessor);
				if (storeStatus.getFirst().isDiscarded()) {
					throw new ComponentRuntimeException("Source " + source.getName() + " could not be read to the end.", e);
				}
				source.injectExternalStore(storeStatus.getFirst()); // set this store for this particular view source, which serves as right source
				return source.getLocator().getPersistentName();
			} else {
				throw new ComponentRuntimeException("Right source cannot be persisted into same database as left source.", e);
			}
		}
	}

	public String getAggregateName(String aggregateName, String columnName) {
		if (aggregateName.equalsIgnoreCase("none"))
			return columnName;
		else if (aggregateName.equalsIgnoreCase("group_concat"))
			return aggregateName + "(DISTINCT " + columnName + " ORDER BY ROW_NUMBER() OVER()) as " + columnName;
		else
			return aggregateName + "(" + columnName + ") as " + columnName;
	}

}
