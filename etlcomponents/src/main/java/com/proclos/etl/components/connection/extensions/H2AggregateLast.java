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

package com.proclos.etl.components.connection.extensions;

import java.sql.Connection;
import java.sql.SQLException;
import org.h2.api.AggregateFunction;;

public class H2AggregateLast implements AggregateFunction {

	private Object result = null;

	@Override
	public void add(Object object) throws SQLException {
		if (object != null)
			result = object;
	}

	@Override
	public Object getResult() throws SQLException {
		return result;
	}

	@Override
	public int getType(int[] types) throws SQLException {
		return (types.length > 0) ? types[types.length - 1] : java.sql.Types.VARCHAR;
	}

	@Override
	public void init(Connection arg0) throws SQLException {
		// do nothing here
	}

}
