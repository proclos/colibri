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

package com.proclos.etl.core.connection;

import java.util.Properties;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface for Relational based Connections to implement
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IRelationalConnection extends IConnection, AutoCloseable {

	public java.sql.Connection open() throws ComponentRuntimeException;

	/**
	 * From now on the database sessions this connection opens only read (and the open one), where the connection type
	 * supports it; the default does nothing. Used by the ad-hoc reads of the ETL API, besides their check of the statement.
	 */
	public default void setReadOnlySession(boolean readOnlySession) {
	}

	/**
	 * creates a processor on the connection with the given settings.
	 * 
	 * @param query      the query to execute via the connection
	 * @param onlyHeader only get header information, but no data if true
	 * @param size       the number of rows to fetch
	 * @return the processor holding the data
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getProcessor(String query, Boolean onlyHeader, int size) throws ComponentRuntimeException;

	/**
	 * creates a processor on the connection with the given settings.
	 * 
	 * @param query             the query to execute via the connection
	 * @param aliasMap          the aliasMap to overlay on the source data columns
	 * @param onlyHeader        only get header information, but no data if true
	 * @param ignoreInternalKey if true, ignores internal key columns.
	 * @param size              the number of rows to fetch
	 * @return the processor holding the data
	 * @throws ComponentRuntimeException
	 */
	public IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size) throws ComponentRuntimeException;

	/**
	 * gets the catalogs of the database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getCatalogs() throws ComponentRuntimeException;

	/**
	 * gets the schemas of the database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getSchemas() throws ComponentRuntimeException;

	/**
	 * gets the tables of the database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @param catalogPattern see {@link java.sql.DatabaseMetaData#getTables(String, String, String, String[])}
	 * @param schemaPattern  see {@link java.sql.DatabaseMetaData#getTables(String, String, String, String[])}
	 * @param tablePattern   see {@link java.sql.DatabaseMetaData#getTables(String, String, String, String[])}
	 * @param types          comma seperated types converted to an array. see {@link java.sql.DatabaseMetaData#getTables(String, String, String, String[])}
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getTables(String catalogPattern, String schemaPattern, String tablePattern, String types) throws ComponentRuntimeException;

	/**
	 * gets the columns of the database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @param catalogPattern see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param schemaPattern  see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param tablePattern   see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param columnPattern  see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getColumns(String catalogPattern, String schemaPattern, String tablePattern, String columnPattern) throws ComponentRuntimeException;

	/**
	 * gets the parameters of the procedure in a database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @param catalogPattern   see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param schemaPattern    see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param procedurePattern see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param columnPattern    see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getProcedureParameters(String catalogPattern, String schemaPattern, String procedurePattern, String columnPattern)
			throws ComponentRuntimeException;

	/**
	 * gets the procedues of the database in csv format as delivered by a {@link java.sql.DatabaseMetaData} object.
	 * 
	 * @param catalogPattern   see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param schemaPattern    see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @param procedurePattern see {@link java.sql.DatabaseMetaData#getColumns(String, String, String, String)}
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getProcedures(String catalogPattern, String schemaPattern, String procedurePattern) throws ComponentRuntimeException;

	/**
	 * gets the driver name for this connection
	 * 
	 * @return the driver name
	 */
	public String getDriver();

	/**
	 * gets the connection URL for this connection
	 * 
	 * @return the connection URL
	 * @throws ComponentRuntimeException
	 */
	public String getConnectionUrl() throws ComponentRuntimeException;

	/**
	 * gets the user name for this connection
	 * 
	 * @return the user name
	 */
	public String getUser();

	/**
	 * gets the password for this connection
	 * 
	 * @return the password
	 */
	public String getPassword();

	/**
	 * gets the Quoting character used for quoting names in the database;
	 * 
	 * @return the identifier quote
	 */
	public String getIdentifierQuote() throws ComponentRuntimeException;

	/**
	 * determines if a single connection instance is to be used or if multiple connections may be created.
	 * 
	 * @return true or false
	 */
	public boolean isSingleton();

	/**
	 * determines if schemas are supported from the database system
	 * 
	 * @return true or false
	 */
	public boolean isSchemaSupported();

	/**
	 * determines if schemas should be automatically created when needed in the database.
	 * 
	 * @return true or false
	 */
	public boolean autoCreateSchemata();

	/**
	 * explicitly commits all changes done via this connection
	 * 
	 * @throws ComponentRuntimeException
	 */
	public void commit() throws ComponentRuntimeException;

	/**
	 * get the fetch Mode of the connection, the possible values are full or buffered
	 * 
	 * @throws ComponentRuntimeException
	 */
	public FetchModes getFetchMode() throws ComponentRuntimeException;

	/**
	 * check whether to allow this connection to be used in RelationalSP load
	 * 
	 * @return
	 */
	public boolean allowInRelationalSP();

	public int getMaxInStatement();

	public boolean checkDrop(boolean doDrop);

	public String getPersistorClassName();

	public String getDefaultSchema();

	/**
	 * gets the connection object from the JDBC Driver Manager
	 * 
	 * @param the      JDBC connectionString
	 * @param user
	 * @param password
	 * @return the connection object
	 * @throws java.sql.SQLException
	 */
	public java.sql.Connection getConnectionFromDriver(String connectionString, String user, String password) throws java.sql.SQLException;

	public boolean hasTransientStore();

	public Properties getConnectionParameters();

}
