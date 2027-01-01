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

package com.proclos.etl.components.connection.adaptor;

import com.proclos.etl.core.util.Errors;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.Hashtable;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.generic.GenericPersistor;
import com.proclos.etl.core.util.NamingUtil;

public class Postgres extends GenericPersistor {

	// external connection
	private IRelationalConnection connection;

	public Postgres() {
	};

	public Postgres(IConnection connection) {
		setConnection(connection);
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
		super.fillStatement(statement, column, pos);
	}

	public String escapeName(String name) throws ComponentRuntimeException {
		return usePlainNames() ? name : NamingUtil.escape(name);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {
		if (connection != null) {
			Connection con = connection.open();
			/*
			 * //postgres needed autocommit off. now fixed. cschw, 4.11.13 try { con.setAutoCommit(true); } catch (Exception e) {}
			 */
			return con;
		}
		return null;
	}

	protected void checkCommitBeforeCreate() {
		commit();
	}

	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "TEXT");
		lookup.put(Integer.class.getCanonicalName(), "INT4");
		lookup.put(Double.class.getCanonicalName(), "FLOAT8");
		lookup.put(Float.class.getCanonicalName(), "FLOAT4");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.time.LocalDateTime.class.getCanonicalName(), "TIMESTAMP WITH TIME ZONE");
		lookup.put(Time.class.getCanonicalName(), "TIME");
		lookup.put(Timestamp.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(BigDecimal.class.getCanonicalName(), "FLOAT8");
		lookup.put(BigInteger.class.getCanonicalName(), "INT8");
		lookup.put(Boolean.class.getCanonicalName(), "BOOL");
		lookup.put(Byte.class.getCanonicalName(), "INT2");
		lookup.put(Short.class.getCanonicalName(), "INT2");
		lookup.put(Long.class.getCanonicalName(), "INT8");
		lookup.put(Object.class.getCanonicalName(), "BYTEA");
		lookup.put(byte[].class.getCanonicalName(), "BYTEA");
		lookup.put("default", "TEXT");
		return lookup;
	}

	protected String getGeneratedKeySyntax() {
		return "serial PRIMARY KEY";
	}

	/** From this size on (bytes) truncate is worth its new files and its lock. */
	private static final long TRUNCATE_FROM = 1024 * 1024;

	/**
	 * Truncates large tables: a delete takes long and leaves the space of the rows to the next vacuum. A delete is kept where
	 * truncate would do something else (triggers and rules for deletes, row security, tables with children), where it isn't
	 * allowed (missing right, foreign keys to the table) and where somebody holds the table: truncate needs it alone.
	 */
	@Override
	public void clear(Locator locator) throws ComponentRuntimeException {
		if (!truncate(getPersistentName(locator))) {
			super.clear(locator);
		}
	}

	private boolean truncate(String table) throws ComponentRuntimeException {
		Connection con = getConnection();
		try {
			if (con.getAutoCommit()) {
				return false; // the limit for the lock holds for a transaction
			}
			commit();
			try (PreparedStatement check = con.prepareStatement("select pg_relation_size(c.oid) >= ? and c.relkind = 'r' and not c.relhassubclass and not c.relrowsecurity"
					+ " and not exists (select 1 from pg_trigger t where t.tgrelid = c.oid and not t.tgisinternal and t.tgtype & 8 <> 0)"
					+ " and not exists (select 1 from pg_rewrite r where r.ev_class = c.oid and r.ev_type = '4') from pg_class c where c.oid = to_regclass(?)")) {
				check.setLong(1, TRUNCATE_FROM);
				check.setString(2, table);
				try (ResultSet result = check.executeQuery()) {
					if (!result.next() || !result.getBoolean(1)) {
						return false;
					}
				}
			}
			try (Statement statement = con.createStatement()) {
				statement.execute("SET LOCAL lock_timeout = '1s'");
				statement.execute("TRUNCATE TABLE " + table);
			}
			con.commit();
			log.info("Truncated table " + table + ".");
			return true;
		} catch (SQLException e) {
			log.debug("Table " + table + " is not truncated, its rows are deleted: " + Errors.describe(e));
			try {
				con.rollback();
			} catch (SQLException e2) {
				log.debug("Rollback after a refused truncate: " + Errors.describe(e2));
			}
			return false;
		}
	}

	protected void createSchemaInternal(String name) throws SQLException, ComponentRuntimeException {
		try {
			commit();
			Statement statement = getConnection().createStatement();
			statement.execute("CREATE SCHEMA " + name);
			statement.close();
			commit();
		} catch (SQLException e) {
			getConnection().rollback();
			throw e;
		}
	}

	protected void dropSchemaInternal(String name) throws ComponentRuntimeException {
		Statement statement;
		try {
			commit();
			statement = getConnection().createStatement();
			statement.execute("DROP SCHEMA " + name + " CASCADE");
			statement.close();
			commit();
		} catch (SQLException e) {
			try {
				getConnection().rollback();
			} catch (SQLException e1) {
				e.addSuppressed(e1); // the first error is the reason
			}
			log.debug("Failed to drop schema " + name + ": " + e.getMessage());
		}
	}

	public void renameTable(Locator source, Locator target, Row columnDefinition, boolean recreateEmptySource) throws ComponentRuntimeException {
		String sourceName = getPersistentName(source);
		String targetName = escapeName(target.getPersistentTable());
		closeStatements(target);
		commit();
		try (Statement stm = getConnection().createStatement()) { // both or nothing: a crash in between left no table until the next load
			stm.execute("DROP TABLE IF EXISTS " + getPersistentName(target));
			stm.execute("ALTER TABLE " + sourceName + " RENAME TO " + targetName);
			commit();
		} catch (SQLException e) {
			try {
				getConnection().rollback();
			} catch (SQLException e1) {
				e.addSuppressed(e1); // the first error is the reason
			}
			throw new ComponentRuntimeException("Table " + target.getPersistentTable() + " can't be replaced by " + source.getPersistentTable() + ": " + Errors.describe(e), e);
		}
		if (recreateEmptySource)
			createTable(source, columnDefinition, false);
	}

	@Override
	public void setConnection(IConnection connection) {
		if (connection instanceof IRelationalConnection) {
			this.connection = (IRelationalConnection) connection;
		}

	}

	@Override
	protected String getPrimaryKeySyntax() {
		return "INTEGER PRIMARY KEY";
	}

	public String getAggregateName(String aggregateName, String columnName) {
		if (aggregateName.equalsIgnoreCase("none"))
			return columnName;
		else if (aggregateName.equalsIgnoreCase("group_concat"))
			return "string_agg" + "(DISTINCT CAST(" + columnName + " as TEXT),',') as " + columnName;
		else if (aggregateName.equalsIgnoreCase("first") || aggregateName.equalsIgnoreCase("last"))
			// in the order the rows were written: the grouping, or a sorted aggregate beside this one, reads them in another
			return aggregateName + "(" + columnName + " ORDER BY ctid) as " + columnName;
		else
			return aggregateName + "(" + columnName + ") as " + columnName;
	}

}
