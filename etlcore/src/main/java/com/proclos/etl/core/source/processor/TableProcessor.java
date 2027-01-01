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

package com.proclos.etl.core.source.processor;

import com.proclos.etl.core.util.Errors;

import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Executor;
import io.opentelemetry.context.Context;

import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.TypeConversionUtil;

/**
 *
 * @author Christian Schwarzinger
 *
 */
public class TableProcessor extends Processor {

	private ResultSet rs;
	private Row row = new Row();
	private Statement statement;
	private ResultSetMetaData meta;
	private boolean ignoreInternalKey = true;
	private IAliasMap map;
	private String query;
	private HashMap<Integer, Integer> columnMapping = new HashMap<Integer, Integer>();

	private static final Logger log = LogManager.getLogger(TableProcessor.class);

	public TableProcessor(IAliasMap map, ResultSet rs, boolean ignoreInternalKey) {
		this.ignoreInternalKey = ignoreInternalKey;
		this.rs = rs;
		this.map = map;
	}

	public TableProcessor(IAliasMap map, Statement statement, String query, boolean ignoreInternalKey) {
		this.ignoreInternalKey = ignoreInternalKey;
		this.statement = statement;
		this.map = map;
		this.query = query;
	}

	private String getColumnName(String name, int pos, IAliasMap map) {
		if (name == null || name.isEmpty())
			return map.getAlias(pos, "column" + pos);
		return name;
	}

	private boolean isValidColumn(String name) {
		// if (isIgnoreInternalKey() && (NamingUtil.internalKeyName().equals(name) || NamingUtil.internalHibernateKeyName().equals(name)))
		if (isIgnoreInternalKey() && NamingUtil.internalKeyName().equals(name))
			return false;
		else
			return true;
	}

	protected void init(IAliasMap map, ResultSetMetaData meta) throws Exception {
		if (map == null)
			map = new AliasMap();
		for (int i = 1; i <= meta.getColumnCount(); i++) {
			String name = "";
			try {
				name = meta.getColumnLabel(i);
			} catch (Exception e) {
				// no label: the column keeps an empty name, as before
			}
			if (name.isEmpty())
				name = meta.getColumnName(i);
			if (isValidColumn(name)) {
				RelationalNode c = ColumnNodeFactory.getInstance().createRelationalNode(getColumnName(name, i, map), null);
				try {
					if (!meta.getColumnClassName(i).equals(Object.class.getCanonicalName()))
						c.setValueType(Class.forName(meta.getColumnClassName(i)));
					else
						c.setValueType(TypeConversionUtil.convertSqlTypetoJavaClass((meta.getColumnType(i))));
				} catch (Exception w) {
					c.setValueType(null);
				}
				// Sets the scale parameter which represents the number of digits to the right of the decimal point if available
				try {
					c.setScale(meta.getScale(i));
				} catch (Exception w) {
					c.setScale(0);
				}

				// in case there is already a column with the same name (which is OK in some databases, and where statement such "select col1 as col2 .." is not supported by the driver)
				// the name then should be changed
				if (row.getColumn(c.getName()) != null) {
					String newName = c.getName() + "_Column_" + i;
					log.info("Duplicate column name " + c.getName() + " in source " + getName() + ". It is renamed to " + newName);
					c.setName(newName);
				}
				row.addColumn(c);
				columnMapping.put(row.indexOf(c), i);
			}
		}
		row.setAliases(map);
	}

	protected ResultSet getResult() throws Exception {
		if (rs == null) {
			rs = statement.executeQuery(query);
		}
		return rs;
	}

