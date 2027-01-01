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

package com.proclos.etl.components.connection;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

import org.apache.logging.log4j.LogManager;

public class SQLServerConnection extends RelationalConnection {

	private static final Logger log = LogManager.getLogger(SQLServerConnection.class);

	protected String getConnectionString(String parameter) {
		String connectionString = getProtocol();
		if (getHost() != null)
			connectionString += "//" + getHost();
		if (getPort() != null)
			connectionString += ":" + getPort();
		if (getHost() != null)
			connectionString += ";database=";
		connectionString += getDatabase();
		if (parameter.length() > 0) {
			connectionString += ";" + parameter;
		}
		return connectionString;
	}

	public java.sql.Connection getConnectionFromDriver(String connectionString, String user, String password) throws SQLException {
		String integratedSecurity = (String) getConnectionParameters().get("integratedSecurity");
		if ((integratedSecurity != null && integratedSecurity.equals("true"))
				|| ((user == null || user.isEmpty()) && (password == null || password.isEmpty()))) {
			if (integratedSecurity != null)
				log.info("Using windows authentication for connection " + getName()
						+ ", make sure to add the required \"sqljdbc_auth.dll\" to your system path.");
			return DriverManager.getConnection(connectionString);
		} else {
			return super.getConnectionFromDriver(connectionString, user, password);
		}
	}

	public Statement createStatement(int size) throws SQLException, ComponentRuntimeException {
		Statement statement;
		switch (getFetchMode()) {
		case BUFFERED: {
			getConnectionParameters().setProperty("responseBuffering", "adaptive");
			statement = open().createStatement();
			break;
		}
		default: {
			getConnectionParameters().setProperty("responseBuffering", "full");
			statement = open().createStatement();
		}
		}
		if (size != 0)
			statement.setMaxRows(size);
		return statement;
	}

	public IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size) throws ComponentRuntimeException {
		// done because of ticket 19722, setMaxRows does cause that no data comes for some stored procedures
		if (query.trim().toLowerCase().startsWith("exec")) {
			IProcessor processor = super.getProcessor(query, aliasMap, onlyHeader, ignoreInternalKey, 0);
			processor.setLastRow(size);
			return processor;
		} else {
			return super.getProcessor(query, aliasMap, onlyHeader, ignoreInternalKey, size);
		}
	}

	public boolean allowInRelationalSP() {
		return true;
	}

}
