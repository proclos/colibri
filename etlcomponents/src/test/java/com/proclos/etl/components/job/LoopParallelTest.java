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

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The job LoopParallel: every row once, as many at the same time as bulksize says, failures reported. */
class LoopParallelTest {

	private static String sql(String name, String command) {
		return "<load name=\"" + name + "\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>" + command + "</query></load>";
	}

	private static TestProject project(String name, String step, String options) throws Exception {
		TestProject p = new TestProject(name, h2("db", name), "<variable name=\"id\"><default>0</default></variable>", table("Rows", "id", "1", "2", "3", "4", "5", "6"),
				sql("Create", "create table done(id int, started timestamp(9), ended timestamp(9)); create alias pause for \"java.lang.Thread.sleep(long)\""), sql("Work", step),
				"<job name=\"Loop\" type=\"LoopParallel\"><loops><loop nameref=\"Rows\"/></loops><executions><execution type=\"load\" nameref=\"Work\" parallel=\"true\"/></executions>" + options + "</job>",
				"<extract name=\"Done\" type=\"Relational\"><connection nameref=\"db\"/><query>select id as \"id\" from done order by 1</query></extract>",
				"<extract name=\"Most\" type=\"Relational\"><connection nameref=\"db\"/><query>select max(n) as \"n\" from (select (select count(*) from done b where b.started &lt;= a.started and b.ended &gt; a.started) n from done a)</query></extract>");
		p.run("loads.Create");
		return p;
	}

	private static final String WORK = "insert into done(id, started) values (${id}, localtimestamp(9)); commit; call pause(200); update done set ended = localtimestamp(9) where id = ${id}";

	@Test
	void everyRowOnce() throws Exception {
		TestProject p = project("loop-parallel", WORK, "");
		p.run("jobs.Loop");
		p.assertRows("extracts.Done", "id", "1", "2", "3", "4", "5", "6");
		// without a bulksize as many as there are processors
		assertTrue(Integer.parseInt(p.rows("extracts.Most").get(1)) >= Math.min(3, Runtime.getRuntime().availableProcessors()));
	}

	@Test
	void bulksize() throws Exception {
		TestProject p = project("loop-parallel-bulk", WORK, "<bulksize>2</bulksize>");
		p.run("jobs.Loop");
		p.assertRows("extracts.Done", "id", "1", "2", "3", "4", "5", "6");
		p.assertRows("extracts.Most", "n", "2");
	}

	@Test
	void aFailure() throws Exception {
		TestProject p = project("loop-parallel-failure", "insert into done(id) values (10 / (3 - ${id}))", "");
		assertTrue(p.fails("jobs.Loop").contains("Division by zero"));
	}
}
