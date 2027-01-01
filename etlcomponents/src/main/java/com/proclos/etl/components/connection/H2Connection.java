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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.sql.SQLException;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.NamingUtil;

public class H2Connection extends FilebasedRelationalConnection {

	private static final Logger log = LogManager.getLogger(H2Connection.class);

	public synchronized java.sql.Connection open() throws ComponentRuntimeException {
		java.sql.Connection connection = super.open();
		// CSCHW: Register extension aggregate functions. Registry will fail, if already present.
		try {
			// if(!connection.createStatement().executeQuery("SELECT * FROM INFORMATION_SCHEMA.FUNCTION_ALIASES where ALIAS_NAME='FIRST'").next())
			connection.createStatement()
					.execute("CREATE AGGREGATE IF NOT EXISTS FIRST FOR \"com.proclos.etl.components.connection.extensions.H2AggregateFirst\"");
		} catch (Exception e) {
			log.debug("H2 aggregate FIRST not created: " + Errors.describe(e));
		}
		try {
			// if(!connection.createStatement().executeQuery("SELECT * FROM INFORMATION_SCHEMA.FUNCTION_ALIASES where ALIAS_NAME='LAST'").next())
			connection.createStatement()
					.execute("CREATE AGGREGATE IF NOT EXISTS LAST FOR \"com.proclos.etl.components.connection.extensions.H2AggregateLast\"");
		} catch (Exception e) {
			log.debug("H2 aggregate LAST not created: " + Errors.describe(e));
		}
		return connection;
	}

	@Override
	public boolean checkDrop(boolean doDrop) {
		if (getRelationalMode().equals(JDBCModes.Embedded.toString())) {
			// drop database if needed
			if (isRelative() && getConnectionParameters().getProperty(NamingUtil.internal("drop"), "false").equalsIgnoreCase("true")) {
				if (doDrop) {
					keep(false);
					try {
						if (connection != null && !connection.isClosed()) {
							connection.createStatement().execute("SHUTDOWN IMMEDIATELY");
							connection.close();
						}
					} catch (Exception e) {
						// shutting down before the drop is best effort
					}
					String db = getDatabase();
					FileUtil.delete(db + ".h2.db");
					FileUtil.delete(db + ".mv.db");
					FileUtil.delete(db + ".trace.db");
				}
				return true;
			}
		}
		return false;
	}

	public String getIdentifierQuote() throws ComponentRuntimeException {
		return "\"";
	}

	@Override
	public void dropAllObjects() throws SQLException {

		connection.createStatement().execute("DROP ALL OBJECTS");
	}
}
