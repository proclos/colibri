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
import java.sql.Timestamp;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.util.Hashtable;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.generic.GenericPersistor;

public class Mysql extends GenericPersistor {

	// external connection
	private IRelationalConnection connection;

	public Mysql() {
	};

	public Mysql(IConnection connection) {
		setConnection(connection);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {
		if (connection != null)
			return connection.open();
		return null;
	}

	public String getPersistentName(Locator locator) throws ComponentRuntimeException {
		return escapeName(locator.getPersistentTable());
	}

	protected int getMaxRows() {
		return 50000000;
	}

	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "TEXT");
		lookup.put(Integer.class.getCanonicalName(), "INTEGER");
		lookup.put(Double.class.getCanonicalName(), "DOUBLE");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(Time.class.getCanonicalName(), "TIME");
		lookup.put(Timestamp.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(BigDecimal.class.getCanonicalName(), "NUMERIC(30,?)");
		lookup.put(BigInteger.class.getCanonicalName(), "BIGINT");
		lookup.put(Boolean.class.getCanonicalName(), "CHAR");
		lookup.put(Byte.class.getCanonicalName(), "TINYINT");
		lookup.put(Short.class.getCanonicalName(), "SMALLINT");
		lookup.put(Long.class.getCanonicalName(), "BIGINT");
		lookup.put(Object.class.getCanonicalName(), "VARBINARY");
		lookup.put(byte[].class.getCanonicalName(), "VARBINARY");
		lookup.put("default", "TEXT");
		return lookup;
	}

	protected String getGeneratedKeySyntax() {
		return "int auto_increment not null PRIMARY KEY";
	}

	public void renameTable(Locator source, Locator target, Row columnDefinition, boolean recreateEmptySource) throws ComponentRuntimeException {
		String sourceName = getPersistentName(source);
		String targetName = getPersistentName(target);
		dropTable(target);
		try {
			Statement stm = getConnection().createStatement();
			String sql = "RENAME TABLE " + sourceName + " TO " + targetName;
			stm.execute(sql);
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to copy data from " + source + " to " + "target: " + Errors.describe(e), e);
		}
		if (recreateEmptySource)
			createTable(source, columnDefinition, false);
	}

	@Override
	public void setConnection(IConnection connection) {
		if (connection instanceof IRelationalConnection)
			this.connection = (IRelationalConnection) connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return "int not null PRIMARY KEY";
	}

}
