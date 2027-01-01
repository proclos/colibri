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

package com.proclos.etl.core.source.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.Row;

class TableProcessorTest {

	/** A result whose second row has a value that can't be read, like a date of 0000-00-00. */
	private static ResultSet unreadableInRow2(ResultSet rs) {
		return (ResultSet) Proxy.newProxyInstance(TableProcessorTest.class.getClassLoader(), new Class<?>[] { ResultSet.class }, (p, method, args) -> {
			if ("getObject".equals(method.getName()) && rs.getRow() == 2 && Integer.valueOf(2).equals(args[0])) {
				throw new SQLException("Zero date value prohibited");
			}
			try {
				return method.invoke(rs, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		});
	}

	@Test
	void anUnreadableValueIsEmptyNotTheOneOfTheRowBefore() throws Exception {
		try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:unreadable"); Statement statement = connection.createStatement()) {
			TableProcessor rows = new TableProcessor(null, unreadableInRow2(statement.executeQuery("select * from (values (1, 10), (2, 20), (3, 30)) t(id, amount)")), true);
			rows.initialize();
			Row row = rows.next();
			assertEquals(10, row.getColumn(1).getValue());
			row = rows.next();
			assertEquals(2, row.getColumn(0).getValue());
			assertNull(row.getColumn(1).getValue());
			assertEquals(30, rows.next().getColumn(1).getValue());
		}
	}

	@Test
	void longTextsAreReadCompletely() throws Exception {
		try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:clob"); Statement statement = connection.createStatement()) {
			TableProcessor rows = new TableProcessor(null, statement.executeQuery("select cast(repeat('x', 1000000) as clob) as t"), true);
			rows.initialize();
			assertEquals(1_000_000, rows.next().getColumn(0).getValueAsString().length());
		}
	}
}