	protected boolean fillRow(Row row) throws Exception {
		boolean hasData = getResult().next();
		if (hasData) { // set the data is there is one
			for (int i = 0; i < row.size(); i++) {
				Object value = null;
				String field = null;
				try {
					field = row.getColumn(i).getName();
					value = getResult().getObject(columnMapping.get(i));
					// for ODBC driver with Unicode types getObject() returns NULL due to a JDBC/ODBC bridge driver issue. getString() has to be called explicitly
					if (value == null && row.getColumn(i).getValueType().equals(String.class)) {
						try {
							value = getResult().getString(columnMapping.get(i));
						} catch (Exception e2) {
							log.debug("Failed to get String value " + value + " for field " + field + " of source " + getName() + ": " + e2.getMessage());
						}
					}
					if (value instanceof Clob) {
						Clob lob = (Clob) value;
						value = lob.getSubString(1, (int) Math.min(lob.length(), Integer.MAX_VALUE));
					}
					row.getColumn(i).setValue(value);
				} catch (Exception e) {
					row.getColumn(i).setValue(null); // else the column would keep the value of the row before
					log.debug(e.getMessage());
					String validMessage = NamingUtil.reduceLength(NamingUtil.removeAxis2IllegalCharacters(e.getMessage()));
					log.warn("Failed to set Row value " + value + " for field " + field + " of source " + getName() + ": " + validMessage);
				}
			}
		}
		return hasData;
	}

	/**
	 * Gets the actual Row object filled with the current values of the underlying RowSet
	 * 
	 * @return the actual Row
	 */
	protected Row getRow() {
		return row;
	}

	public void deleteRow() throws Exception {
		getResult().deleteRow();
	}

	public boolean isIgnoreInternalKey() {
		return ignoreInternalKey;
	}

	public void setIgnoreInternalKey(boolean ignoreInternalKey) {
		this.ignoreInternalKey = ignoreInternalKey;
	}

	protected ResultSet getResultSet(Statement stmt, String query) throws Exception, SQLException {
		log.debug("Getting result set for: " + query);
		stmt.execute(query);
		boolean found = false;
		ResultSet rs = stmt.getResultSet();
		if (rs != null)
			found = true;

		while (!found && !((stmt.getMoreResults() == false) && (stmt.getUpdateCount() == -1))) {
			ResultSet rsTemp = stmt.getResultSet();
			if (rsTemp != null) {
				rs = rsTemp;
				found = true;
			}
		}
		if (!found) {
			log.debug("SQL Query: " + query);
			throw new Exception("The query was executed successfully, but no result set is returned.");
		}
		log.debug("Got result set for: " + query);
		return rs;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		try {
			if (rs == null) {
				if (!statement.getConnection().getAutoCommit()) {
					statement.getConnection().commit();
				}
				rs = getResultSet(statement, query);
			}
			meta = rs.getMetaData();
			init(map, meta);
		} catch (Exception e) {
			closeResources();
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	private void closeResources() {
		if (rs != null) {
			try {
				rs.close();
			} catch (Exception e) {
				log.warn("Exception while closing the resultset in " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			} catch (Error e) {
				log.warn("Error while closing the resultset in " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
		}
		if (statement != null) {
			try {
				statement.close();
			} catch (Exception e) {
				log.warn("Exception while closing the statement in " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			} catch (Error e) {
				log.warn("Error while closing the resultset in " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
		}
	}

	protected void cancelStatement() {
		try {
			statement.cancel();
		} catch (SQLException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	protected void cleanUp() {
		if (rs == null && statement != null) { // connection is hanging
			ExecutorService executor = Executor.getIoPool();
			try {
				Future<?> future = executor.submit(Context.current().wrap(() -> cancelStatement()));
				try {
					future.get(5, TimeUnit.SECONDS); // allow up to 5 seconds for proper cleanup
				} catch (TimeoutException e1) {
					// closed below, cancelled or not
				} catch (InterruptedException e3) {
					log.error("Statement cancelation has been interupted.");
					Thread.currentThread().interrupt();
				}
			} catch (Exception e) {
				// cancelling the statement is best effort while cleaning up
			} finally {
				statement = null;
			}
		}
		closeResources();
	}

}
