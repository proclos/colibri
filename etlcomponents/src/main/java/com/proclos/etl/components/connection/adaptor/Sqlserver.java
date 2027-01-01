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

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.Hashtable;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.generic.GenericPersistor;

public class Sqlserver extends GenericPersistor {

	// external connection
	private IRelationalConnection connection;

	public Sqlserver() {
	};

	public Sqlserver(IConnection connection) {
		setConnection(connection);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {
		if (connection != null) {
			return connection.open();
		}
		return null;
	}

	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "NVARCHAR(4000)");
		// For SQL Server > 2005: NVARCHAR(MAX) is available as type
		lookup.put(Integer.class.getCanonicalName(), "INT");
		lookup.put(Double.class.getCanonicalName(), "FLOAT");
		lookup.put(Float.class.getCanonicalName(), "REAL");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(Time.class.getCanonicalName(), "TIME(7)");
		lookup.put(Timestamp.class.getCanonicalName(), "DATETIME2"); // DATETIME rounds to 1/300 of a second and begins in 1753
		lookup.put(BigDecimal.class.getCanonicalName(), "DECIMAL(18,?)");
		lookup.put(Boolean.class.getCanonicalName(), "BIT");
		lookup.put(Byte.class.getCanonicalName(), "BINARY(50)");
		lookup.put(Short.class.getCanonicalName(), "SMALLINT");
		lookup.put(Long.class.getCanonicalName(), "BIGINT");
		lookup.put(Object.class.getCanonicalName(), "VARBINARY(8000)");
		lookup.put(byte[].class.getCanonicalName(), "VARBINARY(8000)");
		lookup.put("default", "NVARCHAR(4000)");
		return lookup;
	}

	protected String getGeneratedKeySyntax() {
		return "INT IDENTITY(0,1) NOT NULL";
	}

	@Override
	public void setConnection(IConnection connection) {
		if (connection instanceof IRelationalConnection)
			this.connection = (IRelationalConnection) connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return "int NOT NULL PRIMARY KEY";
	}

}
