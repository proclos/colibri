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

package com.proclos.etl.core.util;

import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.List;

import com.proclos.etl.core.aliases.AliasMap;
import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;

public class PersistenceUtil {

	/**
	 * builds a column definition from a ResultSetMetaData
	 * 
	 * @param meta the meta data object
	 * @return the column definition
	 * @throws ComponentRuntimeException if a column can't be read: without it, this column and all after it would be missing
	 */
	public static Row getColumnDefinition(ResultSetMetaData meta) throws ComponentRuntimeException {
		Row columnDefinition = new Row();
		try {
			for (int i = 1; i <= meta.getColumnCount(); i++) {
				Column c = new Column(meta.getColumnName(i));
				c.setValueType(Class.forName(meta.getColumnTypeName(i)));
				columnDefinition.addColumn(c);
			}
		} catch (SQLException | ClassNotFoundException e) {
			throw new ComponentRuntimeException("Column " + (columnDefinition.size() + 1) + " of the result can't be read: " + Errors.describe(e), e);
		}
		return columnDefinition;
	}

	public static Row getColumnDefinition(String[] columns) {
		return getColumnDefinition(new AliasMap(), columns);
	}

	public static Row getColumnDefinition(List<String> columnNames) {
		return getColumnDefinition(columnNames.toArray(new String[columnNames.size()]));
	}

	/**
	 * builds a column definition from an array of column names
	 * 
	 * @param columns array of column names
	 * @param map     an AliasMap to use the names from as overlay to the names of the string.
	 * @return the column definition
	 */
	public static Row getColumnDefinition(IAliasMap map, String[] columns) {
		Row columnDefinition = new Row();
		for (int i = 0; i < columns.length; i++) {
			Column c = new Column(map.getAlias(i + 1, columns[i]));
			columnDefinition.addColumn(c);
		}
		return columnDefinition;
	}

	public static UpdateModes getDataPersistenceMode(Modes mode) {
		switch (mode) {
		case CREATE:
			return UpdateModes.sum;
		case ADD:
			return UpdateModes.sum;
		case INSERT:
			return UpdateModes.last;
		case UPDATE:
			return UpdateModes.sum;
		case DELETE:
			return UpdateModes.first;
		default:
			return UpdateModes.first;
		}
	}

}
