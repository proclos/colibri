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
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.SQLException;
import java.sql.Time;
import java.util.Hashtable;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.node.RelationalNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.generic.GenericPersistor;
import com.proclos.etl.core.util.NamingUtil;

public class Oracle extends GenericPersistor {

	// external connection
	private IRelationalConnection connection;

	public Oracle() {
	};

	public Oracle(IConnection connection) {
		setConnection(connection);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {
		if (connection != null) {
			Connection conn = connection.open();
			try {
				PreparedStatement changeSession = conn.prepareStatement("ALTER SESSION SET NLS_NUMERIC_CHARACTERS='.,'");
				changeSession.execute();
			} catch (SQLException e) {
				getLog().warn("Could not change the session parameter NLS_NUMERIC_CHARACTERS, " + e.getMessage());
			}
			return conn;
		}
		return null;
	}

	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "VARCHAR2(4000)");
		lookup.put(Integer.class.getCanonicalName(), "INTEGER");
		lookup.put(Double.class.getCanonicalName(), "FLOAT");
		lookup.put(Float.class.getCanonicalName(), "REAL");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(Time.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(Timestamp.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(BigDecimal.class.getCanonicalName(), "NUMERIC");
		lookup.put(Boolean.class.getCanonicalName(), "BOOLEAN");
		lookup.put(Byte.class.getCanonicalName(), "SMALLINT");
		lookup.put(Short.class.getCanonicalName(), "SMALLINT");
		lookup.put(Long.class.getCanonicalName(), "BIGINT");
		lookup.put(Object.class.getCanonicalName(), "BLOB");
		lookup.put(byte[].class.getCanonicalName(), "BLOB");
		lookup.put("default", "VARCHAR2(4000)");
		return lookup;
	}

	protected void createTemporaryTable(Locator locator, Row columnDefinition) throws ComponentRuntimeException {
		String persistentName = getPersistentName(locator);
		getLog().debug("creating internal table: " + persistentName);
		String generatedKey = null;
		StringBuffer create = new StringBuffer("CREATE GLOBAL TEMPORARY TABLE " + persistentName + " (");
		for (int i = 0; i < columnDefinition.size(); i++) {
			RelationalNode c = columnDefinition.getColumn(i, RelationalNode.class);
			String name = escapeName(c.getName());
			// test for generated key
			if (NamingUtil.internalKeyName().equalsIgnoreCase(c.getName())) {
				create.append(name + " " + getGeneratedKeySyntax() + ",");
				generatedKey = name;
			} else
				create.append(name + " " + getMetadataModule().getDataType(c.getValueType().getCanonicalName(), c.getScale()) + ",");
		}
		create.deleteCharAt(create.length() - 1);
		create.append(")" + "ON COMMIT PRESERVE ROWS");
		Statement statement;

		try {
			// now create new table
			statement = getConnection().createStatement();
			statement.execute(create.toString());
			statement.close();
			commit();
			getLog().debug("Created table " + persistentName + " by " + create.toString());
			// Info messages only in case of Loads but not for internal persistence
			// todo: find better general logic
			if (isLogging)
				getLog().info("Created relational table " + persistentName);
			if (generatedKey != null)
				createInsertTrigger(persistentName, generatedKey);
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to create table " + persistentName + ": " + Errors.describe(e), e);
		}
	}

	public boolean dropTable(Locator locator) throws ComponentRuntimeException {
		if (hasConnection()) { // do not open a new connection for a drop operation, but ignore drop when we are not connected to a db.
			String persistentName = getPersistentName(locator);
			try {
				Statement statement = getConnection().createStatement();
				statement.execute("TRUNCATE TABLE " + persistentName);
				statement.close();
				getConnection().commit();
			} catch (Exception e) {
				getLog().debug("Failed to truncate table " + persistentName + ": " + e.getMessage());
			}
			boolean dropped = super.dropTable(locator);
			try {
				Statement stm = getConnection().createStatement();
				String tName = String.valueOf("counter" + persistentName.hashCode());
				tName = tName.replaceAll("-", "");
				stm.execute("DROP SEQUENCE " + tName + "_sequence");
				stm.execute("DROP TRIGGER " + tName + "_trigger");
				stm.close();
				getConnection().commit();
				return dropped;
			} catch (Exception e) {
				getLog().debug("Failed to drop sequence / trigger for " + persistentName + ": " + e.getMessage());
			}
		}
		return false;
	}

	protected void createInsertTrigger(String persistentName, String columnName) throws ComponentRuntimeException {
		try {
			Statement stm = getConnection().createStatement();

			// get only table Name in case it has a schema appended to it
			// String table_Name = persistentName.substring(persistentName.lastIndexOf('.')+1);
			String tName = String.valueOf("counter" + persistentName.hashCode());
			tName = tName.replaceAll("-", "");
			try {
				stm.execute("DROP SEQUENCE " + tName + "_sequence");
			} catch (SQLException e) {
				getLog().debug("Sequence " + tName + " does not exist. Creating it.");
			}

			stm.execute("CREATE SEQUENCE " + tName + "_sequence START WITH 1 INCREMENT BY 1");
			getLog().debug("CREATE SEQUENCE " + tName + "_sequence START WITH 1 INCREMENT BY 1");
			stm.execute("CREATE OR REPLACE TRIGGER " + tName + "_trigger BEFORE INSERT ON " + persistentName + " FOR EACH ROW BEGIN SELECT " + tName
					+ "_sequence.NEXTVAL INTO :NEW." + columnName + " FROM DUAL; END;");
			getLog().debug("CREATE OR REPLACE TRIGGER " + tName + "_trigger BEFORE INSERT ON " + persistentName + " FOR EACH ROW BEGIN SELECT " + tName
					+ "_sequence.NEXTVAL INTO :NEW." + columnName + " FROM DUAL; END;");
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to create sequence and trigger for " + persistentName + ": " + Errors.describe(e), e);
		}
	}

	protected String getGeneratedKeySyntax() {
		return "NUMBER PRIMARY KEY";
	}

	@Override
	public void setConnection(IConnection connection) {
		if (connection instanceof IRelationalConnection)
			this.connection = (IRelationalConnection) connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return getGeneratedKeySyntax();
	}

}
