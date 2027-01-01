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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.source.TableSourceConfigurator;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.extract.IRelationalExtract;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.TableSource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;

/**
 * DataSource for a SQL-Backend The following properties have to be specified for creation by the factory: name: the name of the datasource connection: the name of the connection
 * query: the SQL for querying the database.
 * 
 * @author Christian Schwarzinger
 *
 */
public class SQLExtract extends TableSource implements IRelationalExtract {

	private static final Logger log = LogManager.getLogger(SQLExtract.class);

	public SQLExtract() {
		setConfigurator(new TableSourceConfigurator());
	}

	public TableSourceConfigurator getConfigurator() {
		return (TableSourceConfigurator) super.getConfigurator();
	}

	public IRelationalConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IRelationalConnection))
			return (IRelationalConnection) connection;
		throw new ComponentRuntimeException("Relational connection is needed for extract " + getName() + ".");
	}

	protected IProcessor doErrorHandling(Exception e) throws ComponentRuntimeException {
		String errorMessage = Errors.describe(e);
		log.debug("Failed to connect to extract " + getName() + ": " + errorMessage);
		if (e.getClass() == java.sql.SQLException.class && e.getMessage() != null) { // the plain class only, as before (not driver subclasses)
			// the driver's text in brackets, else its first line (before, a message without a newline made substring fail
			// and hid the SQL error behind a StringIndexOutOfBoundsException)
			String m = e.getMessage();
			int open = m.indexOf('['), close = m.indexOf(']', open + 1);
			if (open != -1 && close != -1) {
				errorMessage = m.substring(open + 1, close);
			} else {
				errorMessage = m.lines().findFirst().orElse(m).strip();
			}
			throw new ComponentRuntimeException("Error in SQL Query of extract " + getName() + ": " + errorMessage, e);
		}
		throw new ComponentRuntimeException(errorMessage, e);
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (getAliasMap().isComplete()) {
			// If the AliasMap has an origin for all columns, then use its output description (without calling relational backend)
			return getAliasMap().getOutputDescription();
		}
		String query = getQuerySource();
		log.debug("Query: " + ((query == null) ? "" : query));
		IProcessor processor = null;
		try {
			// Only fetch the header line to get the layout of the data
			processor = getConnection().getProcessor(query, getAliasMap(), true, true, 1);
			Row od = processor.getOutputDescription();
			return od;
		} catch (Exception e) {
			return doErrorHandling(e).current();
		} finally {
			if (processor != null)
				processor.close();
		}
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		String query = getQuerySource();
		log.debug("Query: " + ((query == null) ? "" : query));
		IProcessor restricted = getRestrictedProcessor(query, size);
		if (restricted != null) {
			return restricted;
		}
		try {
			IProcessor processor = initProcessor(getConnection().getProcessor(query, getAliasMap(), false, true, size), Facets.OUTPUT);
			processor.current().setAliases(getAliasMap());
			return processor;
		} catch (Exception e) {
			return doErrorHandling(e);
		}
	}

	/**
	 * With the filter of a data request: the query restricted by what the database can evaluate of the filter, so
	 * that it does not deliver rows the engine drops anyway. Null if there is nothing to pass on, or if the
	 * database does not accept the restricted query; the engine then filters all rows of the query itself. Not
	 * for a cached source, whose cache has to hold all rows, and not with renamed columns.
	 */
	private IProcessor getRestrictedProcessor(String query, int size) {
		try {
			if (getDataFilter() == null || isCached() || !getAliasMap().isEmpty()) {
				return null;
			}
			String restrictedQuery = getDataFilter().restrictQuery(query);
			if (restrictedQuery == null) {
				return null;
			}
			IProcessor processor = initProcessor(getConnection().getProcessor(restrictedQuery, getAliasMap(), false, true, size), Facets.OUTPUT);
			processor.current().setAliases(getAliasMap());
			log.info("Filter passed on to the database: " + getDataFilter().toSqlCondition());
			return processor;
		} catch (Exception e) {
			log.info("Filter not passed on to the database: " + e.getMessage());
			return null;
		}
	}

	public String getSQLQuery() throws ComponentRuntimeException {
		return getQuerySource();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			if (getConnection() instanceof IFileConnection && !(this instanceof FileExtract)) {
				throw new InitializationException("File connections can only be used in extracts from type \"File\"");
			}
		} catch (ComponentRuntimeException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
