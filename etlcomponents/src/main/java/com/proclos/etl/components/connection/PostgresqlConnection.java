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

import com.proclos.etl.core.component.ComponentRuntimeException;

public class PostgresqlConnection extends RelationalConnection {

	// using HOLD_CURSORS_OVER_COMMIT may lead to Java heap space error for huge samples (#21822).
	// It had been introduced to allow reading and writing to the same postgres database with a single connection
	/*
	 * protected Statement createBufferedStatementInternal() throws SQLException, ComponentRuntimeException { return
	 * open().createStatement(java.sql.ResultSet.TYPE_FORWARD_ONLY,java.sql.ResultSet.CONCUR_READ_ONLY,java.sql.ResultSet.HOLD_CURSORS_OVER_COMMIT); }
	 */

	protected String getConnectionString(String parameter) {
		String connectionString = getProtocol();
		if (getHost() != null)
			connectionString += "//" + getHost();
		if (getPort() != null)
			connectionString += ":" + getPort();
		if (getHost() != null)
			connectionString += "/";
		if (getDatabase() != null)
			connectionString += getDatabase();
		if (parameter.length() > 0) {
			connectionString += "?" + parameter.replaceAll(";", "&");
		}
		return connectionString;
	}

	public String getIdentifierQuote() throws ComponentRuntimeException {
		return "\"";
	}

}
