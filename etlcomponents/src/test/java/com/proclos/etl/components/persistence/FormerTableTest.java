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

package com.proclos.etl.components.persistence;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.impl.TransientExecutionState;
import com.proclos.etl.core.load.ILoad.Modes;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.processor.Processor;

/** The table a load replaces or aggregates into: its former rows survive a load that broke off, also one that was killed. */
class FormerTableTest {

	private static final String TABLE = "\"PUBLIC\".\"numbers\"";

	private static class Numbers extends Processor {
		private final Row row = new Row();
		private final int rows;
		private int n = 0;

		Numbers(int rows) {
			this.rows = rows;
			row.addColumn(ColumnNodeFactory.getInstance().createRelationalNode("n", null));
		}

		@Override
		protected boolean fillRow(Row r) throws Exception {
			if (rows < 0 && n == -rows) {
				throw new ComponentRuntimeException("source broke off");
			}
			r.getColumn(0).setValue("new" + ++n);
			return n <= rows || rows < 0;
		}

		@Override
		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() {
		}

		@Override
		protected void cleanUp() {
		}
	}

	private final IRelationalConnection connection;
	private final String project;

	FormerTableTest(org.junit.jupiter.api.TestInfo info) throws Exception {
		project = "former-" + info.getTestMethod().orElseThrow().getName();
		new TestProject(project, h2("db", project));
		connection = (IRelationalConnection) ConfigManager.getInstance().getComponent(Locator.parse(project + ".connections.db"), IContext.defaultName);
		connection.getContext().setState(new TransientExecutionState(locator())); // a run that goes on
	}

	private Locator locator() {
		Locator locator = Locator.parse(project + ".loads.Cube");
		locator.setPersistentSchema("PUBLIC");
		locator.setPersistentTable("numbers");
		return locator;
	}

	private void sql(String... statements) throws SQLException, ComponentRuntimeException {
		Connection c = connection.open();
		try (Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
		c.commit();
	}

	private List<String> query(String sql) throws SQLException, ComponentRuntimeException {
		List<String> result = new ArrayList<>();
		try (Statement s = connection.open().createStatement(); ResultSet r = s.executeQuery(sql)) {
			while (r.next()) {
				result.add(r.getString(1));
			}
		}
		return result;
	}

	/** @param rows how many come; negative: the source breaks off after them */
	private void failSafe(Modes mode, int rows) throws Exception {
		PersistorDefinition definition = new PersistorDefinition();
		definition.setConnection(connection);
		definition.setLocator(locator());
		definition.setMode(mode);
		definition.setFailSave(true);
		definition.setTransientStore(true);
		definition.setId(project);
		Numbers numbers = new Numbers(rows);
		numbers.initialize();
		numbers.addPersistor(definition);
		numbers.run();
	}

	private String backupName() throws Exception {
		return query("select table_name from information_schema.tables where table_name like '%temporary'").stream().findFirst().orElse(null);
	}

	/** The state a killed run leaves: the former rows under the temporary name, a part of the new ones in the table. */
	private void killedRun(String backupRows) throws Exception {
		sql("create table " + TABLE + " (\"n\" varchar(100))", "insert into " + TABLE + " values ('part')");
		String name = com.proclos.etl.core.util.NamingUtil.escape(TABLE + "#temporary");
		sql("create table \"PUBLIC\"." + name + " (\"n\" varchar(100))");
		if (!backupRows.isEmpty()) {
			sql("insert into \"PUBLIC\"." + name + " values " + backupRows);
		}
	}

	@Test
	void theRowsAKilledRunPutAsideComeBack() throws Exception {
		killedRun("('old1'),('old2')");
		assertThrows(ComponentRuntimeException.class, () -> failSafe(Modes.CREATE, -1));
		assertEquals(List.of("old1", "old2"), query("select \"n\" from " + TABLE + " order by 1"));
		failSafe(Modes.UPDATE, 3);
		assertEquals(List.of("new1", "new2", "new3"), query("select \"n\" from " + TABLE + " order by 1"));
		assertEquals(null, backupName());
	}

	/** Killed before the copy had its rows: the table is still the complete one. */
	@Test
	void anEmptyCopyReplacesNothing() throws Exception {
		killedRun("");
		assertThrows(ComponentRuntimeException.class, () -> failSafe(Modes.CREATE, -1));
		assertEquals(List.of("part"), query("select \"n\" from " + TABLE));
	}

	@Test
	void columnsTheSourceDoesNotHaveComeBackToo() throws Exception {
		sql("create table " + TABLE + " (\"n\" varchar(100), \"note\" varchar(100))", "insert into " + TABLE + " values ('old', 'kept')");
		assertThrows(ComponentRuntimeException.class, () -> failSafe(Modes.UPDATE, -1));
		assertEquals(List.of("kept"), query("select \"note\" from " + TABLE));
	}

	/** A column that is new in the source is no reason to do without the copy. */
	@Test
	void aNewColumnInTheSource() throws Exception {
		sql("create table " + TABLE + " (\"other\" varchar(100))", "insert into " + TABLE + " values ('old')");
		assertThrows(ComponentRuntimeException.class, () -> failSafe(Modes.CREATE, -1));
		assertEquals(List.of("old"), query("select \"other\" from " + TABLE));
		failSafe(Modes.CREATE, 1);
		assertEquals(List.of("new1"), query("select \"n\" from " + TABLE));
	}

	/** The table can't be dropped or copied away: the load says so and leaves it as it is. */
	@Test
	void withoutACopyNothingIsLoaded() throws Exception {
		sql("create table " + TABLE + " (\"n\" varchar(100))", "insert into " + TABLE + " values ('old')", "create view reader as select * from " + TABLE);
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, () -> failSafe(Modes.CREATE, 2));
		assertTrue(e.getMessage().contains("can't be"), e.getMessage());
		assertEquals(null, backupName());
		assertEquals(List.of("old"), query("select \"n\" from " + TABLE));
	}

