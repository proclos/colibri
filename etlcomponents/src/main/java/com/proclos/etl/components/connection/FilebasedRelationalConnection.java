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

package com.proclos.etl.components.connection;

import java.sql.SQLException;

import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IFilebasedRelationalConnection;
import com.proclos.etl.core.util.FileUtil;

public abstract class FilebasedRelationalConnection extends RelationalConnection implements IFilebasedRelationalConnection {

	protected String getDataDir() {
		return Settings.getInstance().getDataDir();
	}

	@Override
	public String getDatabase() {
		String database = super.getDatabase();
		if (getHost() == null) {
			if (database.startsWith("$")) {
				database = database.substring(1);
			}
			if (!getRelationalMode().equals(JDBCModes.Memory.toString()) && FileUtil.isRelativ(database)) {
				return FileUtil.convertPath(getDataDir() + "/" + database);
			} else {
				return database;
			}
		} else {
			return database;
		}
	}

	public boolean isRelative() {
		return FileUtil.isRelativ(super.getDatabase());
	}

	@Override
	public abstract void dropAllObjects() throws SQLException;

}
