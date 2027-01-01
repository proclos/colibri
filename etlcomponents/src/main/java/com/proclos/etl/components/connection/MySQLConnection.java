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

import java.sql.SQLException;
import java.sql.Statement;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

public class MySQLConnection extends RelationalConnection {

	protected String getConnectionString(String parametersStr) {
		String connectionString = getProtocol();
		if (getHost() != null)
			connectionString += "//" + getHost();
		if (getPort() != null)
			connectionString += ":" + getPort();
		if (getHost() != null)
			connectionString += "/";
		connectionString += getDatabase() + "?";
		// Initial date values return NULL instead of an Exception
		if (!parametersStr.contains("zeroDateTimeBehavior=")) {
			connectionString += "zeroDateTimeBehavior=convertToNull&";
		}
		if (!parametersStr.contains("serverTimezone=")) {
			connectionString += "serverTimezone=UTC&";
		}
		/*
		 * if (!parametersStr.contains("sessionVariables=")) { connectionString += "sessionVariables=sql_mode='ANSI_QUOTES'&"; }
		 */
		if (!parametersStr.isEmpty()) {
			connectionString += parametersStr.replace(";", "&");
		}
		return connectionString;
	}

	static final int MARIADB_FETCH_SIZE = 500;

	/** The connection type MariaDB: the same class with the MariaDB driver (protocol jdbc:mariadb:). */
	boolean isMariaDB() {
		return getProtocol() != null && getProtocol().startsWith("jdbc:mariadb:");
	}

	public Statement createStatement(int size) throws SQLException, ComponentRuntimeException {
		Statement statement;
		switch (getFetchMode()) {
		case BUFFERED: {
			statement = open().createStatement(java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY);
			// streams the rows: MySQL Connector/J by the special value MIN_VALUE, which MariaDB Connector/J 3 refuses
			// ("invalid fetch size"); it streams with a positive fetch size instead
			statement.setFetchSize(isMariaDB() ? MARIADB_FETCH_SIZE : Integer.MIN_VALUE);
			break;
		}
		default:
			statement = open().createStatement();
		}
		if (size > 50000000)
			statement.setMaxRows(0);
		else
			statement.setMaxRows(size);
		return statement;
	}

	public IProcessor getProcessor(String query, IAliasMap aliasMap, Boolean onlyHeader, Boolean ignoreInternalKey, int size) throws ComponentRuntimeException {
		IProcessor processor = super.getProcessor(query, aliasMap, onlyHeader, ignoreInternalKey, size);
		// In MySQL sql_select_limit does not apply to SELECT statements executed within stored routines
		// so that statement.setMaxRows(size) is ignored
		// Explicit limitation of processor is therefore necessary
		processor.setLastRow(size);
		return processor;
	}

	public boolean isSchemaSupported() {
		return false;
	}

	public boolean allowInRelationalSP() {
		return true;
	}

	/*
	 * public String getIdentifierQuote() { return "`"; }
	 */

}