	private static String aggregate(String key) {
		return "<load name='Sum' type='Relational'><source nameref='In'/><connection nameref='db'/><mode>add</mode><table name='sums' aggregate='true'>"
				+ "<column nameref='k' mode='" + key + "'/><column nameref='v' mode='sum'/></table></load>";
	}

	@Test
	void anUpdateAggregatesTheNewRowsOnly() throws Exception {
		String name = project + "-load";
		TestProject p = new TestProject(name, h2("db", name), table("In", "k|v", "a|1", "b|2", "b|3"), aggregate("key").replace("<mode>add</mode>", "<mode>update</mode>"),
				"<extract name='Out' type='Relational'><connection nameref='db'/><query>select \"k\", cast(\"v\" as int) as \"v\" from \"sums\" order by 1</query></extract>");
		for (int i = 0; i < 2; i++) {
			p.run("loads.Sum");
			p.assertRows("extracts.Out", "k|v", "a|1", "b|5");
		}
	}

	@Test
	void anAggregationThatFailsLeavesTheTable() throws Exception {
		String name = project + "-load";
		TestProject p = new TestProject(name, h2("db", name), table("In", "k|v", "a|1", "b|2", "b|3"), aggregate("key"),
				"<load name='Create' type='RelationalSQL'><connection nameref='db'/><query>create table \"sums\"(\"k\" varchar(10), \"v\" double precision, constraint small check (\"v\" &lt; 9)); insert into \"sums\" values ('a',7),('c',5)</query></load>",
				"<extract name='Out' type='Relational'><connection nameref='db'/><query>select \"k\", cast(\"v\" as int) as \"v\" from \"sums\" order by 1</query></extract>");
		p.run("loads.Create");
		p.run("loads.Sum");
		p.assertRows("extracts.Out", "k|v", "a|8", "b|5", "c|5");
		p.fails("loads.Sum"); // a would be 9
		p.assertRows("extracts.Out", "k|v", "a|8", "b|5", "c|5");
	}
}
