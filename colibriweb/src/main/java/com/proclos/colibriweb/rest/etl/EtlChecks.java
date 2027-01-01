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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Errors;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IElement;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * What a designer asks before saving or running something: the profile of an extract's data, the dry run of a cube load, the
 * check of a job, the OLAP structures a project reaches, what a connection offers. One class for the ETL API
 * ({@link CheckResource}) and the ETL MCP server; each result carries its text as {@code report}. Reads only. The callers
 * check the permission, the project is looked up as the caller may see it.
 */
@ApplicationScoped
public class EtlChecks {

	public static final int MAX_PROFILE_ROWS = 100_000;
	public static final int MAX_PROFILE_SECONDS = 300;
	public static final int MAX_CHECK_ROWS = 1_000_000;
	public static final int MAX_CHECK_SECONDS = 600;
	public static final int ALL_VALUES = DataProfile.ALL_VALUES;
	public static final int TOP_VALUES = DataProfile.TOP_VALUES;

	@Inject
	EtlRestSupport support;

	@Inject
	DataResource data;

	@Inject
	CubeReconciliation reconciliation;

	/** The profile of a stored extract or transform, or of the request's unsaved XML or query. */
	public EtlPayloads.Profile profile(String project, String scope, String name, EtlPayloads.ProfileRequest r) throws Exception {
		int rows = atMost(r.maxRows, MAX_PROFILE_ROWS, MAX_PROFILE_ROWS);
		int seconds = atMost(r.timeout, 60, MAX_PROFILE_SECONDS);
		int all = r.allValuesUpTo == null || r.allValuesUpTo < 0 ? ALL_VALUES : r.allValuesUpTo;
		int top = r.topValuesUpTo == null || r.topValuesUpTo < 0 ? TOP_VALUES : r.topValuesUpTo;
		EtlPayloads.AdhocDataRequest adhoc = null;
		if (!blank(r.query) || !blank(r.xml)) {
			adhoc = new EtlPayloads.AdhocDataRequest();
			if (!blank(r.query)) {
				adhoc.connection = r.connection;
				adhoc.query = r.query;
			} else {
				adhoc.xml = r.xml;
			}
			adhoc.variables = r.variables;
		} else if (blank(scope) || blank(name)) {
			throw EtlApiException.badRequest("Give scope and name of a stored extract or transform, its xml, or connection and query");
		}
		DataProfile[] profile = new DataProfile[1];
		DataResource.RowsRead read = data.readRows(project, scope, name, adhoc, r.variables, rows, seconds, new DataResource.RowSink() {
			@Override
			public void header(Row template) {
				profile[0] = new DataProfile(template.getColumnNames(), all, top);
			}

			@Override
			public void row(Row row) {
				profile[0].add(CubeReconciliation.values(row));
			}
		});
		String error = failure("The read", read, profile[0] == null ? 0 : profile[0].rows(), profile[0] == null);
		EtlPayloads.Profile result = profile[0].result(error == null && !read.truncated() && !read.timedOut(), stoppedBy(read, rows, seconds, error));
		result.report += errorLine(error, read);
		result.execution = read.execution().id;
		return result;
	}

	/** The dry run of a cube load: a stored one, or the request's unsaved XML. */
	public EtlPayloads.LoadCheck load(String project, String name, EtlPayloads.LoadCheckRequest r) throws Exception {
		CubeLoadSpec spec = blank(r.xml) ? reconciliation.spec(project, name) : CubeReconciliation.parse(r.xml);
		int rows = atMost(r.maxRows, MAX_CHECK_ROWS, MAX_CHECK_ROWS);
		int seconds = atMost(r.timeout, 120, MAX_CHECK_SECONDS);
		CubeLoadCheck[] check = new CubeLoadCheck[1];
		DataResource.RowSink sink = new DataResource.RowSink() {
			@Override
			public void header(Row template) {
				check[0] = new CubeLoadCheck(spec, template.getColumnNames());
			}

			@Override
			public void row(Row row) {
				check[0].add(CubeReconciliation.values(row));
			}
		};
		DataResource.RowsRead read;
		if (blank(r.sourceXml)) {
			read = reconciliation.readSource(project, spec, r.variables, rows, seconds, sink);
		} else {
			EtlPayloads.AdhocDataRequest adhoc = new EtlPayloads.AdhocDataRequest();
			adhoc.xml = r.sourceXml;
			adhoc.variables = r.variables;
			read = data.readRows(project, null, null, adhoc, r.variables, rows, seconds, sink);
		}
		String error = failure("The source", read, check[0] == null ? 0 : check[0].rows(), check[0] == null);
		Olap target = olapTargets(project, spec, check[0].dimensions());
		boolean complete = error == null && !read.truncated() && !read.timedOut();
		String report = check[0].report(target.dimensions(), target.cube(), complete, stoppedBy(read, rows, seconds, error));
		EtlPayloads.LoadCheck result = check[0].result(report + errorLine(error, read), complete);
		result.execution = read.execution().id;
		return result;
	}

