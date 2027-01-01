/*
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

public class OracleConnection extends RelationalConnection {

	protected String getConnectionString(String parameter) {
		String connectionString = getProtocol();
		connectionString += "@";
		if (getHost() != null)
			connectionString += getHost();
		if (getPort() != null)
			connectionString += ":" + getPort();
		if (getHost() != null && getDatabase() != null)
			connectionString += "/";
		if (getDatabase() != null)
			connectionString += getDatabase();
		if (parameter.length() > 0) {
			connectionString += ":" + parameter;
		}
		return connectionString;
	}

	public java.sql.Connection getConnectionFromDriver(String connectionString, String user, String password) throws SQLException {
		try {
			return DriverManager.getConnection(connectionString, user, password);
		} catch (Exception e) {
			// older oracle require this syntax
			connectionString = connectionString.replaceFirst("/" + getDatabase(), ":" + getDatabase());
			return DriverManager.getConnection(connectionString, user, password);
		}
	}

	public boolean isSchemaSupported() {
		return true;
		// todo: Check for Oracle XE which doesn't support Schemas
	}

	@Override
	public int getMaxInStatement() {
		return 1000;
	}

}
