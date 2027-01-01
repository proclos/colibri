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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.Hashtable;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.persistence.generic.GenericPersistor;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;

/**
 * @author khaddadin
 *
 */
public class H2 extends GenericPersistor {

	private IConnection connection;

	public H2() {
	};

	public H2(IConnection connection) {
		setConnection(connection);
	}

	@Override
	protected Connection setupConnection() throws ComponentRuntimeException {

		if (connection instanceof IRelationalConnection)
			return ((IRelationalConnection) connection).open();
		else
			throw new ComponentRuntimeException("H2 connection could not be done.");
	}

	@Override
	protected String getGeneratedKeySyntax() {
		return "INTEGER PRIMARY KEY AUTO_INCREMENT";
	}

	@Override
	protected Hashtable<String, String> getLookUp() {
		Hashtable<String, String> lookup = new Hashtable<String, String>();
		lookup.put(String.class.getCanonicalName(), "CHARACTER VARYING(32672)");
		lookup.put(Integer.class.getCanonicalName(), "INTEGER");
		lookup.put(Double.class.getCanonicalName(), "DOUBLE PRECISION");
		lookup.put(java.util.Date.class.getCanonicalName(), "DATE");
		lookup.put(java.sql.Date.class.getCanonicalName(), "DATE");
		lookup.put(Time.class.getCanonicalName(), "TIME");
		lookup.put(Timestamp.class.getCanonicalName(), "TIMESTAMP");
		lookup.put(BigDecimal.class.getCanonicalName(), "NUMERIC(30,?)");
		lookup.put(Boolean.class.getCanonicalName(), "BOOLEAN");
		lookup.put(Byte.class.getCanonicalName(), "SMALLINT");
		lookup.put(Short.class.getCanonicalName(), "SMALLINT");
		lookup.put(Long.class.getCanonicalName(), "BIGINT");
		lookup.put(BigInteger.class.getCanonicalName(), "BIGINT");
		lookup.put(Float.class.getCanonicalName(), "DOUBLE PRECISION");
		lookup.put(Object.class.getCanonicalName(), "OTHER");
		lookup.put(byte[].class.getCanonicalName(), "VARBINARY");
		lookup.put("default", "CHARACTER VARYING(32672)");
		return lookup;
	}

	protected void createSchemaInternal(String name) throws SQLException, ComponentRuntimeException {

		Statement statement = getConnection().createStatement();
		statement.execute("CREATE SCHEMA IF NOT EXISTS " + name);
		statement.close();

	}

	@Override
	public void setConnection(IConnection connection) {
		this.connection = connection;
	}

	@Override
	protected String getPrimaryKeySyntax() {
		return "INTEGER PRIMARY KEY";
	}

	protected IConnection getETLConnection() {
		return connection;
	}

	/** A string literal of H2's SQL: a quote in a password or a query no longer ends it. */
	static String literal(String value) {
		return value == null ? "''" : "'" + value.replace("'", "''") + "'";
	}

	public String linkPersistence(ISource target, ISource source, IProcessor sourceProcessor, String tableQuery) throws ComponentRuntimeException {
		try {
			target.getStore().getProcessor("select * from " + tableQuery, 1).close(); // test if query resolves in database
			return tableQuery;
		} catch (ComponentRuntimeException e) {
			try {
				String url = source.getStore().getDefinition().getConnection().getConnectionUrl();
				String user = source.getStore().getDefinition().getConnection().getUser();
				String pw = source.getStore().getDefinition().getConnection().getPassword();
				String schema = source.getLocator().getPersistentSchema();
				// remap schema to tablename
				String tableName = NamingUtil.escape((schema == null ? "" : NamingUtil.internal(schema + "_")) + source.getLocator().getPersistentTable(),
						target.getStore().getDefinition().getConnection().getIdentifierQuote());
				target.getStore().getDefinition().getConnection().open().createStatement().execute(
						"CREATE LINKED TABLE IF NOT EXISTS" + tableName + "('', " + literal(url) + ", " + literal(user) + ", " + literal(pw) + ", " + literal(tableQuery)
								+ ") READONLY;");
				return tableName;
			} catch (Exception e1) {
				throw new ComponentRuntimeException(e1);
			}
		}
	}

}
