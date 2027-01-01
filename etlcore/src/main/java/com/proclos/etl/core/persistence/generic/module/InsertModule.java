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

package com.proclos.etl.core.persistence.generic.module;

import com.proclos.etl.core.util.Errors;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;

public class InsertModule extends PersistenceModule {

	private Connection connection;

	public InsertModule(Connection connection) {
		this.connection = connection;
	}

	public PreparedStatement createInsertStatement(String persistentName, List<String> names) throws ComponentRuntimeException {
		StringBuffer fill = new StringBuffer();
		StringBuffer columns = new StringBuffer();
		for (String name : names) {
			columns.append(name + ",");
			fill.append("?,");
		}
		fill.deleteCharAt(fill.length() - 1);
		columns.deleteCharAt(columns.length() - 1);
		String sql = "insert into " + persistentName + " (" + columns.toString() + ") values(" + fill.toString() + ")";
		try {
			PreparedStatement statement = connection.prepareStatement(sql);
			addStatement(persistentName, statement);
			return statement;
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to create insert statement in table " + persistentName + ": " + Errors.describe(e), e);
		}
	}

}
