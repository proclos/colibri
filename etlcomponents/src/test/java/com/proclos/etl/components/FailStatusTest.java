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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.impl.TransientExecutionState;

/** The option failStatus: whether a job runs its next step after one that failed or had warnings. The run ends as failed in any case. */
class FailStatusTest {

	/** A project with the loads Bad (fails), Warn (a warning) and A, B, C, which leave their name in the table done. */
	private static TestProject project(String name, String... jobs) throws Exception {
		List<String> xml = new ArrayList<>(List.of(jobs));
		xml.add("<variable name=\"n\"><default>x</default></variable>");
		xml.add(h2("db", "failstatus-" + name));
		xml.add(sql("Create", "create table done(n varchar(10))"));
		xml.add(sql("Bad", "insert into missing values (1)"));
		for (String step : new String[] { "A", "B", "C" }) {
			xml.add(sql(step, "insert into done values ('" + step + "')"));
		}
		xml.add(sql("Row", "insert into ${n} values ('row')"));
		xml.add("<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\"/><query>select n as \"n\" from done order by n</query></extract>");
		TestProject p = new TestProject("failstatus-" + name, xml.toArray(new String[0]));
		p.run("loads.Create");
		return p;
	}

	private static String sql(String name, String query) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>" + query + "</query></load>";
	}

	private static String job(String name, String type, String failStatus, String... steps) {
		StringBuilder xml = new StringBuilder("<job name=\"" + name + "\" type=\"" + type + "\">");
		if (failStatus != null) {
			xml.append("<failStatus>" + failStatus + "</failStatus>");
		}
		xml.append("<executions>");
		for (String step : steps) {
			String[] s = step.split(" ");
			xml.append("<execution type=\"" + s[0] + "\" nameref=\"" + s[1] + "\"" + (s.length > 2 ? " parallel=\"true\"" : "") + "/>");
		}
		return xml.append("</executions></job>").toString();
	}

	private static void failsWith(TestProject p, String job, String... done) throws Exception {
		String reason = p.fails("jobs." + job);
		assertTrue(reason.contains("MISSING"), reason);
		String[] rows = new String[done.length + 1];
		rows[0] = "n";
		System.arraycopy(done, 0, rows, 1, done.length);
		p.assertRows("extracts.Done", rows);
	}

	@AfterEach
	void countAgain() {
		ExecutionLog.counting = true;
	}

	@Test
	void withoutTheOptionTheJobStops() throws Exception {
		failsWith(project("default", job("Job", "Standard", null, "load A", "load Bad", "load B")), "Job", "A");
	}

	@Test
	void noneRunsTheNextLoad() throws Exception {
		failsWith(project("none", job("Job", "Standard", "none", "load Bad", "load A")), "Job", "A");
	}

	@Test
	void noneNeedsNobodyWhoCountsTheLog() throws Exception {
		TestProject p = project("uncounted", job("Job", "Standard", "none", "load Bad", "load A"));
		ExecutionLog.counting = false;
		failsWith(p, "Job", "A");
	}

	/** As a nightly run: the processing stops at its error, and what follows it (the mail, the restart) runs. */
	@Test
	void noneIsNotHandedDown() throws Exception {
		failsWith(project("nightly", job("Processing", "Standard", null, "job Broken", "load B", "job Rest"), job("Broken", "Standard", null, "load Bad", "load B"),
				job("Rest", "Standard", null, "load C"), job("Mail", "Standard", null, "load A"), job("Job", "Standard", "none", "job Processing", "job Mail")), "Job", "A");
	}

	/** The option of a step: its failure doesn't stop the job that runs it. */
	@Test
	void aStepWithNoneDoesNotStopItsJob() throws Exception {
		failsWith(project("step", job("Step", "Standard", "none", "load Bad"), job("Job", "Standard", null, "job Step", "load A")), "Job", "A");
	}

	@Test
	void parallelStepsWithNone() throws Exception {
		failsWith(project("parallel", job("Bad", "Standard", null, "load Bad"), job("Good", "Standard", null, "load A"),
				job("Job", "Parallel", "none", "job Bad parallel", "job Good parallel", "load B")), "Job", "A", "B");
	}

	/** The parallel step's own option, below a job that would stop. */
	@Test
	void aParallelStepWithNone() throws Exception {
		failsWith(project("parallel-step", job("Bad", "Standard", "none", "load Bad"), job("Job", "Parallel", null, "job Bad parallel", "load B")), "Job", "B");
	}

	@Test
	void aLoopWithNoneTakesTheNextRow() throws Exception {
		String loop = "<job name=\"%s\" type=\"Loop\">%s<executions><execution type=\"load\" nameref=\"Row\"/></executions><loops><loop nameref=\"Rows\"/></loops></job>";
		String rows = table("Rows", "n", "missing", "done", "done");
		failsWith(project("loop-none", rows, loop.formatted("Job", "<failStatus>none</failStatus>")), "Job", "row", "row");
		failsWith(project("loop-error", rows, loop.formatted("Job", "")), "Job");
	}

	@Test
	void aScriptWithNoneGoesOn() throws Exception {
		String script = "<job name=\"%s\" type=\"Groovy\">%s<jobscript><![CDATA[bad = API.executeLoad('Bad'); if (!bad.isOK()) API.executeLoad('A')]]></jobscript></job>";
		failsWith(project("script-none", script.formatted("Job", "<failStatus>none</failStatus>")), "Job", "A");
		failsWith(project("script-error", script.formatted("Job", "")), "Job");
	}

	@Test
	void warningStopsAtAWarning() throws Exception {
		String warn = "<job name=\"Warn\" type=\"Groovy\"><jobscript><![CDATA[LOG.warn('careful')]]></jobscript></job>";
		TestProject p = project("warning", warn, job("Job", "Standard", "warning", "load A", "job Warn", "load B"), job("Usual", "Standard", null, "job Warn", "load C"));
		assertTrue(p.fails("jobs.Job").contains("because of warnings"));
		p.assertRows("extracts.Done", "n", "A");
		p.run("jobs.Usual");
		p.assertRows("extracts.Done", "n", "A", "C");
	}

	/** A run that was stopped does not start again, whatever failed before. */
	@Test
	void aStoppedRunStays() {
		ExecutionState state = new TransientExecutionState(Locator.parse("p.jobs.j"));
		state.setStatus(Codes.statusRunning);
		state.fail("reason");
		assertTrue(state.goOnAfterFailure());
		state.fail("again");
		state.stop();
		assertFalse(state.goOnAfterFailure());
		assertFalse(state.isExecutable());
	}
}