	/** The error that ended a read after some rows, null without one; a read without any row is refused (409). */
	private static String failure(String what, DataResource.RowsRead read, long rows, boolean noHeader) {
		EtlPayloads.Execution e = read.execution();
		boolean errors = e.errors != null && e.errors > 0;
		if (noHeader || (errors && rows == 0)) {
			throw EtlApiException.conflict(what + " could not be read: "
					+ (read.timedOut() ? "stopped by the time limit" : e.firstError != null ? e.firstError : "no rows") + " (execution " + e.id + ")");
		}
		return errors && !read.timedOut() ? e.firstError : null;
	}

	private static String stoppedBy(DataResource.RowsRead read, int rows, int seconds, String error) {
		return read.timedOut() ? "stopped after " + seconds + " s" : read.truncated() ? "the limit of " + rows + " rows reached" : error != null ? "ended by an error" : null;
	}

	private static String errorLine(String error, DataResource.RowsRead read) {
		return error == null ? "" : "\nThe read ended with an error: " + error + " (execution " + read.execution().id + ").";
	}

	private static int atMost(Integer value, int standard, int max) {
		return value == null || value <= 0 ? standard : Math.min(value, max);
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	/** The target database of a Cube load: its dimensions (all of them, by lower-case name) and the cube, if it exists. */
	private record Olap(Map<String, CubeLoadCheck.Target> dimensions, CubeLoadCheck.Cube cube) {
	}

	private Olap olapTargets(String project, CubeLoadSpec spec, List<String> needed) {
		return QuarkusTransaction.requiringNew().call(() -> {
			IDatabase db = reconciliation.database(project, spec);
			if (db == null) {
				return new Olap(Map.of(), null);
			}
			Map<String, CubeLoadCheck.Target> targets = new HashMap<>();
			Set<String> wanted = new HashSet<>();
			needed.forEach(n -> wanted.add(n.toLowerCase()));
			ICube cube = db.getCubeByName(spec.cube());
			if (cube != null) {
				for (var d : cube.getDimensions()) {
					wanted.add(d.getName().toLowerCase());
				}
			}
			for (var dim : db.getDimensions(false)) {
				if (!wanted.contains(dim.getName().toLowerCase())) {
					continue;
				}
				Map<String, Boolean> elements = new HashMap<>();
				List<String> bases = new ArrayList<>();
				for (var el : dim.getElements()) {
					boolean consolidated = el.getType() == IElement.ElementType.ELEMENT_CONSOLIDATED;
					elements.put(el.getName(), consolidated);
					if (!consolidated && bases.size() < 5) {
						bases.add(el.getName());
					}
				}
				String type;
				try {
					type = String.valueOf(new DimensionMetadataUtil(db, dim.getName()).getDimensionType());
				} catch (Exception e) {
					type = null;
				}
				targets.put(dim.getName().toLowerCase(), new CubeLoadCheck.Target(dim.getName(), elements, type, bases));
			}
			CubeLoadCheck.Cube existing = cube == null ? null
					: new CubeLoadCheck.Cube(cube.getName(), Arrays.stream(cube.getDimensions()).map(d -> d.getName()).toList());
			return new Olap(targets, existing);
		});
	}

	/** The check of a job ("default" may be missing: then the result says what the convention is). */
	public EtlPayloads.JobCheckResult job(String project, String entry) {
		return QuarkusTransaction.requiringNew().call(() -> checkJob(project, entry));
	}

	private EtlPayloads.JobCheckResult checkJob(String project, String entry) {
		Project p = support.project(project);
		Map<String, String> databases = new HashMap<>();
		Map<String, Connection> byDatabase = new HashMap<>();
		Map<String, String> variables = variables(p);
		for (var c : p.getConnections()) {
			if (Boolean.TRUE.equals(c.getActive()) && c.isOlap()) {
				String db = JobCheck.resolve(c.getDatabaseName(), variables);
				databases.put(c.getName(), db);
				byDatabase.putIfAbsent(db, c);
			}
		}
		JobCheck.CubeDims cubeDims = (db, cube) -> {
			try {
				var conn = byDatabase.get(db);
				var database = conn != null ? conn.getDatabase() : null;
				var found = database != null ? database.getCubeByName(cube) : null;
				return found == null ? null : Arrays.stream(found.getDimensions()).map(d -> d.getName()).toList();
			} catch (Exception e) {
				return null;
			}
		};
		Map<String, JobCheck.Source> sources = new HashMap<>();
		p.getExtracts().forEach(e -> sources.put(e.getName(), new JobCheck.Source(e.getType(), e.getComponentXML())));
		p.getTransforms().forEach(t -> sources.put(t.getName(), new JobCheck.Source(t.getType(), t.getComponentXML())));
		Set<String> lackingCalendar = new HashSet<>();
		Map<String, JobCheck.LoadInfo> loads = new LinkedHashMap<>();
		for (var l : p.getLoads()) {
			if (Boolean.TRUE.equals(l.getActive())) {
				loads.put(l.getName(), JobCheck.LoadInfo.parse(l.getName(), l.getType(), l.getComponentXML(), databases, cubeDims));
				if ("Dimension".equals(l.getType()) && JobCheck.lacksCalendar(l.getComponentXML(), sources, databases.keySet())) {
					lackingCalendar.add(l.getName());
				}
			}
		}
		Map<String, JobCheck.JobInfo> jobs = new LinkedHashMap<>();
		for (var j : p.getJobs()) {
			if (Boolean.TRUE.equals(j.getActive())) {
				jobs.put(j.getName(), JobCheck.JobInfo.parse(j.getName(), j.getType(), j.getComponentXML()));
			}
		}
		// dimension loads of other projects on the same databases
		Set<String> dbs = JobCheck.databases(loads);
		List<JobCheck.Elsewhere> elsewhere = new ArrayList<>();
		Set<String> visible = new HashSet<>(support.visibleProjectNames());
		if (!dbs.isEmpty()) {
			for (var l : support.em().createQuery("from Load l where l.type = 'Dimension' and l.active = true and l.project <> :p",
					Load.class).setParameter("p", p).getResultList()) {
				Map<String, String> theirs = new HashMap<>();
				Map<String, String> theirVariables = variables(l.getProject());
				for (var c : l.getProject().getConnections()) {
					if (c.isOlap()) {
						theirs.put(c.getName(), JobCheck.resolve(c.getDatabaseName(), theirVariables));
					}
				}
				JobCheck.LoadInfo info = JobCheck.LoadInfo.parse(l.getName(), l.getType(), l.getComponentXML(), theirs, null);
				if (info.database() != null && dbs.contains(info.database())) {
					elsewhere.add(new JobCheck.Elsewhere(l.getProject().getName(), l.getName(), info.database(), info.target(), visible.contains(l.getProject().getName())));
				}
			}
		}
		String schedule = null;
		var entity = support.findComponent(p, Scope.jobs, entry);
		if (entity instanceof Job j) {
			String own = j.describeOwnRun();
			schedule = own != null && !Boolean.TRUE.equals(j.getIsManual()) ? own : "none (started by hand or by other jobs)";
		}
		JobCheck check = new JobCheck(loads, jobs, elsewhere, lackingCalendar);
		EtlPayloads.JobCheckResult result = new EtlPayloads.JobCheckResult();
		result.report = check.report(entry, schedule);
		result.job = entry;
		result.exists = jobs.containsKey(entry);
		result.problems = check.problems();
		result.notes = check.notes();
		result.ok = result.exists && result.problems.isEmpty();
		result.schedule = schedule;
		return result;
	}

	/** A project's variables with their values (for ${…} in database names). */
	private static Map<String, String> variables(Project p) {
		Map<String, String> v = new HashMap<>();
		for (var variable : p.getVariables()) {
			if (variable.getName() != null && variable.getValue() != null) {
				v.put(variable.getName(), variable.getValue());
			}
		}
		return v;
	}

	/** The OLAP databases the project's active connections reach, each once, with their cubes and dimensions. */
	public List<EtlPayloads.OlapDatabase> olap(String project, String connection) {
		return QuarkusTransaction.requiringNew().call(() -> {
			Map<String, EtlPayloads.OlapDatabase> found = new LinkedHashMap<>();
			List<Connection> connections = support.project(project).getConnections().stream()
					.filter(c -> Boolean.TRUE.equals(c.getActive()) && c.isOlap() && (connection == null || c.getName().equals(connection)))
					.sorted(Comparator.comparing(c -> c.getName().toLowerCase())).toList();
			for (Connection c : connections) {
				String key = c.getType() + "/" + c.getDatabaseName();
				EtlPayloads.OlapDatabase known = found.get(key);
				if (known == null) {
					found.put(key, known = olapDatabase(c));
				}
				known.connections.add(c.getName());
			}
			return new ArrayList<>(found.values());
		});
	}

	private static EtlPayloads.OlapDatabase olapDatabase(Connection c) {
		EtlPayloads.OlapDatabase out = new EtlPayloads.OlapDatabase();
		out.connections = new ArrayList<>();
		out.type = c.getType();
		out.database = c.getDatabaseName();
		try {
			IDatabase db = c.getDatabase();
			out.exists = db != null;
			if (db == null) {
				return out;
			}
			// without the system and attribute cubes and dimensions (#_…)
			List<EtlPayloads.OlapCube> cubes = new ArrayList<>();
			for (ICube cube : db.getCubes(false)) {
				if (!cube.getName().startsWith("#_")) {
					EtlPayloads.OlapCube k = new EtlPayloads.OlapCube();
					k.name = cube.getName();
					k.dimensions = Arrays.stream(cube.getDimensions()).map(d -> d.getName()).toList();
					cubes.add(k);
				}
			}
			List<EtlPayloads.OlapDimension> dimensions = new ArrayList<>();
			for (var dim : db.getDimensions(false)) {
				if (dim.getName().startsWith("#_")) {
					continue;
				}
				EtlPayloads.OlapDimension d = new EtlPayloads.OlapDimension();
				d.name = dim.getName();
				try {
					var t = new DimensionMetadataUtil(db, dim.getName()).getDimensionType();
					d.type = t == null || t == DimensionMetadataUtil.DimensionTypes.NORMAL ? null : t.name();
				} catch (Exception e) {
					// no metadata
				}
				d.elements = dim.getElements().length;
				d.baseElements = dim.getBaseElementCount();
				d.levels = dim.getLevelsCount();
				var roots = dim.getRootElements();
				d.topCount = roots.length;
				d.tops = Arrays.stream(roots).limit(5).map(e -> e.getName()).toList();
				var attributes = dim.getAttributes();
				d.attributes = attributes == null ? List.of() : Arrays.stream(attributes).map(a -> a.getName()).toList();
				dimensions.add(d);
			}
			out.cubes = cubes;
			out.dimensions = dimensions;
		} catch (Exception e) {
			out.error = Errors.describe(e);
		}
		return out;
	}

	/** What a connection's metadata read can list, with the filters each takes. */
	public EtlPayloads.ConnectionMetadata selectors(String project, String connection) {
		EtlPayloads.ConnectionMetadata out = new EtlPayloads.ConnectionMetadata();
		Locator locator = QuarkusTransaction.requiringNew().call(() -> {
			Project p = support.project(project);
			var c = support.component(p, Scope.connections, connection);
			out.type = c.getType();
			return EtlRestSupport.locator(p.getName(), Scope.connections, c.getName());
		});
		MetadataCriteria[] criterias;
		try {
			criterias = ((IConnection) ConfigManager.getInstance().getComponent(locator, IContext.defaultName)).getMetadataCriterias();
		} catch (Exception e) {
			throw EtlApiException.conflict("The connection could not be opened: " + Errors.describe(e));
		}
		out.selectors = new LinkedHashMap<>();
		if (criterias != null) {
			for (MetadataCriteria c : criterias) {
				out.selectors.put(c.getName(), c.getFilters() == null ? List.of() : List.of(c.getFilters()));
			}
		}
		return out;
	}
}
