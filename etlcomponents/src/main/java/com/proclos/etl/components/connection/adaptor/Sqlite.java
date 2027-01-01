/*
 * Copyright (C) 2008-2016 Jedox AG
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

import java.io.File;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.Hashtable;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.generic.GenericPersistor;

import org.apache.logging.log4j.LogManager;

/**
 * @author khaddadin
 *
 */
public class Sqlite extends GenericPersistor {

	private IConnection connection;
	private static final Logger log = LogManager.getLogger(Sqlite.class);
	private String dataDir;

	public Sqlite() {
	};

	public Sqlite(IConnection connection) {
		setConnection(connection);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {
		if (connection instanceof IRelationalConnection) {
			Connection conn = ((IRelationalConnection) connection).open();
			File folder = new File(connection.getDatabase()).getAbsoluteFile().getParentFile(); // of this database: its schemas are files beside it
			dataDir = folder == null ? "." : folder.getPath();
			return conn;
		} else
			throw new ComponentRuntimeException("Sqlite connection could not be done.");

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

	protected void dropSchemaInternal(String name) throws ComponentRuntimeException {
		Statement statement;
		try {
			getConnection().setAutoCommit(true);
			statement = getConnection().createStatement();
			statement.execute("DETACH DATABASE " + name);
			statement.close();
			getConnection().setAutoCommit(false);
		} catch (SQLException e) {
			log.debug("Failed to drop schema " + name + ": " + e.getMessage());
		}
	}

	protected void createSchemaInternal(String name) throws SQLException, ComponentRuntimeException {

		getConnection().setAutoCommit(true);
		Statement statement = getConnection().createStatement();
		statement.execute("ATTACH DATABASE \"" + dataDir + File.separatorChar + name + ".db\"" + " AS " + name + ";");
		statement.close();
		getConnection().setAutoCommit(false);
	}

	@Override
	protected String getGeneratedKeySyntax() {
		return "INTEGER PRIMARY KEY ";
	}

	@Override
	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "TEXT");
		lookup.put(Integer.class.getCanonicalName(), "INTEGER");
		lookup.put(Double.class.getCanonicalName(), "REAL");
		lookup.put(java.sql.Date.class.getCanonicalName(), "TEXT");
		lookup.put(java.util.Date.class.getCanonicalName(), "TEXT");
		lookup.put(Time.class.getCanonicalName(), "TEXT");
		lookup.put(Timestamp.class.getCanonicalName(), "TEXT");
		lookup.put(BigDecimal.class.getCanonicalName(), "NUMERIC");
		lookup.put(Boolean.class.getCanonicalName(), "TEXT");
		lookup.put(Byte.class.getCanonicalName(), "INTEGER");
		lookup.put(Short.class.getCanonicalName(), "INTEGER");
		lookup.put(Long.class.getCanonicalName(), "INTEGER");
		lookup.put(Float.class.getCanonicalName(), "REAL");
		lookup.put(Object.class.getCanonicalName(), "TEXT");
		lookup.put(byte[].class.getCanonicalName(), "TEXT");
		lookup.put("default", "TEXT");
		return lookup;
	}

	/** SQLite has no types for dates, times and booleans: they are stored as the texts its own date functions read, not as the driver's milliseconds. */
	@Override
	protected Object toDatabase(Object value) {
		return value instanceof java.util.Date || value instanceof Boolean ? value.toString() : value;
	}

	@Override
	public void setConnection(IConnection connection) {
		this.connection = connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return getGeneratedKeySyntax();
	}
}
