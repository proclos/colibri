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

import java.sql.Connection;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface for generalized operations on persistence back-ends. The persistence back-end is used to export data to relational databases or internally store intermediate results
 * in a temporary database (found in ./db/etl_temporary) for later access. The persistence back-end is NOT intended to be used for the storage of permanent internal ETLServer data.
 * For this purpose the JPA Interface (implemented by Hibernate) is used. The database created therefore is ./db/etl_persistence.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IPersistence {

	/**
	 * Gets the SQL Connection to the persistence database server.
	 * 
	 * @return the SQL Connection
	 */
	public Connection getConnection() throws ComponentRuntimeException;

	/**
	 * Commits all changes done to the persistence layer. Necessary if the persistence layer has auto-commit disabled, does not support it or used PreparedStatements on the object have
	 * to be closed explicitly.
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component
	 */
	public void commit(Locator locator) throws ComponentRuntimeException;

	/**
	 * Gets an escaped version of a name. Certain database back-ends have reserved words, that can conflict with names chosen by the user in project definition files. Thus all names
	 * should be escaped by default. Unfortunately escaping of names is - like many other things concerning database - vendor specific.
	 * 
	 * @param name the name to be escaped
	 * @return the escaped name.
	 * @throws ComponentRuntimeException
	 */
	public String escapeName(String name) throws ComponentRuntimeException;

	/**
	 * Inserts a {@org.proclos.etlcore.node.Row} of {@org.proclos.etlcore.node.IColumn Columns} holding data into the persistence layer.
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component providing the data. Target schema and table- name is
	 *                determined from the locator.
	 * @param row     the row holding the data columns.
	 */
	public void insert(Locator locator, Row row) throws ComponentRuntimeException;

	/**
	 * Deletes the data held by the {@org.proclos.etlcore.node.Row} of {@org.proclos.etlcore.node.IColumn Columns} from the persistence layer. Data must be an exact match to be
	 * deleted. Otherwise nothing is deleted.
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component providing the data. Target schema and table- name is
	 *                determined from the locator.
	 * @param row     the row holding the data columns.
	 */
	public void delete(Locator locator, Row row, boolean useBatch) throws ComponentRuntimeException;

	/** Deletes all rows of a table and commits, in the quickest way that has the effect of a delete. */
	public void clear(Locator locator) throws ComponentRuntimeException;

	/**
	 * Fills an existing table with data from a Processor. The data from the processor must match the table, which always is guaranteed, when {@link #createTable(Locator, Row)} was
	 * called first with the same locator.
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component providing the data. Target schema and table- name is
	 *                determined from the locator.
	 * @param rows    the Processor delivering the data to be persisted.
	 * @param append  append to existing data or recreate with actual data only
	 */
	public void populate(Locator locator, IProcessor rows, boolean append) throws ComponentRuntimeException;

	/**
	 * Creates a table according to the specification of a Row defining its structure. If the table exists, it is dropped and recreated.
	 * 
	 * @param locator          the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component providing the data. Target schema and table- name
	 *                         is determined from the locator.
	 * @param columnDefinition the Row serving for the definition of the column names and column data types of the table.
	 * @return a PreparedStatement object capable of inserting single lines of data into the table.
	 */
	public void createTable(Locator locator, Row columnDefinition, boolean temporary) throws ComponentRuntimeException;

	/**
	 * Gets a table according to the specification of a Row defining its structure. If the table does not exist, it is created.
	 * 
	 * @param locator          the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component providing the data. Target schema and table- name
	 *                         is determined from the locator.
	 * @param columnDefinition the Row serving for the definition of the column names and column data types of the table.
	 * @return a PreparedStatement object capable of inserting single lines of data into the table.
	 */
	public void getTable(Locator locator, Row columnDefinition) throws ComponentRuntimeException;

	/**
	 * Drops a table
	 * 
	 * @param locator Target schema and table- name is determined from the locator
	 */
	public boolean dropTable(Locator locator) throws ComponentRuntimeException;

	/**
	 * renames a table or copies its data if renaming is not supported by implementing backend.
	 * 
	 * @param source              the locator specifying the source name and schema
	 * @param target              the locator specifying the destination table name and schema
	 * @param columnDefinition    the columns to copy, if renaming is not supported
	 * @param recreateEmptySource if true, the source table is recreated (empty).
	 * @throws ComponentRuntimeException
	 */
	public void renameTable(Locator source, Locator target, Row columnDefinition, boolean recreateEmptySource) throws ComponentRuntimeException;

	/**
	 * copies table data from source to target. The target table will be created.
	 * 
	 * @param source           the locator specifying the source name and schema
	 * @param target           the locator specifying the destination table name and schema
	 * @param columnDefinition the columns to copy
	 * @throws ComponentRuntimeException
	 */
	public void copyTable(Locator source, Locator target, Row columnDefinition, boolean temporary) throws ComponentRuntimeException;

	/**
	 * Gets data from the persistence layer querying the target table with a query.
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component reading the data. Target schema and table- name is
	 *                determined from the locator.
	 * @param query   the SQL query string. Please note, that the fields and table name must follow the escape strategy applied at table creation time.
	 * @param size    the number of lines to return. Zero for all lines.
	 * @return The processor holding the data.
	 */
	public IProcessor getQueryResult(Locator locator, String query, int size) throws ComponentRuntimeException;

	/**
	 * Gets data from the persistence layer querying the whole table (select * ...)
	 * 
	 * @param locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component reading the data. Target schema and table- name is
	 *                determined from the locator.
	 * @param size    the number of lines to return. Zero for all lines.
	 * @return The processor holding the data.
	 */
	public IProcessor getTableResult(Locator locator, int size) throws ComponentRuntimeException;

	/**
	 * Gets the persistent name of a component (schema and table) by its locator. This name should be used as the 'from' token in a query statement when using
	 * {@link #getQueryResult(Locator, String, int)}. The appropriate escaping mechanism of the underlying backend is applied.
	 * 
	 * @param locator locator the {@link com.proclos.etl.core.component.Locator} holding the addressing information of the component. Target schema and table- name is determined from
	 *                the locator.
	 * @return the persistent name of the object
	 */
	public String getPersistentName(Locator locator) throws ComponentRuntimeException;

	/**
	 * Enables or disables the identifier escaping mechanism used by the back-end to escape field names, table names and schema names. Default is true.
	 * 
	 * @param usePlain escape if true. Do not escape, when false.
	 */
	public void setPlainNames(boolean usePlain);

	public void close();

	/**
	 * Disconnects from the underlying back-end.
	 */
	public void disconnect();

	public void setBulkSize(int bulkSize);

	public void setLogging(boolean isLogging);

	public void setConnection(IConnection connection);

	public String linkPersistence(ISource target, ISource source, IProcessor sourceProcessor, String tableQuery) throws ComponentRuntimeException;

	public String getAggregateName(String aggregateName, String columnName);

	/** Why rows given to this store are missing in it (the first reason), null when all were written. */
	public default String getFailure() {
		return null;
	}

}
