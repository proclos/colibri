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
import com.proclos.etl.core.util.SQLUtil;

public class DeleteModule extends PersistenceModule {

	private Connection connection;

	public DeleteModule(Connection connection) {
		this.connection = connection;
	}

	public PreparedStatement createStatement(String persistentName, List<String> names) throws ComponentRuntimeException {
		String where = SQLUtil.getPrepearedWhereCondition(names);
		String sql = "delete from " + persistentName + where;

		try {
			PreparedStatement statement = connection.prepareStatement(sql);
			addStatement(persistentName, statement);
			return statement;
		} catch (SQLException e) {
			throw new ComponentRuntimeException("Failed to prepare delete statement for table " + persistentName + ": " + Errors.describe(e), e);
		}
	}

	public String createStatement(String persistentName, List<String> names, List<String> values, List<Integer> lengths) throws ComponentRuntimeException {
		String sql = "delete from " + persistentName;
		if (values.size() > 0)
			return sql + " where " + SQLUtil.getWhereCondition(names, values, lengths, Integer.MAX_VALUE);
		else
			return sql;
	}

}
