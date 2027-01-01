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
import java.sql.Timestamp;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.util.Hashtable;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.hsqldb.Server;
import org.hsqldb.jdbc.JDBCDataSource;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.generic.GenericPersistor;

public class Hsqldb extends GenericPersistor {

	private static final Logger log = LogManager.getLogger(Hsqldb.class);
	public final String persistenceMemory = "MEMORY";
	public final String persistenceDisc = "CACHED";
	// internal server
	private Server hsqlServer;

	// external connection
	private IConnection connection = null;

	public Hsqldb() {
	};

	public Hsqldb(IConnection connection) {
		setConnection(connection);
	}

	public void commit() {
		try {
			Statement statement = getConnection().createStatement();
			statement.execute("COMMIT");
		} catch (Exception e) {
			log.debug("HSQLDB COMMIT statement failed: " + Errors.describe(e));
		}
	}

	protected void createSchemaInternal(String name) throws SQLException, ComponentRuntimeException {
		Statement statement = getConnection().createStatement();
		statement.execute("CREATE SCHEMA " + name + " AUTHORIZATION DBA");
	}

	protected Connection setupConnection() throws ComponentRuntimeException {
		// if external connection is set
		if (connection instanceof IRelationalConnection)
			return ((IRelationalConnection) connection).open();
		// else create an internal connection
		Connection connection = null;
		JDBCDataSource ds = new JDBCDataSource();
		ds.setDatabase("jdbc:hsqldb:hsql://localhost:" + hsqlServer.getPort() + "/internal");
		ds.setUser("sa");
		ds.setPassword("etl");
		try {
			connection = ds.getConnection();
			connection.setAutoCommit(false);
			Statement stm = connection.createStatement();
			stm.execute("SET IGNORECASE TRUE;");
		} catch (Exception e) {
			log.error("Failed to (re-)establish internal connection.");
		}
		return connection;
	}

	/**
	 * Inits Translation Table from java-types to hsqldb data types used in SQL create table statement
	 *
	 */
	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "VARCHAR(32672)");
		lookup.put(Integer.class.getCanonicalName(), "INTEGER");
		lookup.put(Double.class.getCanonicalName(), "DOUBLE");
		lookup.put(Float.class.getCanonicalName(), "DOUBLE");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(Time.class.getCanonicalName(), "TIME");
		lookup.put(Timestamp.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(BigDecimal.class.getCanonicalName(), "NUMERIC(30,?)"); // without a scale it keeps no decimals
		lookup.put(Boolean.class.getCanonicalName(), "BOOLEAN");
		lookup.put(Byte.class.getCanonicalName(), "TINYINT");
		lookup.put(Short.class.getCanonicalName(), "SMALLINT");
		lookup.put(Long.class.getCanonicalName(), "BIGINT");
		lookup.put(Object.class.getCanonicalName(), "OBJECT");
		lookup.put(byte[].class.getCanonicalName(), "BINARY");
		lookup.put("default", "VARCHAR(32672)");
		return lookup;
	}

	public void disconnect() {
		super.disconnect();
		try {
			Statement statement = getConnection().createStatement();
			statement.execute("SHUTDOWN COMPACT");
		} catch (Exception e) {
			// shutting down is best effort
		}
		if (hsqlServer != null) {
			hsqlServer.setErrWriter(null);
			hsqlServer.setLogWriter(null);
		}
	}

	protected String getGeneratedKeySyntax() {
		return "int IDENTITY";
	}

	@Override
	public void setConnection(IConnection connection) {
		this.connection = connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return "INTEGER PRIMARY KEY";
	}

}
