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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;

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
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;

/** What a store of rows (drill-through, cache) returns for a selection, and who waits for whom; and the ways a load writes into a table. */
@Timeout(60)
class DatastoreTest {

	private static final List<String> NAMES = List.of("Wien", "O'Neil", "Größe", "a;b", "");

	private static class Rows extends Processor {
		private final Row row = new Row();
		private final int rows;
		private final CountDownLatch goOn;
		private int n = 0;

		/** @param goOn what the second row waits for, may be null */
		Rows(int rows, CountDownLatch goOn) {
			this.rows = rows;
			this.goOn = goOn;
			row.addColumn(ColumnNodeFactory.getInstance().createRelationalNode("Name", null));
			row.addColumn(ColumnNodeFactory.getInstance().createRelationalNode("No", null));
		}

		@Override
		protected boolean fillRow(Row r) throws Exception {
			if (n == 1 && goOn != null) {
				goOn.await();
			}
			r.getColumn(0).setValue(n < NAMES.size() ? NAMES.get(n) : "n" + n);
			r.getColumn(1).setValue(String.valueOf(n));
			return n++ < rows;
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

	private final String project;
	private final IRelationalConnection connection;

	DatastoreTest(TestInfo info) throws Exception {
		project = "store-" + info.getTestMethod().orElseThrow().getName();
		new TestProject(project, h2("db", project));
		connection = (IRelationalConnection) ConfigManager.getInstance().getComponent(Locator.parse(project + ".connections.db"), IContext.defaultName);
		connection.getContext().setState(new TransientExecutionState(locator()));
	}

	private Locator locator() {
		Locator locator = Locator.parse(project + ".loads.Cube");
		locator.setPersistentSchema("PUBLIC");
		locator.setPersistentTable("rows");
		return locator;
	}

	private PersistorDefinition definition() {
		PersistorDefinition definition = new PersistorDefinition();
		definition.setConnection(connection);
		definition.setLocator(locator());
		definition.setMode(Modes.CREATE);
		definition.setId(project);
		return definition;
	}

	private IStore store(int rows) throws Exception {
		Rows source = new Rows(rows, null);
		source.initialize();
		IStore store = source.addPersistor(definition()).getFirst();
		source.run();
		return store;
	}

	private static String read(IProcessor p) throws Exception {
		List<String> result = new ArrayList<>();
		for (Row r = p.next(); r != null; r = p.next()) {
			result.add(r.getColumn("No").getValueAsString());
		}
		p.close();
		return String.join(",", result.stream().sorted().toList());
	}

	private static String read(IStore store, int[] lengths, String columns, String... values) throws Exception {
		return read(store.getFilteredProcessor(columns.split(","), values, lengths, 0));
	}

	@Test
	void theRowsOfASelection() throws Exception {
		IStore store = store(8);
		assertEquals("1", read(store, new int[] { 1 }, "Name", "O'Neil"));
		assertEquals("0,2", read(store, new int[] { 2 }, "Name", "Wien", "Größe"));
		assertEquals("0,3,6", read(store, new int[] { 3 }, "Name", "Wien", "a;b", "n6"));
		assertEquals("0", read(store, new int[] { 1, 2 }, "Name,No", "Wien", "0", "1"));
		assertEquals("0", read(store, new int[] { 1 }, "NAME", "Wien"), "the case of a column's name");
		assertEquals("", read(store, new int[] { 1 }, "Name", "nobody"));
		assertEquals("0,1,2,3,4,5,6,7", read(store.getFilteredProcessor(new String[0], new String[0], new int[0], 0)));
		assertEquals(8, store.getCurrentRowCount());
	}

	@Test
	void theRowsOutsideASelection() throws Exception {
		IStore store = store(8);
		assertEquals("0,2,3,4,5,6,7", read(store, new int[] { -1 }, "Name", "O'Neil"));
		assertEquals("4,5,6,7", read(store, new int[] { -4 }, "No", "0", "1", "2", "3"));
		assertEquals("5", read(store, new int[] { -4, 1 }, "No,Name", "0", "1", "2", "3", "n5"));
	}

	/** Databases take only so many values in one list. */
	@Test
	void moreValuesThanAListTakes() throws Exception {
		IStore store = store(2600);
		String[] values = IntStream.range(50, 2550).mapToObj(String::valueOf).toArray(String[]::new);
		assertEquals(2500, read(store, new int[] { 2500 }, "No", values).split(",").length);
		assertEquals(100, read(store, new int[] { -2500 }, "No", values).split(",").length);
	}

	@Test
	void aPreviewOfTheFirstRows() throws Exception {
		assertEquals(3, read(store(8).getFilteredProcessor(new String[0], new String[0], new int[0], 3)).split(",").length);
	}

	@Test
	void aReaderWaitsUntilAllRowsAreThere() throws Exception {
		CountDownLatch goOn = new CountDownLatch(1);
		CompletableFuture<IStore> begun = new CompletableFuture<>();
		CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> {
			try {
				Rows source = new Rows(5, goOn);
				source.initialize();
				IStore s = source.addPersistor(definition()).getFirst();
				begun.complete(s);
				source.run();
			} catch (Exception e) {
				begun.completeExceptionally(e);
				throw new IllegalStateException(e);
			}
		});
		IStore store = begun.get(20, TimeUnit.SECONDS);
		CompletableFuture<String> reader = CompletableFuture.supplyAsync(() -> {
			try {
				return read(store.getProcessor(0));
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		Thread.sleep(300);
		assertFalse(reader.isDone());
		goOn.countDown();
		writer.get(20, TimeUnit.SECONDS);
		assertEquals("0,1,2,3,4", reader.get(20, TimeUnit.SECONDS));
	}

	@Test
	void aDroppedStore() throws Exception {
		IStore store = store(3);
		store.dropData();
		assertThrows(ComponentRuntimeException.class, () -> store.getProcessor(0));
	}

	private TestProject loads(String... more) throws Exception {
		String name = project + "-loads";
		List<String> xml = new ArrayList<>(List.of(h2("db", name), table("In", "k|v", "a|3", "b|5", "a|1", "a|", "b|7"),
				"<extract name='Out' type='Relational'><connection nameref='db'/><query>select * from \"t\" order by 1</query></extract>"));
		xml.addAll(Arrays.asList(more));
		return new TestProject(name, xml.toArray(String[]::new));
	}

	private static String load(String name, String mode, String table) {
		return "<load name='" + name + "' type='Relational'><source nameref='In'/><connection nameref='db'/><mode>" + mode + "</mode>" + table + "</load>";
	}

	private static String sql(String name, String query) {
		return "<load name='" + name + "' type='RelationalSQL'><connection nameref='db'/><query>" + query + "</query></load>";
	}

	private static String aggregated(String mode) {
		return "<table name='t' aggregate='true'><column nameref='k' mode='key'/><column nameref='v' mode='" + mode + "'/></table>";
	}

	/** An empty text is 0 in a numeric column. */
	@Test
	void everyKindOfAggregation() throws Exception {
		for (String[] c : new String[][] { { "sum", "a|4", "b|12" }, { "min", "a|0", "b|5" }, { "max", "a|3", "b|7" }, { "count", "a|3", "b|2" }, { "avg", "a|1", "b|6" },
				{ "first", "a|3", "b|5" }, { "last", "a|0", "b|7" } }) {
			TestProject p = new TestProject(project + c[0], h2("db", project + c[0]), table("In", "k|v", "a|3", "b|5", "a|1", "a|", "b|7"),
					sql("Prepare", "create table \"t\"(\"k\" varchar(9), \"v\" double precision)"), load("L", "add", aggregated(c[0])),
					"<extract name='Out' type='Relational'><connection nameref='db'/><query>select \"k\", cast(\"v\" as int) as \"v\" from \"t\" order by 1</query></extract>");
			p.run("loads.Prepare");
			p.run("loads.L");
			assertEquals(List.of("k|v", c[1], c[2]), p.rows("extracts.Out"), c[0]);
		}
	}

	/** A column the table doesn't have: the load fails, and the table keeps its rows. */
	@Test
	void aNewColumnDoesNotEmptyTheTable() throws Exception {
		for (String mode : List.of("update", "insert")) {
			TestProject p = new TestProject(project + mode, h2("db", project + mode), table("In", "k|v", "a|3"),
					sql("Prepare", "create table \"t\"(\"k\" varchar(9)); insert into \"t\" values ('old')"), load("L", mode, "<table name='t'/>"),
					"<extract name='Out' type='Relational'><connection nameref='db'/><query>select * from \"t\" order by 1</query></extract>");
			p.run("loads.Prepare");
			String reason = p.fails("loads.L");
			assertEquals(List.of("k", "old"), p.rows("extracts.Out"), mode);
			assertTrue(reason.contains("'v'"), mode + ": " + reason);
		}
	}

	@Test
	void theModesOfALoad() throws Exception {
		TestProject p = loads(sql("Prepare", "create table \"t\"(\"k\" varchar(9), \"v\" double precision, \"more\" int); insert into \"t\" values ('a',3,1),('z',9,2)"),
				load("Insert", "insert", "<table name='t'/>"), load("Update", "update", "<table name='t'/>"), load("Delete", "delete", "<table name='t'><column nameref='k' mode='key'/></table>"),
				load("Create", "create", "<table name='t'/>"));
		p.run("loads.Prepare");
		p.run("loads.Insert");
		assertEquals(8, p.rows("extracts.Out").size());
		p.run("loads.Delete");
		p.assertRows("extracts.Out", "k|v|more", "z|9|2");
		p.run("loads.Update");
		assertEquals(6, p.rows("extracts.Out").size());
		assertEquals("k|v|more", p.rows("extracts.Out").get(0));
		p.run("loads.Create");
		assertEquals("k|v", p.rows("extracts.Out").get(0)); // the table is made anew
	}
}
