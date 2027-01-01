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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.ResultSet;
import java.sql.Statement;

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

/** A source that fails after some rows: what was stored of it isn't taken for the whole. */
class BrokenOffSourceTest {

	private static String sql(String name, String query) {
		return "<load name='" + name + "' type='RelationalSQL'><connection nameref='db'/><query>" + query + "</query></load>";
	}

	private static String load(String name, String source, String table) {
		return "<load name='" + name + "' type='Relational'><source nameref='" + source + "'/><connection nameref='db'/><mode>create</mode><table name='" + table + "'/></load>";
	}

	/** With failStatus none, the job goes on after a failed step: the next one must not read the short cache. */
	@Test
	void theNextStepReadsTheSourceAgain() throws Exception {
		TestProject p = new TestProject("broken-cache", h2("db", "broken-cache;LAZY_QUERY_EXECUTION=1"), // so the third row fails, not the query
				sql("Create", "create table t(id int, d int); insert into t values (1,1),(2,1),(3,0),(4,1)"), sql("Repair", "update t set d = 1"),
				"<extract name='E' type='Relational'><connection nameref='db'/><query>select id as \"id\", 10/d as \"v\" from t</query><cache>disk</cache></extract>",
				load("First", "E", "first"), load("Second", "E", "second"),
				"<extract name='Result' type='Relational'><connection nameref='db'/><query>select * from \"second\" order by 1</query></extract>",
				"<job name='Job' type='Standard'><failStatus>none</failStatus><executions><execution type='load' nameref='First'/><execution type='load' nameref='Repair'/><execution type='load' nameref='Second'/></executions></job>");
		p.run("loads.Create");
		String reason = p.fails("jobs.Job");
		assertTrue(reason.contains("ivision by zero"), reason);
		p.assertRows("extracts.Result", "id|v", "1|10", "2|10", "3|10", "4|10");
	}

	private static class Numbers extends Processor {
		private final Row row = new Row();
		private final int failAt;
		private int n = 0;

		Numbers(int failAt) {
			this.failAt = failAt;
			row.addColumn(ColumnNodeFactory.getInstance().createRelationalNode("n", null));
		}

		@Override
		protected boolean fillRow(Row r) throws Exception {
			if (++n == failAt) {
				throw new ComponentRuntimeException("row " + n + " can't be read");
			}
			r.getColumn(0).setValue("new" + n);
			return n <= 4;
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

	/** Fail-safe: the former table stays when the new rows aren't all there. */
	@Test
	void aFailSafeTableIsKept() throws Exception {
		new TestProject("broken-failsafe", h2("db", "broken-failsafe"));
		IRelationalConnection connection = (IRelationalConnection) ConfigManager.getInstance().getComponent(Locator.parse("broken-failsafe.connections.db"), IContext.defaultName);
		connection.getContext().setState(new TransientExecutionState(table())); // a run that goes on: without one the table is kept anyway
		assertEquals(4, store(connection, 0));
		String reason = assertThrows(ComponentRuntimeException.class, () -> store(connection, 3)).getMessage();
		assertTrue(reason.contains("row 3 can't be read"), reason);
		assertEquals(4, count(connection));
	}

	private static Locator table() {
		Locator locator = Locator.parse("broken-failsafe.loads.Cube");
		locator.setPersistentSchema("PUBLIC");
		locator.setPersistentTable("numbers");
		return locator;
	}

	private static int store(IRelationalConnection connection, int failAt) throws Exception {
		PersistorDefinition definition = new PersistorDefinition();
		definition.setConnection(connection);
		definition.setLocator(table());
		definition.setMode(Modes.CREATE);
		definition.setFailSave(true);
		definition.setTransientStore(true);
		definition.setId("broken-failsafe-numbers");
		Numbers numbers = new Numbers(failAt);
		numbers.initialize();
		numbers.addPersistor(definition);
		numbers.run();
		return count(connection);
	}

	private static int count(IRelationalConnection connection) throws Exception {
		try (Statement s = connection.open().createStatement(); ResultSet r = s.executeQuery("select count(*) from " + table().getPersistentName("\""))) {
			r.next();
			return r.getInt(1);
		}
	}
}
