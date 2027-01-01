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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A run that lost data ends as failed because the engine says so, not because somebody counts the errors in its log. */
class FailedRunTest {

	private static final String ROWS = table("Rows", "id|name", "1|a", "2|too long");
	private static final String BROKEN = "<extract name=\"Broken\" type=\"Relational\"><connection nameref=\"db\"/><query>select * from missing</query></extract>";

	@BeforeEach
	void nobodyCounts() {
		ExecutionLog.counting = false;
	}

	@AfterEach
	void countAgain() {
		ExecutionLog.counting = true;
	}

	private static String sql(String name, String query) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>" + query + "</query></load>";
	}

	private static String relational(String name, String source, String mode) {
		return "<load name=\"" + name + "\" type=\"Relational\"><connection nameref=\"db\"/><source nameref=\"" + source + "\"/><mode>" + mode + "</mode><table name=\"t\"/></load>";
	}

	private static String job(String name, String type, String... steps) {
		StringBuilder xml = new StringBuilder("<job name=\"" + name + "\" type=\"" + type + "\"><executions>");
		for (String step : steps) {
			String[] s = step.split(" ");
			xml.append("<execution type=\"" + s[0] + "\" nameref=\"" + s[1] + "\"/>");
		}
		return xml.append("</executions></job>").toString();
	}

	private static void assertReason(String reason, String part) {
		assertTrue(reason != null && reason.contains(part), reason);
	}

	@Test
	void aStatementIsRefused() throws Exception {
		assertReason(new TestProject("fail-sql", h2("db", "fail-sql"), sql("Sql", "insert into missing values (1)")).fails("loads.Sql"), "MISSING");
	}

	@Test
	void aLoadsSourceIsBroken() throws Exception {
		assertReason(new TestProject("fail-source", h2("db", "fail-source"), BROKEN, relational("Load", "Broken", "create")).fails("loads.Load"), "MISSING");
	}

	/** The database refuses a batch of rows: the table is incomplete. */
	@Test
	void rowsAreRefused() throws Exception {
		TestProject p = new TestProject("fail-rows", h2("db", "fail-rows"), ROWS, sql("Create", "create table \"t\"(\"id\" varchar(10), \"name\" varchar(3))"),
				relational("Load", "Rows", "add"));
		p.run("loads.Create");
		assertReason(p.fails("loads.Load"), "were not written: Value too long");
	}

	@Test
	void aFileCannotBeWritten() throws Exception {
		TestProject.file("fail/file", "not a folder");
		assertReason(new TestProject("fail-file", ROWS,
				"<connection name=\"out\" type=\"File\"><location>FileSystem</location><database>fail/file/out.csv</database><header>true</header><delimiter>;</delimiter></connection>",
				"<load name=\"Out\" type=\"File\"><connection nameref=\"out\"/><source nameref=\"Rows\"/><mode>create</mode></load>").fails("loads.Out"), "Failed to write to file");
	}

	/** The step after the failed one does not run, however deep the failure is. */
	@Test
	void aJobStopsAtOnce() throws Exception {
		TestProject p = new TestProject("fail-job", h2("db", "fail-job"), sql("Create", "create table done(n int)"), sql("Sql", "insert into missing values (1)"),
				sql("Next", "insert into done values (1)"), job("Inner", "Standard", "load Sql"), job("Outer", "Standard", "job Inner", "load Next"),
				"<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\"/><query>select n as \"n\" from done</query></extract>");
		p.run("loads.Create");
		assertReason(p.fails("jobs.Outer"), "MISSING");
		p.assertRows("extracts.Done", "n");
	}

	@Test
	void aParallelStepFails() throws Exception {
		TestProject p = new TestProject("fail-parallel", h2("db", "fail-parallel"), sql("Sql", "insert into missing values (1)"), sql("Good", "create table good(n int)"),
				job("A", "Standard", "load Sql"), job("B", "Standard", "load Good"), job("Both", "Parallel", "job A", "job B"));
		assertReason(p.fails("jobs.Both"), "MISSING");
	}

	@Test
	void aScriptEndsWithAnException() throws Exception {
		assertReason(new TestProject("fail-script", "<job name=\"Script\" type=\"Groovy\"><jobscript><![CDATA[throw new RuntimeException('no way')]]></jobscript></job>")
				.fails("jobs.Script"), "no way");
	}
}
