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

package com.proclos.etl.components.scriptapi;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** What scripts reach through API: in Groovy jobs (JobAPI) and in Groovy functions (FunctionAPI). */
class ScriptApisTest {

	private static final String[] BASE = { "<variable name=\"v\"><default>none</default></variable>", table("Rows", "id|name", "1|Wien", "2|Größe", "3|"),
			"<extract name=\"Said\" type=\"Relational\"><connection nameref=\"db\"/><query>select '${v}' as \"v\"</query></extract>", load("Add", "insert into done(v) values ('${v}')"),
			load("Bad", "insert into missing values (1)"), load("Create", "create table if not exists done(n int auto_increment, v varchar(200))"),
			"<job name=\"AddJob\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Add\"/></executions></job>",
			"<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\"/><query>select v as \"v\" from done order by n</query></extract>" };

	private static String load(String name, String query) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>" + query + "</query></load>";
	}

	private static TestProject project(String name, String script, String... more) throws Exception {
		List<String> xml = new ArrayList<>(List.of(BASE));
		xml.add(h2("db", name));
		xml.add("<job name=\"J\" type=\"Groovy\"><jobscript><![CDATA[" + script + "]]></jobscript></job>");
		xml.addAll(List.of(more));
		TestProject p = new TestProject(name, xml.toArray(String[]::new));
		p.run("loads.Create");
		return p;
	}

	/** Runs the script; what it handed to {@code say}. */
	private static List<String> said(String name, String script, String... more) throws Exception {
		TestProject p = project(name, "say = { API.setProperty('v', String.valueOf(it)); API.executeLoad('Add') }\n" + script, more);
		p.run("jobs.J");
		return p.rows("extracts.Done").stream().skip(1).toList();
	}

	@Test
	void aSourceRowByRow() throws Exception {
		assertEquals(List.of("1 Wien", "2 Größe", "3", "end", "1"), said("api-rows", """
				s = API.getSource('Rows')
				lines = []
				while (s.nextRow()) lines << s.getColumnString('id') + ' ' + s.getColumnValue('name')
				lines.each { say(it) }
				say('end')
				s = API.initSource('Rows')
				s.nextRow()
				say(s.getColumnValue('id'))
				"""));
	}

	@Test
	void aSourceAsAWhole() throws Exception {
		assertEquals(List.of("[1, 2, 3]", "[1, 2, 3]", "Größe", "1", "{id=1, name=Wien}", "[2]", "[1, 3]"), said("api-whole", """
				say(API.initSource('Rows').getResultList('id'))
				say(API.initSource('Rows').getStream('id').toList())
				say(API.initSource('Rows').asMap('id', 'name').get('2'))
				one = API.initSource('Rows', null, 1)
				say(one.getResultList('id').size())
				s = API.initSource('Rows'); s.nextRow(); say(new TreeMap(s.asMap()))
				s = API.initSource('Rows'); s.filter('name', 'equal', 'größe'); say(s.getResultList('id'))
				s = API.initSource('Rows'); s.filter('name', 'equal', 'Größe', false, false); say(s.getResultList('id'))
				"""));
	}

	/** A source that uses a variable is read with the value the script has set, and again with the next one. */
	@Test
	void aSourceFollowsTheScriptsVariables() throws Exception {
		assertEquals(List.of("[none]", "[a]", "[b]", "b", "null", "7", "5"), said("api-variables", """
				read = { API.initSource('Said').getResultList('v') }
				x = read(); API.setProperty('v', 'a'); y = read(); API.setProperty('v', 'b'); z = read()
				p = API.getProperty('v')
				say(x); say(y); say(z); say(p); say(API.getProperty('unknown'))
				API.setMapEntry('k', 7); say(API.getMapEntry('k')); say(API.getMapEntry('l', 5))
				"""));
	}

	@Test
	void aColumnThatIsNotThereFails() throws Exception {
		for (String call : List.of("s.nextRow(); s.getColumnString('nope')", "s.getResultList('nope')", "s.getStream('nope')", "s.asMap('nope', 'id')")) {
			String reason = project("api-column-" + call.hashCode(), "s = API.initSource('Rows'); " + call).fails("jobs.J");
			assertTrue(reason.contains("Column nope does not exist"), call + ": " + reason);
		}
	}

	/** What a script isn't told by an exception fails its run at once; with failStatus none the script's next steps still run. */
	@Test
	void anErrorOfTheApiFailsTheRunButNotTheNextStepWithFailStatusNone() throws Exception {
		String script = "s = API.initSource('Nope'); API.setProperty('v', 'after ' + s); API.executeLoad('Add')";
		TestProject stops = project("api-error-stops", script);
		assertTrue(stops.fails("jobs.J").contains("Nope"));
		stops.assertRows("extracts.Done", "v");
		TestProject goesOn = project("api-error-none", "", "<job name=\"K\" type=\"Groovy\"><failStatus>none</failStatus><jobscript><![CDATA[" + script + "]]></jobscript></job>");
		assertTrue(goesOn.fails("jobs.K").contains("Nope"));
		goesOn.assertRows("extracts.Done", "v", "after null");
	}

	/** The job ends after what it started, also when its script fails: the end clears the contexts of both. */
	@Test
	void aScriptThatFailsWaitsForWhatRunsInParallel() throws Exception {
		TestProject p = project("api-parallel-script-fails", "API.setProperty('v', 'late'); API.executeParallelJob('Late'); throw new IllegalStateException('the script')",
				"<job name=\"Late\" type=\"Groovy\"><jobscript><![CDATA[Thread.sleep(700); API.executeLoad('Add')]]></jobscript></job>");
		assertTrue(p.fails("jobs.J").contains("the script"));
		p.assertRows("extracts.Done", "v", "late");
	}

	@Test
	void otherErrorsOfTheApi() throws Exception {
		assertTrue(project("api-filter", "API.initSource('Rows').filter('id', 'nope', '1')").fails("jobs.J").contains("Failed to define filter"));
		assertTrue(project("api-filter-column", "s = API.initSource('Rows'); s.filter('nope', 'equal', '1'); s.nextRow()").fails("jobs.J").contains("nope"));
		assertTrue(project("api-component", "API.getComponent('loads', 'Nope')").fails("jobs.J").contains("Nope"));
		assertTrue(project("api-row", "API.initSource('Rows').getColumnValue('id')").fails("jobs.J").contains("No row is fetched yet"));
		assertTrue(project("api-template-error", "p = API.setupProcessor('Rows', null, 0); p.next(); API.setTemplateVariables(p.current(), 'no assignment')").fails("jobs.J")
				.contains("Invalid variable definition"));
	}

	@Test
	void statesOfWhatRan() throws Exception {
		TestProject p = project("api-states", """
				lines = []
				lines << API.executeLoad('Add').isOK() << API.executeJob('AddJob').getStatus()
				s = API.executeSource('Rows'); lines << s.isOK()
				lines << API.testLoad('Add').isOK() << API.testJob('AddJob').isOK() << API.testSource('Rows').isOK() << API.testConnection('db').isOK()
				lines << API.isExecutable() << API.getJobState().getErrors()
				lines.each { API.setProperty('v', String.valueOf(it)); API.executeLoad('Add') }
				""");
		p.run("jobs.J");
		p.assertRows("extracts.Done", "v", "none", "none", "true", "Completed successfully", "true", "true", "true", "true", "true", "true", "0");
	}

	@Test
	void whatRunsInParallelIsWaitedFor() throws Exception {
		TestProject p = project("api-parallel", """
				f = (1..5).collect { API.setProperty('v', 'p' + it); API.executeParallelLoad('Add') }
				ok = f.collect { it.get().isOK() }
				API.setProperty('v', String.valueOf(ok)); API.executeLoad('Add')
				(6..9).each { API.setProperty('v', 'p' + it); API.executeParallelJob('AddJob') }
				""");
		p.run("jobs.J"); // the last four are waited for by the job itself
		assertEquals(List.of("[true, true, true, true, true]", "p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8", "p9"), p.rows("extracts.Done").stream().skip(1).sorted().toList());
	}

	@Test
	void aFailureInParallelFailsTheJob() throws Exception {
		TestProject p = project("api-parallel-fail", "f = API.executeParallelLoad('Bad'); s = f.get(); API.setProperty('v', 'ok ' + s.isOK()); API.executeLoad('Add')");
		assertTrue(p.fails("jobs.J").toLowerCase().contains("missing"), "reason");
		assertTrue(project("api-missing", "API.executeLoad('Nope')").fails("jobs.J").contains("Nope"));
		assertTrue(project("api-missing-source", "API.initSource('Nope')").fails("jobs.J").contains("Nope"));
	}

	@Test
	void anotherProjectsJobAndConnections() throws Exception {
		TestProject other = project("api-other", "");
		TestProject p = project("api-external", """
				API.setProperty('v', 'from outside')
				ok = API.executeExternalJob('api-other', 'AddJob').isOK()
				c = API.getConnection('db'); st = c.createStatement(); st.execute("insert into done(v) values ('direct " + ok + "')"); if (!c.getAutoCommit()) c.commit(); st.close()
				m = API.getConnectionMetadata('db', 'table', null)
				API.setProperty('v', 'metadata ' + m.isOK()); API.executeLoad('Add')
				""");
		p.run("jobs.J");
		other.assertRows("extracts.Done", "v", "from outside");
		p.assertRows("extracts.Done", "v", "direct true", "metadata true");
	}

	@Test
	void variablesFromARowsTemplate() throws Exception {
		assertEquals(List.of("Wien;1", "x=y"), said("api-template", """
				s = API.initSource('Rows'); r = null
				p = API.setupProcessor('Rows', null, 0); p.next()
				API.setTemplateVariables(p.current(), "'a=#{name};#{id}';b=x=y")
				a = API.getProperty('a'); b = API.getProperty('b'); say(a); say(b)
				"""));
	}

	@Test
	void functionsReadOtherSources() throws Exception {
		String script = """
				m = API.getMapEntry('names')
				if (m == null) { m = API.initSource('Rows').asMap('id', 'name'); API.setMapEntry('names', m) }
				API.getRowCount() + ' ' + m.get(k) + ' ' + API.isNumeric(k)""";
		TestProject p = project("api-function", "", table("Keys", "k", "2", "1", "x"), "<transform name=\"T\" type=\"FieldTransform\"><sources><source nameref=\"Keys\"/></sources><functions>"
				+ "<function name=\"f\" type=\"Groovy\"><inputs><input nameref=\"k\"/></inputs><parameters><script><![CDATA[" + script + "]]></script></parameters></function></functions></transform>");
		p.assertRows("transforms.T", "k|f", "2|1 Größe true", "1|2 Wien true", "x|3 null false");
	}
}
