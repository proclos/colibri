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

import java.io.File;
import java.sql.SQLException;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.NamingUtil;

public class SqliteConnection extends FilebasedRelationalConnection {

	protected String getConnectionString(String parameter) {
		String connectionString = getProtocol();
		if (getHost() != null)
			connectionString += "//" + getHost();
		if (getPort() != null)
			connectionString += ":" + getPort();
		if (getHost() != null)
			connectionString += "/";
		connectionString += getDatabase();
		if (parameter.length() > 0) {
			connectionString += "?" + parameter.replace(';', '&');
		}
		return connectionString;
	}

	public String getConnectionUrl() throws ComponentRuntimeException {
		String url = super.getConnectionUrl();
		return url;
	}

	protected String getRelationalMode() {
		return JDBCModes.Embedded.toString();
	}

	@Override
	public boolean checkDrop(boolean doDrop) {
		if (isRelative() && getConnectionParameters().getProperty(NamingUtil.internal("drop"), "false").equalsIgnoreCase("true")) {
			if (doDrop) {
				super.checkDrop(doDrop);
				FileUtil.deleteInDirectory(new File(getDataDir()), "[\\w\\s-\\d]+.db$");
				FileUtil.deleteInDirectory(new File(getDataDir()), "[\\w\\s-\\d]+journal$");
			}
			return true;
		}
		return false;
	}

	@Override
	public void dropAllObjects() throws SQLException {

	}

}
