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

package com.proclos.colibriweb.rest.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class JobCheckTest {

	private static final Map<String, String> DBS = Map.of("olap", "Sales");

	private static Map<String, JobCheck.LoadInfo> loads(boolean createMode) {
		Map<String, JobCheck.LoadInfo> l = new LinkedHashMap<>();
		l.put("Product", JobCheck.LoadInfo.parse("Product", "Dimension", "<load name=\"Product\" type=\"Dimension\"><connection nameref=\"olap\"/>"
				+ "<dimension><elements mode=\"" + (createMode ? "create" : "update") + "\"/></dimension></load>", DBS, null));
		l.put("Year", JobCheck.LoadInfo.parse("Year", "Dimension", "<load name=\"Year\" type=\"Dimension\"><connection nameref=\"olap\"/><dimension type=\"time\"/></load>",
				DBS, null));
		l.put("L_Sales", JobCheck.LoadInfo.parse("L_Sales", "Cube", "<load name=\"L_Sales\" type=\"Cube\"><connection nameref=\"olap\"/><source nameref=\"E\"/></load>",
				DBS, (db, cube) -> "Sales".equals(db) && "L_Sales".equals(cube) ? List.of("Product", "Year", "Region") : null));
		return l;
	}

	private static JobCheck.JobInfo job(String name, String type, String executions) {
		return JobCheck.JobInfo.parse(name, type, "<job name=\"" + name + "\" type=\"" + type + "\"><executions>" + executions + "</executions></job>");
	}

	private static Map<String, JobCheck.JobInfo> jobs(JobCheck.JobInfo... list) {
		Map<String, JobCheck.JobInfo> m = new LinkedHashMap<>();
		for (JobCheck.JobInfo j : list) {
			m.put(j.name(), j);
		}
		return m;
	}

	private static final List<JobCheck.Elsewhere> REGION_ELSEWHERE = List.of(new JobCheck.Elsewhere("Geo", "Region", "Sales", "Region", true));

	@Test
	void conventionWithExternalJob() {
		var jobs = jobs(job("default", "Standard", "<execution type=\"job\" nameref=\"Dimensions\"/><execution type=\"job\" nameref=\"Cube_Sales\"/>"),
				job("Dimensions", "Standard", "<execution type=\"job\" nameref=\"GeoCall\"/><execution type=\"load\" nameref=\"Product\"/><execution type=\"load\" nameref=\"Year\"/>"),
				JobCheck.JobInfo.parse("GeoCall", "ExternalJob", "<job name=\"GeoCall\" type=\"ExternalJob\"><project>Geo</project><executions><execution type=\"job\" nameref=\"default\"/></executions></job>"),
				job("Cube_Sales", "Standard", "<execution type=\"load\" nameref=\"L_Sales\"/>"));
		String out = new JobCheck(loads(false), jobs, REGION_ELSEWHERE).report("default", "scheduled, nightly");
		assertTrue(out.contains("**No problems found.**"), out);
		assertTrue(out.contains("  - job GeoCall [ExternalJob]: runs Geo.default"), out);
		assertTrue(out.contains("load L_Sales → cube L_Sales [Product, Year, Region] (Sales)"), out);
	}

	@Test
	void cubeBeforeDimensionsAndMissingExternal() {
		var jobs = jobs(job("default", "Standard", "<execution type=\"load\" nameref=\"L_Sales\"/><execution type=\"load\" nameref=\"Product\"/>"));
		String out = new JobCheck(loads(false), jobs, REGION_ELSEWHERE).report("default", null);
		assertTrue(out.contains("load L_Sales runs before the load of its dimension Product (Product, which runs later)"), out);
		assertTrue(out.contains("load L_Sales runs before the load of its dimension Year (Year, which this job doesn't run)"), out);
		assertTrue(out.contains("dimension Region of cube L_Sales is built by another project (Geo.Region): call that project's job with an ExternalJob"), out);
		assertTrue(out.contains("loads job default doesn't run: [Year]"), out);
	}

	@Test
	void aProjectTheCallerCannotOpenIsNotNamed() {
		var jobs = jobs(job("default", "Standard", "<execution type=\"load\" nameref=\"L_Sales\"/>"));
		String out = new JobCheck(loads(false), jobs, List.of(new JobCheck.Elsewhere("Geo", "Region", "Sales", "Region", false))).report("default", null);
		assertTrue(out.contains("dimension Region of cube L_Sales is built by another project (one you can't open)"), out);
		assertTrue(!out.contains("Geo"), out);
	}

	@Test
	void createModeAfterCubeDeletesIt() {
		var jobs = jobs(job("default", "Standard", "<execution type=\"load\" nameref=\"Year\"/><execution type=\"load\" nameref=\"L_Sales\"/>"
				+ "<execution type=\"load\" nameref=\"Product\"/>"));
		String out = new JobCheck(loads(true), jobs, REGION_ELSEWHERE).report("default", null);
		assertTrue(out.contains("load Product recreates dimension Product (elements mode create), which deletes the cube"), out);
	}

	@Test
	void parallelConflictsAndCycles() {
		var jobs = jobs(job("default", "Parallel", "<execution type=\"load\" nameref=\"Product\" parallel=\"true\"/>"
				+ "<execution type=\"load\" nameref=\"L_Sales\" parallel=\"true\"/><execution type=\"job\" nameref=\"Again\"/>"),
				job("Again", "Standard", "<execution type=\"job\" nameref=\"default\"/>"));
		String out = new JobCheck(loads(false), jobs, List.of()).report("default", null);
		assertTrue(out.contains("load L_Sales runs in parallel with the load of its dimension Product"), out);
		assertTrue(out.contains("cycle: default → Again → default"), out);
		assertTrue(out.contains("no load builds dimension Region"), out);
	}

	@Test
	void groovyAndMissingDefault() {
		var jobs = jobs(JobCheck.JobInfo.parse("main", "Groovy", "<job name=\"main\" type=\"Groovy\"><jobscript>API.executeLoad(\"L_Sales\")</jobscript></job>"));
		String out = new JobCheck(loads(false), jobs, List.of()).report("default", null);
		assertTrue(out.contains("The project has no default job: by convention"), out);
		out = new JobCheck(loads(false), jobs, List.of()).report("main", null);
		assertTrue(out.contains("a Groovy script decides what runs"), out);
		assertTrue(out.contains("the project has no default job"), out);
		assertFalse(out.contains("**Problems:**"), out);
	}

	@Test
	void aTimeDimensionNeedsACalendar() {
		Map<String, JobCheck.Source> sources = Map.of("Cal", new JobCheck.Source("Calendar", "<extract/>"), "File", new JobCheck.Source("File", "<extract><connection nameref=\"csv\"/></extract>"),
				"Copy", new JobCheck.Source("Dimension", "<extract><connection nameref=\"other\"/></extract>"),
				"Tree", new JobCheck.Source("TreePC", "<transform><sources><source nameref=\"File\"/></sources></transform>"),
				"CalTree", new JobCheck.Source("TreePC", "<transform><sources><source nameref=\"Cal\"/></sources></transform>"));
		assertTrue(lacks("Tree", "<dimension type=\"time\"/>", sources));
		assertTrue(lacks("Tree", "<dimension type=\"time\"><elements mode=\"create\"/></dimension>", sources));
		assertFalse(lacks("Tree", "<dimension/>", sources));
		assertFalse(lacks("Tree", "<dimension type=\"time\"><elements mode=\"inactive\"/><attributes mode=\"update\"/></dimension>", sources));
		assertFalse(lacks("Tree", "<dimension type=\"time\"><attributes mode=\"update\"/></dimension>", sources));
		for (String certainOrUnknown : List.of("Cal", "CalTree", "Copy", "Nowhere")) {
			assertFalse(lacks(certainOrUnknown, "<dimension type=\"time\"/>", sources), certainOrUnknown);
		}
		var jobs = jobs(job("default", "Standard", "<execution type=\"load\" nameref=\"Year\"/><execution type=\"load\" nameref=\"Year\"/>"));
		JobCheck check = new JobCheck(loads(false), jobs, List.of(), Set.of("Year"));
		check.report("default", null);
		assertEquals(1, check.problems().stream().filter(p -> p.contains("time dimension Year without a calendar")).count(), check.problems().toString());
	}

	private static boolean lacks(String source, String dimension, Map<String, JobCheck.Source> sources) {
		return JobCheck.lacksCalendar("<load><connection nameref=\"olap\"/><source nameref=\"" + source + "\"/>" + dimension + "</load>", sources, Set.of("olap", "other"));
	}

	@Test
	void olderFormIsNoted() {
		var jobs = jobs(JobCheck.JobInfo.parse("default", "Standard", "<job name=\"default\" type=\"Standard\"><execution type=\"load\" nameref=\"Year\"/></job>"));
		String out = new JobCheck(loads(false), jobs, List.of()).report("default", null);
		assertTrue(out.contains("  - load Year → dimension Year (Sales)"), out);
		assertTrue(out.contains("to be removed): [default]"), out);
	}

	@Test
	void aJobMixingDatabasesIsNoted() {
		Map<String, String> dbs = Map.of("olap", "Sales", "hr", "HR");
		Map<String, JobCheck.LoadInfo> l = new LinkedHashMap<>();
		l.put("Product", JobCheck.LoadInfo.parse("Product", "Dimension", "<load name=\"Product\" type=\"Dimension\"><connection nameref=\"olap\"/><dimension/></load>", dbs, null));
		l.put("Dept", JobCheck.LoadInfo.parse("Dept", "Dimension", "<load name=\"Dept\" type=\"Dimension\"><connection nameref=\"hr\"/><dimension/></load>", dbs, null));
		String mixed = new JobCheck(l, jobs(job("default", "Standard", "<execution type=\"job\" nameref=\"Dimensions\"/>"),
				job("Dimensions", "Standard", "<execution type=\"load\" nameref=\"Product\"/><execution type=\"load\" nameref=\"Dept\"/>")), List.of())
				.report("default", null);
		assertTrue(mixed.contains("job Dimensions runs loads of several OLAP databases [HR, Sales]"), mixed);
		String separate = new JobCheck(l, jobs(job("default", "Standard", "<execution type=\"job\" nameref=\"SalesDims\"/><execution type=\"job\" nameref=\"HrDims\"/>"),
				job("SalesDims", "Standard", "<execution type=\"load\" nameref=\"Product\"/>"), job("HrDims", "Standard", "<execution type=\"load\" nameref=\"Dept\"/>")),
				List.of()).report("default", null);
		assertFalse(separate.contains("several OLAP databases"), separate);
	}
}
