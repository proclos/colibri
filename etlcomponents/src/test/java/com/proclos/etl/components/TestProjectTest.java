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

package com.proclos.etl.components;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.execution.ExecutionState;

/** That the test base itself runs projects as colibri does, and that a test sees when something fails. */
class TestProjectTest {

	private static final String CUSTOMERS = table("Customers", "id|name|city", "1|Müller & Co|Wien", "2|\"Anna\"|", "3|a;b|Graz");

	@Test
	void rowsOfASource() throws Exception {
		new TestProject("base-rows", CUSTOMERS).assertRows("extracts.Customers", "id|name|city", "1|Müller & Co|Wien", "2|\"Anna\"|", "3|a;b|Graz");
	}

	@Test
	void aTableIsLoadedAndReadBack() throws Exception {
		TestProject p = new TestProject("base-load", CUSTOMERS, h2("db", "base-load"),
				"<load name=\"Load\" type=\"Relational\"><connection nameref=\"db\"/><source nameref=\"Customers\"/><mode>create</mode><table name=\"customers\"/></load>",
				"<extract name=\"Loaded\" type=\"Relational\"><connection nameref=\"db\"/><query>select \"id\", \"name\" from \"customers\" order by 1</query></extract>");
		p.run("loads.Load");
		p.assertRows("extracts.Loaded", "id|name", "1|Müller & Co", "2|\"Anna\"", "3|a;b");
	}

	@Test
	void filesAreReadAndWritten() throws Exception {
		TestProject.file("base/in.csv", "id;name\n1;Wien\n2;Österreich\n");
		String connection = "<connection name=\"%s\" type=\"File\"><location>FileSystem</location><database>base/%s.csv</database><header>true</header><delimiter>;</delimiter><encoding>UTF-8</encoding></connection>";
		TestProject p = new TestProject("base-files", connection.formatted("in", "in"), connection.formatted("out", "out"),
				"<extract name=\"In\" type=\"File\"><connection nameref=\"in\"/></extract>",
				"<load name=\"Out\" type=\"File\"><connection nameref=\"out\"/><source nameref=\"In\"/><mode>create</mode></load>");
		p.assertRows("extracts.In", "id|name", "1|Wien", "2|Österreich");
		p.run("loads.Out");
		assertTrue(TestProject.read("base/out.csv").contains("Österreich"), TestProject.read("base/out.csv"));
	}

	/** Two views of one source in one run: cached on disk (the engine's own database, here H2) it is read once, else for each. */
	@Test
	void aSourceIsCached() throws Exception {
		String source = "<extract name=\"%s\" type=\"Relational\"><connection nameref=\"db\"/><query>select next value for s as \"n\"</query><cache>%s</cache></extract>";
		String view = "<transform name=\"%s\" type=\"FieldTransform\"><sources><source nameref=\"%s\"/></sources><target><coordinates><coordinate name=\"n\"><input nameref=\"n\"/></coordinate></coordinates></target></transform>";
		String union = "<transform name=\"%s\" type=\"TableUnion\"><sources><source nameref=\"%s\"/><source nameref=\"%s\"/></sources></transform>";
		TestProject p = new TestProject("base-cache", h2("db", "base-cache"),
				"<load name=\"Create\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>create sequence s</query></load>",
				source.formatted("Cached", "disk"), view.formatted("C1", "Cached"), view.formatted("C2", "Cached"), union.formatted("CachedTwice", "C1", "C2"),
				source.formatted("Read", "none"), view.formatted("R1", "Read"), view.formatted("R2", "Read"), union.formatted("ReadTwice", "R1", "R2"));
		p.run("loads.Create");
		List<String> cached = p.rows("transforms.CachedTwice");
		assertEquals(3, cached.size(), cached::toString);
		assertEquals(cached.get(1), cached.get(2));
		List<String> read = p.rows("transforms.ReadTwice");
		assertEquals(3, read.size(), read::toString);
		assertNotEquals(read.get(1), read.get(2));
	}

	@Test
	void variablesReachTheComponents() throws Exception {
		TestProject p = new TestProject("base-variables", "<variable name=\"n\"><default>1</default></variable>", h2("db", "base-variables"),
				"<load name=\"Add\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>create table if not exists t(n int); insert into t values (${n})</query></load>",
				"<job name=\"Job\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Add\"/></executions></job>",
				"<extract name=\"T\" type=\"Relational\"><connection nameref=\"db\"/><query>select n as \"n\" from t order by 1</query></extract>");
		p.run("jobs.Job");
		p.run("jobs.Job", Map.of("n", "7"));
		p.assertRows("extracts.T", "n", "1", "7");
	}

	@Test
	void failuresAreSeen() throws Exception {
		TestProject p = new TestProject("base-failures", CUSTOMERS, h2("db", "base-failures"),
				"<extract name=\"Missing\" type=\"Relational\"><connection nameref=\"db\"/><query>select * from missing</query></extract>",
				"<load name=\"Sql\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>insert into missing values (1)</query></load>",
				"<job name=\"Job\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Sql\"/></executions></job>",
				"<extract name=\"Invalid\" type=\"Relational\"><connection nameref=\"db\"/><nonsense/></extract>");
		assertTrue(p.fails("extracts.Missing").contains("MISSING"));
		assertTrue(p.fails("loads.Sql").contains("MISSING"));
		assertTrue(p.fails("jobs.Job").contains("MISSING"));
		assertTrue(p.fails("extracts.Invalid").contains("nonsense"));
	}

	@Test
	void warningsAreCounted() throws Exception {
		TestProject p = new TestProject("base-warnings", h2("db", "base-warnings"),
				"<load name=\"Sql\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>create table t(n int)</query></load>");
		ExecutionState state = p.run("loads.Sql", Map.of("undeclared", "1"));
		assertEquals(1, state.getWarnings());
	}

	/** A measure is a number unless its type is text, and its empty value becomes 0; with ignoreEmpty the row is left out. */
	@Test
	void normalizationTurnsAnEmptyValueIntoZero() throws Exception {
		String normalize = "<transform name=\"%s\" type=\"TableNormalization\"><sources><source nameref=\"Sales\"/></sources><target><coordinates><coordinate name=\"k\"><input nameref=\"k\"/></coordinate></coordinates>"
				+ "<measures normalize=\"m\" valuename=\"v\"><measure name=\"Jan\"><input nameref=\"Jan\"/></measure><measure name=\"Feb\"><input nameref=\"Feb\"/></measure></measures></target>%s</transform>";
		TestProject p = new TestProject("base-normalization", table("Sales", "k|Jan|Feb", "x|1|2", "y|3|"), normalize.formatted("All", ""),
				normalize.formatted("Filled", "<ignoreEmpty>true</ignoreEmpty>"), normalize.formatted("Text", "").replace("<measure ", "<measure type=\"text\" "));
		p.assertRows("transforms.All", "k|m|v", "x|Jan|1", "x|Feb|2", "y|Jan|3", "y|Feb|0");
		p.assertRows("transforms.Filled", "k|m|v", "x|Jan|1", "x|Feb|2", "y|Jan|3");
		p.assertRows("transforms.Text", "k|m|v", "x|Jan|1", "x|Feb|2", "y|Jan|3", "y|Feb|");
	}
}
