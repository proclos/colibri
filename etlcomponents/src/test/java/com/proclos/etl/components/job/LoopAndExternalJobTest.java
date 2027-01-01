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
package com.proclos.etl.components.job;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** Loop (a step for each row of a source) and ExternalJob (a job of another project). */
class LoopAndExternalJobTest {

	private static final String VARIABLES = "<variable name=\"id\"><default>0</default></variable>";
	private static final String NAME = "<variable name=\"name\"><default>none</default></variable>";

	private static String sql(String name, String query) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>" + query + "</query></load>";
	}

	private static String done(String database) {
		return "<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\"/><query>select v as \"v\" from done order by n</query></extract>";
	}

	private static String loop(String name, String source, String step) {
		return "<job name=\"" + name + "\" type=\"Loop\"><loops><loop nameref=\"" + source + "\"/></loops><executions>" + step + "</executions></job>";
	}

	private static TestProject project(String name, String... more) throws Exception {
		String[] xml = { h2("db", name), VARIABLES, NAME, sql("Create", "create table if not exists done(n int auto_increment, v varchar(50))"),
				sql("Add", "insert into done(v) values ('${id} ${name}')"), done(name), table("Rows", "id|name", "1|Wien", "2|O''Neill", "3|"), table("NoRows", "id|name"), table("Unknown", "id|city", "1|Graz") };
		String[] all = java.util.Arrays.copyOf(xml, xml.length + more.length);
		System.arraycopy(more, 0, all, xml.length, more.length);
		TestProject p = new TestProject(name, all);
		p.run("loads.Create");
		return p;
	}

	@Test
	void aStepForEachRow() throws Exception {
		TestProject p = project("loop", loop("Load", "Rows", "<execution type=\"load\" nameref=\"Add\"/>"),
				"<job name=\"Step\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Add\"/></executions></job>", loop("Job", "Rows", "<execution type=\"job\" nameref=\"Step\"/>"),
				loop("Empty", "NoRows", "<execution type=\"load\" nameref=\"Add\"/>"), loop("Column", "Unknown", "<execution type=\"load\" nameref=\"Add\"/>"),
				loop("Two", "Rows", "<execution type=\"load\" nameref=\"Add\"/><execution type=\"load\" nameref=\"Create\"/>"));
		p.run("jobs.Load");
		p.assertRows("extracts.Done", "v", "1 Wien", "2 O'Neill", "3");
		p.run("jobs.Job");
		p.assertRows("extracts.Done", "v", "1 Wien", "2 O'Neill", "3", "1 Wien", "2 O'Neill", "3");
		p.run("jobs.Empty");
		assertTrue(p.fails("jobs.Column").contains("column city"));
		assertTrue(p.fails("jobs.Two").contains("Only one Job or one Load"));
		p.assertRows("extracts.Done", "v", "1 Wien", "2 O'Neill", "3", "1 Wien", "2 O'Neill", "3");
	}

	/** Its step reads a source that uses the loop's variable: it is read anew for each row. */
	@Test
	void sourcesFollowTheLoop() throws Exception {
		TestProject p = project("loop-source", "<extract name=\"Now\" type=\"Relational\"><connection nameref=\"db\"/><query>select 'row ${id}' as \"v\"</query><cache>disk</cache></extract>",
				"<load name=\"Copy\" type=\"Relational\"><connection nameref=\"db\"/><source nameref=\"Now\"/><mode>add</mode><table name=\"copied\"/></load>",
				"<extract name=\"Copied\" type=\"Relational\"><connection nameref=\"db\"/><query>select \"v\" from \"copied\" order by 1</query></extract>",
				loop("Loop", "Rows", "<execution type=\"load\" nameref=\"Copy\"/>"));
		p.run("jobs.Loop");
		p.assertRows("extracts.Copied", "v", "row 1", "row 2", "row 3");
	}

	@Test
	void theLoopStopsAtAFailure() throws Exception {
		TestProject p = project("loop-failure", sql("Bad", "insert into done(v) values (10 / (2 - ${id}))"), loop("Loop", "Rows", "<execution type=\"load\" nameref=\"Bad\"/>"));
		assertTrue(p.fails("jobs.Loop").contains("Division by zero"));
		p.assertRows("extracts.Done", "v", "10");
	}

	private static String external(String name, String project, String step, String variables) {
		return "<job name=\"" + name + "\" type=\"ExternalJob\"><project>" + project + "</project><executions><execution type=\"job\" nameref=\"" + step + "\"/></executions>" + variables + "</job>";
	}

	private static String variables(String name, String value) {
		return "<variables><variable name=\"" + name + "\"><default>" + value + "</default></variable></variables>";
	}

	@Test
	void aJobOfAnotherProject() throws Exception {
		String step = "<job name=\"Step\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"%s\"/></executions></job>";
		TestProject called = project("external-called", step.formatted("Add"), step.formatted("Bad").replace("\"Step\"", "\"Broken\""), sql("Bad", "insert into missing values (1)"));
		TestProject p = new TestProject("external", VARIABLES, NAME, external("Plain", "external-called", "Step", ""), external("With", "external-called", "Step", variables("name", "Größe")),
				external("Own", "external-called", "Step", variables("name", "${name}")), external("Broken", "external-called", "Broken", ""), external("NoProject", "external-missing", "Step", ""),
				external("NoJob", "external-called", "Nope", ""), external("Self", "external", "Self", ""));
		p.run("jobs.Plain");
		p.run("jobs.With");
		p.run("jobs.Own", Map.of("name", "given", "id", "7"));
		called.assertRows("extracts.Done", "v", "0 none", "0 Größe", "0 given");
		assertTrue(p.fails("jobs.Broken").contains("MISSING"));
		assertTrue(p.fails("jobs.NoProject").contains("external-missing"));
		assertTrue(p.fails("jobs.NoJob").contains("Nope"));
		assertTrue(p.fails("jobs.Self").contains("itself"));
	}

	/** A job may set variables of its project; a value given with the start wins, and references to other variables are resolved. */
	@Test
	void variablesOfAJob() throws Exception {
		String add = "<executions><execution type=\"load\" nameref=\"Add\"/></executions>";
		TestProject p = project("job-variables", "<job name=\"Own\" type=\"Standard\">" + add + variables("name", "own") + "</job>",
				"<job name=\"Reference\" type=\"Standard\">" + add + variables("name", "id is ${id}") + "</job>",
				"<job name=\"None\" type=\"Standard\">" + add + "</job>", "<job name=\"Unknown\" type=\"Nonsense\">" + add + "</job>");
		p.run("jobs.Own");
		p.run("jobs.Own", Map.of("name", "given"));
		p.run("jobs.Reference");
		p.run("jobs.None");
		p.assertRows("extracts.Done", "v", "0 own", "0 given", "0 id is 0", "0 none");
		assertTrue(p.fails("jobs.Unknown").contains("Nonsense"));
	}
}
