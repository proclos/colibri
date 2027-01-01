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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.proclos.etl.components.connection.adaptor.H2;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

/** What a load does with a table that may be there already. */
class ExistingTableTest {

	private static int count(Connection connection, String table) throws Exception {
		try (Statement s = connection.createStatement(); ResultSet r = s.executeQuery("select count(*) from \"" + table + "\"")) {
			r.next();
			return r.getInt(1);
		}
	}

	@Test
	void aTableThatCantBeReadIsNotReplaced() throws Exception {
		Connection connection = DriverManager.getConnection("jdbc:h2:mem:existing;DB_CLOSE_DELAY=-1");
		connection.setAutoCommit(false);
		try (Statement s = connection.createStatement()) {
			s.execute("create table \"T\"(\"a\" varchar(10))");
			s.execute("insert into \"T\" values('1'),('2'),('3')");
		}
		connection.commit();
		boolean[] timeout = { true };
		H2 h2 = new H2() {
			@Override
			protected Connection setupConnection() {
				return connection;
			}

			@Override
			public IProcessor getQueryResult(Locator locator, String query, int size) throws ComponentRuntimeException {
				if (timeout[0]) {
					throw new ComponentRuntimeException("canceling statement due to timeout");
				}
				return super.getQueryResult(locator, query, size);
			}
		};
		Row columns = new Row();
		columns.addColumn(ColumnNodeFactory.getInstance().createRelationalNode("a", null));

		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, () -> h2.getTable(table("T"), columns));
		assertTrue(e.getMessage().contains("canceling statement due to timeout"), e.getMessage());
		assertEquals(3, count(connection, "T"));

		timeout[0] = false;
		h2.getTable(table("T"), columns);
		assertEquals(3, count(connection, "T"));
		h2.getTable(table("N"), columns); // one that isn't there is created
		assertEquals(0, count(connection, "N"));
	}

	private static Locator table(String name) {
		Locator locator = new Locator().add("p").add("loads").add(name);
		locator.setPersistentTable(name);
		locator.setPersistentSchema(null);
		locator.setUseContextAsDefaultSchema(false);
		return locator;
	}

	private static String load(String name, String mode) {
		return "<load name='" + name + "' type='Relational'><connection nameref='db'/><source nameref='New'/><mode>" + mode + "</mode><table name='target'/></load>";
	}

	@Test
	void insertCreatesTheTableAndExtendsIt() throws Exception {
		TestProject p = new TestProject("ExistingTable", TestProject.h2("db", "existing2"), TestProject.table("New", "id|name", "1|a", "2|b"),
				load("Insert", "insert"), load("Update", "update"),
				"<extract name='Target' type='Relational'><connection nameref='db'/><query>select * from \"target\"</query></extract>");
		p.run("loads.Insert");
		p.run("loads.Insert");
		p.assertRows("extracts.Target", "id|name", "1|a", "2|b", "1|a", "2|b");
		p.run("loads.Update");
		p.assertRows("extracts.Target", "id|name", "1|a", "2|b");
	}

	@Test
	void anUnknownColumnTypeIsReportedOnce() throws Exception {
		TestProject p = new TestProject("UnknownType", TestProject.h2("db", "types"),
				"<load name='Create' type='RelationalSQL'><connection nameref='db'/><query>create table src(u uuid); insert into src select random_uuid() from system_range(1,50)</query></load>",
				"<extract name='New' type='Relational'><connection nameref='db'/><query>select u from src</query></extract>", load("Copy", "create"),
				"<extract name='Target' type='Relational'><connection nameref='db'/><query>select count(*) as n from \"target\"</query></extract>");
		p.run("loads.Create");
		List<String> warnings = p.warnings("loads.Copy");
		assertEquals(1, warnings.size(), String.join("\n", warnings));
		p.assertRows("extracts.Target", "N", "50");
	}
}
