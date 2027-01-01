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

package com.proclos.colibriweb.mcp;

import static com.proclos.colibriweb.mcp.EtlTools.*;
import static com.proclos.colibriweb.mcp.ToolSupport.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.ComponentResource;
import com.proclos.colibriweb.rest.etl.CubeReconcile;
import com.proclos.colibriweb.rest.etl.CubeReconciliation;
import com.proclos.colibriweb.rest.etl.DataResource;
import com.proclos.colibriweb.rest.etl.DependencyResource;
import com.proclos.colibriweb.rest.etl.EtlChecks;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;
import com.proclos.colibriweb.rest.etl.ExecutionResource;
import com.proclos.colibriweb.rest.etl.JobScheduleResource;
import com.proclos.colibriweb.rest.etl.ProjectListResource;
import com.proclos.colibriweb.rest.etl.ScheduleResource;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Prompt;
import io.quarkiverse.mcp.server.PromptArg;
import io.quarkiverse.mcp.server.PromptMessage;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;

/**
 * The ETL server's design, cube and job steps (plan ai-mcp-integration §6.2–§6.4): what connections offer, data
 * profiles, the project's OLAP databases, the dry run and reconciliation of a cube load, checking and scheduling jobs,
 * and the prompts that lead through them. Reads only, but for {@code schedule_job}.
 */
@McpServer(EtlMcpTools.SERVER)
public class EtlDesignTools {

	private static final Logger log = LogManager.getLogger(EtlDesignTools.class);

	@Inject
	McpSupport mcp;

	@Inject
	EtlRestSupport support;

	@Inject
	ProjectListResource projects;

	@Inject
	ComponentResource components;

	@Inject
	DependencyResource dependencies;

	@Inject
	DataResource data;

	@Inject
	CubeReconciliation reconciliation;

	@Inject
	EtlChecks checks;

	@Inject
	ExecutionResource executions;

	@Inject
	ScheduleResource schedules;

	@Inject
	JobScheduleResource jobSchedules;

	// ---------------------------------------------------------------- design (plan ai-mcp-integration §6.2)

	/** describe_connection shows at most this many metadata rows. */
	static final int MAX_METADATA_ROWS = 500;

	/** The useful columns of the JDBC metadata, by selector (the rest is driver detail). */
	private static final Map<String, List<String>> METADATA_COLUMNS = Map.of(
			"table", List.of("TABLE_SCHEM", "TABLE_NAME", "TABLE_TYPE", "REMARKS"),
			"column", List.of("TABLE_SCHEM", "TABLE_NAME", "COLUMN_NAME", "TYPE_NAME", "COLUMN_SIZE", "DECIMAL_DIGITS", "IS_NULLABLE", "REMARKS"),
			"primaryKey", List.of("TABLE_SCHEM", "TABLE_NAME", "COLUMN_NAME", "KEY_SEQ", "PK_NAME"),
			"foreignKey", List.of("FKTABLE_SCHEM", "FKTABLE_NAME", "FKCOLUMN_NAME", "PKTABLE_SCHEM", "PKTABLE_NAME", "PKCOLUMN_NAME", "KEY_SEQ", "FK_NAME"));

	@Tool(name = "describe_connection", description = "Shows what one of the project's connections offers, as the ETL editor's metadata "
			+ "browser: without selector, the selectors it has and their filters; with a selector, the metadata. A relational connection: "
			+ "table (tables and views), column (columns with types; filter tablePattern), primaryKey and foreignKey (the keys; filter "
			+ "tablePattern with a table's name, or none for all where the driver allows it: foreign keys show which tables refer to "
			+ "which, the fact and dimension tables of a star schema). Excel: worksheet. OLAP: database, cube, dimension, attribute. "
			+ "Filters take SQL patterns (% and _) or * for all. Start the design of a model here, then profile_data.",
			annotations = @Tool.Annotations(title = "Describe a connection", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = true))
	public String describeConnection(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The connection's name (describe_project lists them)") String connection,
			@ToolArg(description = "What to list (without it: the selectors)", required = false) String selector,
			@ToolArg(description = "Filters of the selector: name -> value, e.g. schemaPattern -> public, tablePattern -> orders", required = false)
			Map<String, String> filters,
			@ToolArg(description = "Rows to show (default and at most " + MAX_METADATA_ROWS + ")", required = false) Integer limit) {
		mcp.etlUser(Security.VIEW);
		EtlPayloads.ConnectionMetadata found = call(() -> checks.selectors(project, connection));
		if (found.selectors.isEmpty()) {
			return "Connection " + connection + " [" + found.type + "] has no metadata to browse; profile_data or preview_data with an extract on "
					+ "it show its data.";
		}
		if (blank(selector)) {
			StringBuilder out = new StringBuilder("Connection ").append(connection).append(" [").append(found.type).append("]. Selectors:\n");
			found.selectors.forEach((name, wanted) -> out.append("- ").append(name)
					.append(wanted.isEmpty() ? "" : " (filters: " + String.join(", ", wanted) + ")").append('\n'));
			return out.toString();
		}
		String sel = selector.trim();
		if (!found.selectors.containsKey(sel)) {
			throw new ToolCallException("Connection " + connection + " has no selector " + sel + "; it has "
					+ found.selectors.keySet() + ".");
		}
		EtlPayloads.RunRequest request = new EtlPayloads.RunRequest();
		request.settings = new HashMap<>(filters != null ? filters : Map.of());
		request.settings.put("selector", sel);
		request.timeout = 120;
		EtlPayloads.Execution e = (EtlPayloads.Execution) call(() -> data.metadata(project, "connections", connection, request)).getEntity();
		if (!e.finished) {
			return "The metadata read is still running after two minutes (execution " + e.id + "); narrow it with filters.";
		}
		if (e.errors != null && e.errors > 0 || blank(e.data)) {
			return "The metadata read failed: " + (e.firstError != null ? e.firstError : "no data") + " (execution " + e.id + ", read_execution has the log)";
		}
		List<List<String>> rows = DataResource.csv(e.data);
		if (rows.isEmpty()) {
			return "Nothing found.";
		}
		int max = limit == null || limit <= 0 ? MAX_METADATA_ROWS : Math.min(limit, MAX_METADATA_ROWS);
		return metadataTable(rows.get(0), rows.subList(1, rows.size()), METADATA_COLUMNS.get(sel), max);
	}

	/** Metadata rows as a table: the given columns where present (ignoring case), else every column with a value. */
	static String metadataTable(List<String> header, List<List<String>> rows, List<String> wanted, int max) {
		List<Integer> keep = new ArrayList<>();
		if (wanted != null) {
			for (String w : wanted) {
				for (int i = 0; i < header.size(); i++) {
					if (header.get(i).equalsIgnoreCase(w) || header.get(i).replace("_", "").equalsIgnoreCase(w.replace("_", ""))) {
						keep.add(i);
						break;
					}
				}
			}
		}
		if (keep.isEmpty()) {
			for (int i = 0; i < header.size(); i++) {
				int col = i;
				if (rows.stream().anyMatch(r -> col < r.size() && !r.get(col).isBlank())) {
					keep.add(i);
				}
			}
		}
		// a column empty in every row is left out (e.g. TABLE_SCHEM on a database without schemas)
		keep.removeIf(col -> rows.stream().noneMatch(r -> col < r.size() && !r.get(col).isBlank()));
		StringBuilder out = new StringBuilder();
		out.append(String.join(" | ", keep.stream().map(header::get).toList())).append('\n');
		for (List<String> r : rows.subList(0, Math.min(max, rows.size()))) {
			out.append(String.join(" | ", keep.stream().map(i -> i < r.size() ? oneLine(r.get(i), 200) : "").toList())).append('\n');
		}
		out.append('\n').append(rows.size()).append(rows.size() == 1 ? " row" : " rows");
		if (rows.size() > max) {
			out.append(", the first ").append(max).append(" shown; narrow it with filters");
		}
		return out.append('.').toString();
	}

	@Tool(name = "profile_data", description = "Profiles the data of an extract or transform for the design of a cube, computed on the "
			+ "server: per column its type, empty and distinct values, number and date ranges, and of its values only what the design "
			+ "needs: every value of a column with few values (the elements of a future dimension), the most frequent of one with some, "
			+ "only the shape (length, character pattern) of one with many (keys, names, free text). Between columns with few values, "
			+ "the dependencies (each value of A has one of B: levels of a hierarchy; one to one: code and name; numbers with decimals are left out). Reads a stored "
			+ "component (scope and name), an unsaved one (xml), or an SQL query on a relational connection (connection and query: "
			+ "select * from a table profiles the table). An unsaved one, a query and variables need the role etlmanager or etladmin. Up to max_rows rows within timeout_seconds; it says whether it saw all.",
			annotations = @Tool.Annotations(title = "Profile data", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = true))
	public String profileData(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "extracts or transforms (for a stored component)", required = false) String scope,
			@ToolArg(description = "The stored component's name", required = false) String name,
			@ToolArg(description = "The XML of an extract or transform to read without saving it", required = false) String xml,
			@ToolArg(description = "With query: the name of one of the project's relational connections", required = false) String connection,
			@ToolArg(description = "With connection: one SQL statement that only reads", required = false) String query,
			@ToolArg(description = "Variables for this read: name -> value", required = false) Map<String, String> variables,
			@ToolArg(description = "Rows to read (default and at most " + EtlChecks.MAX_PROFILE_ROWS + ")", required = false) Integer max_rows,
			@ToolArg(description = "Seconds until the read stops (default 60, at most " + EtlChecks.MAX_PROFILE_SECONDS + ")", required = false) Integer timeout_seconds,
			@ToolArg(description = "Show every value of columns with up to this many values (default and at most " + EtlChecks.ALL_VALUES + ")",
					required = false) Integer all_values_up_to,
			@ToolArg(description = "Show the most frequent values of columns with up to this many values (default and at most " + EtlChecks.TOP_VALUES
					+ ")", required = false) Integer top_values_up_to) {
		mcp.etlUser(Security.VIEW);
		EtlPayloads.ProfileRequest request = new EtlPayloads.ProfileRequest();
		request.xml = blank(xml) || blank(name) ? xml : withSecretsTx(support, project, scope, name, xml);
		request.connection = connection;
		request.query = query;
		request.variables = variables;
		request.maxRows = max_rows;
		request.timeout = timeout_seconds;
		request.allValuesUpTo = all_values_up_to;
		request.topValuesUpTo = top_values_up_to;
		return call(() -> checks.profile(project, scope, name, request)).report;
	}

	@Tool(name = "describe_olap", description = "Shows the OLAP structures the project reaches through its Olap connections: each "
			+ "database with its cubes (and their dimensions) and its dimensions (element counts, levels, top elements, attributes). Read "
			+ "it before you propose a model: reuse a database's dimensions (time, organisers, …) rather than building them again.",
			annotations = @Tool.Annotations(title = "Describe the project's OLAP databases", readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public String describeOlap(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "Only this connection", required = false) String connection) {
		mcp.etlUser(Security.VIEW);
		List<EtlPayloads.OlapDatabase> databases = call(() -> checks.olap(project, blank(connection) ? null : connection));
		if (databases.isEmpty()) {
			return blank(connection) ? "Project " + project + " has no active OLAP connection. A new Olap connection names a database of "
					+ "this installation: ask the user which one (save_component, scope connections)." : "No active OLAP connection " + connection + ".";
		}
		StringBuilder out = new StringBuilder();
		for (EtlPayloads.OlapDatabase db : databases) {
			out.append("# Connection ").append(String.join(", ", db.connections)).append(" [").append(db.type).append("] → database ").append(db.database).append("\n\n");
			if (db.error != null) {
				out.append("Not readable: ").append(db.error).append("\n\n");
			} else if (!db.exists) {
				out.append("The database does not exist yet (a dimension load creates it).\n\n");
			} else {
				olapDatabase(out, db);
			}
		}
		return out.toString();
	}

	private static void olapDatabase(StringBuilder out, EtlPayloads.OlapDatabase db) {
		out.append("## Cubes\n\n");
		if (db.cubes.isEmpty()) {
			out.append("None.\n");
		}
		for (EtlPayloads.OlapCube cube : db.cubes) {
			out.append("- ").append(cube.name).append(": ").append(String.join(", ", cube.dimensions)).append('\n');
		}
		out.append("\n## Dimensions\n\n");
		for (EtlPayloads.OlapDimension dim : db.dimensions) {
			out.append("- ").append(dim.name).append(dim.type != null ? " [" + dim.type + "]" : "").append(": ").append(dim.elements).append(" elements, ").append(dim.baseElements)
					.append(" base, ").append(dim.levels).append(" levels");
			if (dim.topCount > 0 && dim.topCount < dim.elements) {
				out.append("; top: ").append(String.join(", ", dim.tops)).append(dim.topCount > dim.tops.size() ? " … (" + dim.topCount + ")" : "");
			}
			if (!dim.attributes.isEmpty()) {
				out.append("; attributes: ").append(String.join(", ", dim.attributes));
			}
			out.append('\n');
		}
		out.append('\n');
	}

	// ---------------------------------------------------------------- the cube step (plan ai-mcp-integration §6.3)

	@Tool(name = "check_cube_load", description = "A dry run of a Cube load: reads its source and compares it with the OLAP database "
			+ "as the load would, without writing anything. Reports per dimension the values that are no elements (with examples of the "
			+ "dimension's base elements, so a wrong date or name format shows) or are consolidated elements, whether the cube exists "
			+ "with these dimensions (or would be recreated), the value column, rows sharing coordinates, the other columns "
			+ "(drill-through candidates) and drill-through without ids. Give a stored load (name), an unsaved one (xml), and "
			+ "optionally an unsaved source for it (source_xml; this and variables need the role etlmanager or etladmin). Run it before "
			+ "saving or running a cube load.",
			annotations = @Tool.Annotations(title = "Check a cube load", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = true))
	public String checkCubeLoad(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The stored Cube load's name", required = false) String name,
			@ToolArg(description = "The XML of a Cube load to check without saving it", required = false) String xml,
			@ToolArg(description = "The XML of an extract or transform to read instead of the load's source (unsaved)", required = false)
			String source_xml,
			@ToolArg(description = "Variables for the read: name -> value", required = false) Map<String, String> variables,
			@ToolArg(description = "Rows to read (default and at most " + EtlChecks.MAX_CHECK_ROWS + ")", required = false) Integer max_rows,
			@ToolArg(description = "Seconds until the read stops (default 120, at most " + EtlChecks.MAX_CHECK_SECONDS + ")", required = false)
			Integer timeout_seconds) {
		mcp.etlUser(Security.VIEW);
		EtlPayloads.LoadCheckRequest request = new EtlPayloads.LoadCheckRequest();
		request.xml = xml;
		request.sourceXml = source_xml;
		request.variables = variables;
		request.maxRows = max_rows;
		request.timeout = timeout_seconds;
		return call(() -> checks.load(project, name, request)).report;
	}

	@Tool(name = "reconcile_cube", description = "After a Cube load has run: compares the totals of its source with the cube's base cells, "
			+ "per measure (the dimension of type MEASURE) and, with by, per element of one more dimension (e.g. the years). Differences "
			+ "show rows not written (elements missing, consolidated elements) or double counting; groups only in the cube come from "
			+ "other loads or older data. Reads only.", annotations = @Tool.Annotations(title = "Reconcile a cube with its source",
					readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = true))
	public String reconcileCube(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The stored Cube load's name") String name,
			@ToolArg(description = "A dimension of the cube to compare per element (its values as the source has them)", required = false) String by,
			@ToolArg(description = "Variables for the source's read: name -> value", required = false) Map<String, String> variables,
			@ToolArg(description = "Rows to read from source and cube each (default and at most " + CubeReconciliation.MAX_ROWS + ")", required = false)
			Integer max_rows,
			@ToolArg(description = "Seconds per read (default 300, at most 600)", required = false) Integer timeout_seconds) {
		mcp.etlUser(Security.VIEW);
		CubeReconciliation.Result r = call(() -> reconciliation.reconcile(project, name, by, variables, max_rows, timeout_seconds));
		StringBuilder out = new StringBuilder("# Reconciliation of cube ").append(r.cube()).append(" with the source of ").append(name).append("\n\n");
		out.append("Source: ").append(r.sourceRead().rows()).append(" rows").append(partial(r.sourceRead()))
				.append("; cube: ").append(r.cubeRead().rows()).append(" base cells").append(partial(r.cubeRead()))
				.append(". Grouped by ").append(r.groupedBy().isEmpty() ? "nothing (the total)" : r.groupedBy())
				.append(r.measureDimension() == null ? " (the cube has no MEASURE dimension)" : "").append(".\n\n");
		out.append(CubeReconcile.table(r.comparison(), r.groupedBy()));
		return out.toString();
	}

	private static String partial(CubeReconciliation.Read read) {
		return read.complete() ? "" : " (not all: the figures are partial" + (read.error() != null ? "; " + read.error() : "") + ")";
	}

	// ---------------------------------------------------------------- the job step (plan ai-mcp-integration §6.4)

	@Tool(name = "check_job", description = "Checks a job without running it: how it runs (sub-jobs expanded, ExternalJob calls, what "
			+ "each load writes: a dimension or a cube of a database) and the problems: a cube load before or without the loads of its "
			+ "dimensions, a dimension load in elements mode create after its cube's load (it deletes the cube), parallel steps writing "
			+ "the same dimension or cube, cycles, dimensions only another project builds (call that project with an ExternalJob), loads "
			+ "the job doesn't run. By convention the default job runs the project: one sub-job for the dimensions, one per cube; with "
			+ "several OLAP databases one sub-job per database, each with that structure (a job mixing databases is noted).",
			annotations = @Tool.Annotations(title = "Check a job", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String checkJob(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The job (default: default)", required = false) String job) {
		mcp.etlUser(Security.VIEW);
		return call(() -> checks.job(project, blank(job) ? "default" : job.trim())).report;
	}

	@Tool(name = "schedule_job", description = "Shows or sets when a job runs by itself. Without schedule and manual: the job's schedule "
			+ "and the installation's intervals (label, cron, how many jobs use each). With schedule (an interval's label or id, or a Quartz "
			+ "cron with seconds, e.g. 0 30 2 * * ?): the job runs on it; prefer an existing interval (a new cron creates an interval for the whole "
			+ "installation, which stays when the job goes). manual true: the job is no longer "
			+ "started by itself. Only when the user asks, typically a nightly run of the default job. Never a service. Needs the role "
			+ "etlmanager or etladmin for a change.", annotations = @Tool.Annotations(title = "Schedule a job", readOnlyHint = false,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String scheduleJob(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The job (default: default)", required = false) String job,
			@ToolArg(description = "An existing interval's label or id, or a cron", required = false) String schedule,
			@ToolArg(description = "true: never started by itself", required = false) Boolean manual) {
		String name = blank(job) ? "default" : job.trim();
		boolean change = !blank(schedule) || manual != null;
		ColibriUser user = mcp.etlUser(change ? Security.MANAGE : Security.VIEW);
		EtlPayloads.JobSchedule current = call(() -> jobSchedules.get(project, name));
		List<EtlPayloads.Schedule> intervals = call(() -> schedules.list());
		if (!change) {
			StringBuilder out = new StringBuilder("Job ").append(project).append('.').append(name).append(": ").append(scheduleText(current, intervals))
					.append("\n\nIntervals of this installation:\n");
			for (EtlPayloads.Schedule i : intervals) {
				out.append("- ").append(blank(i.label) ? i.cron : i.label + " (" + i.cron + ")").append(", id ").append(i.id).append(", used by ")
						.append(i.jobs == null ? 0 : i.jobs.size()).append(" jobs").append(Boolean.FALSE.equals(i.active) ? ", inactive" : "").append('\n');
			}
			return out.toString();
		}
		if (Boolean.TRUE.equals(current.service)) {
			throw new ToolCallException("Job " + name + " runs as a service; its schedule is changed in the ETL editor, not through an AI client.");
		}
		EtlPayloads.JobSchedule body = new EtlPayloads.JobSchedule();
		body.service = false;
		if (!blank(schedule)) {
			String wanted = schedule.trim();
			EtlPayloads.Schedule found = intervals.stream().filter(i -> String.valueOf(i.id).equals(wanted) || wanted.equalsIgnoreCase(i.label)
					|| wanted.equals(i.cron)).findFirst().orElse(null);
			if (found != null) {
				body.scheduleId = found.id;
			} else {
				body.cron = wanted;
			}
			body.manual = manual != null ? manual : false;
		} else {
			body.manual = manual;
		}
		EtlPayloads.JobSchedule result = call(() -> jobSchedules.put(project, name, body));
		log.info("MCP: " + user.getUsername() + " set the schedule of " + project + ".jobs." + name + " (" + (body.scheduleId != null ? "interval " + body.scheduleId
				: body.cron != null ? body.cron : "") + (Boolean.TRUE.equals(body.manual) ? ", manual" : "") + ") through an AI client");
		return "Job " + project + "." + name + ": " + scheduleText(result, call(() -> schedules.list())) + ".";
	}

	private static String scheduleText(EtlPayloads.JobSchedule s, List<EtlPayloads.Schedule> intervals) {
		String interval = s.scheduleId == null ? null : intervals.stream().filter(i -> s.scheduleId.equals(i.id)).findFirst()
				.map(i -> blank(i.label) || i.label.equals(i.cron) ? i.cron : i.label + " (" + i.cron + ")").orElse(s.cron);
		if (Boolean.TRUE.equals(s.service)) {
			return "runs as a service" + (interval != null ? ", rerun " + interval : "");
		}
		if (interval == null || Boolean.TRUE.equals(s.manual)) {
			return "not started by itself (manual)" + (interval != null ? "; its interval " + interval + " is kept" : "");
		}
		return "runs " + interval + (Boolean.TRUE.equals(s.scheduled) ? "" : " (not scheduled on this server now: scheduled jobs may be switched off here)");
	}

	@Prompt(name = "build_job", title = "Build the job of a project", description = "Builds or completes the project's default job by the "
			+ "convention (a sub-job for the dimensions, one per cube; one such tree per OLAP database), checks it, and schedules it only on request.")
	PromptMessage buildJob(@PromptArg(name = "project", description = "The ETL project") String project) {
		return PromptMessage.withUserRole("""
				Build or complete the job of the ETL project %s. Conventions:

				1. One job named default runs the project ("run the project" means running it). Below it one sub-job for all \
				dimension loads and one sub-job per cube with the cube's load (usually one cube). When the project loads several \
				OLAP databases (unrelated data, each with its own connection), default runs one sub-job per database instead, \
				and each of them has that structure below it (e.g. Salaries → SalariesDimensions, SalariesCubes): never one \
				dimensions job across databases. Keep what the project already has where it follows this; tell me where it doesn't.
				2. Serial (Standard). Parallel only if I ask; Groovy jobs only if I ask. The steps always go into \
				<executions> (<executions><execution type="job" nameref="Dimensions" /></executions>).
				3. Dimensions that another project builds: call that project's job with an ExternalJob before the cube load.
				4. check_job until it finds no problems; show me the job tree, then save what I agree to (validate first).
				5. Run only when I ask (run_component on the default job); then read_execution and reconcile_cube for each cube.
				6. A schedule only if I ask (schedule_job), typically nightly for the default job, on an existing interval where \
				one fits. Never a service.
				""".formatted(project));
	}

	@Prompt(name = "build_cube_load", title = "Build the load of a cube", description = "Builds the steps from the fact source to the "
			+ "Cube load once the dimensions are settled, checks them with a dry run, and reconciles the cube after a run.")
	PromptMessage buildCubeLoad(@PromptArg(name = "project", description = "The ETL project") String project,
			@PromptArg(name = "cube", description = "The cube to fill", required = false) String cube) {
		return PromptMessage.withUserRole("""
				Build the load of the cube %s in the ETL project %s. The dimensions are settled (describe_olap shows them with their \
				types; their dimension loads in describe_project). Work in these steps:

				1. Read the agreed model (describe_project: the guide) and the dimension loads (get_component): how each dimension \
				names its elements. Element names are unique in a dimension; where the dimension load builds a technical name from \
				keys, build the same name by the same rule.
				2. Write the source of the cube load, in the source database's SQL wherever possible (the connection's type is its \
				dialect), and ETL transforms only where SQL can't (files, Excel, joins across sources, OLAP or tree sources): \
				the cube's grain (GROUP BY), keys to element names, dates to the time dimension's element names, measure columns \
				to rows of the MEASURE dimension, constant columns for dimensions the source doesn't fill, the value last. \
				Check each step with preview_data.
				3. Drill-through: if the fact rows carry further interesting data (references outside the dimensions: order or \
				booking numbers, texts), put them as extra columns before the value, map the dimension columns with \
				cube/dimensions, and add <drillthrough ids="true"/>; otherwise leave drill-through off. Always ids="true".
				4. The Cube load: mode update (a full load); unknown elements warning. Incremental loads only if I ask for them.
				5. check_cube_load until it finds no problems; then show me the result and save what I agree to (validate first). \
				The job: the default job runs a sub-job for the dimension loads, then one per cube; a second, unrelated OLAP \
				database gets its own connection and its own sub-job tree under default (the prompt build_job, check_job).
				6. Run only when I ask; afterwards reconcile_cube (per measure, and by the time dimension's years if useful).
				""".formatted(blank(cube) ? "(ask me which)" : cube, project));
	}

	@Prompt(name = "design_cube", title = "Design a cube from a project's data", description = "Analyses the data reachable through an ETL "
			+ "project's connections and proposes a dimensional model (cubes, dimensions, measures, meanings) before anything is built.")
	PromptMessage designCube(@PromptArg(name = "project", description = "The ETL project") String project,
			@PromptArg(name = "goal", description = "What the cube shall answer, in a few words", required = false) String goal) {
		return PromptMessage.withUserRole("""
				Design an OLAP model for the ETL project %s%s. Work in these steps and wait for my agreement after step 4:

				1. describe_project: its connections, existing components and guide. describe_olap: the OLAP databases it already has; \
				reuse their dimensions where they fit. When one of their cubes already holds the facts (describe_olap shows its dimensions; \
				try a Cube extract on it in preview_data), read that cube instead of the source system again and take only \
				what it lacks from the source (codes, attributes): the new cube then adds up to the same totals.
				2. describe_connection on the source connections: tables, columns, primary and foreign keys (a fact table refers to \
				dimension tables).
				3. profile_data on the candidate tables or extracts: types, value lists of columns with few values, dependencies \
				between columns (levels of a hierarchy).
				4. Propose the model: each cube with its grain (one cell = what), its dimensions with levels, hierarchies and \
				attributes (code and name: element and attribute; an element name exists once per dimension, so codes repeated on \
				two levels need a prefix), its measures and how they add up (OLAP consolidates by summing \
				and has no rules: for an average or a ratio, store its parts, e.g. a count measure Employees beside the amounts, and \
				compute it in KJUB as a dynamic element of the measure dimension, an Element Selection of the parts with the \
				operation SCRIPT, e.g. `return Employees ? Total_Pay / Employees : 0`; read_reference(page="loads", \
				section="Dimension"). A stock, such as a balance on a date, must not be added up over time: say how it is to be \
				read), the meanings of coded elements, the size (elements per dimension, filled cells), the source of each part, \
				and your open questions. Say what is your guess.
				5. After I agree: write the extracts, transforms, dimension loads, cube load and a job; check each with \
				validate_component and preview_data, save only what I agreed to, and run only when I ask. Write the agreed model as \
				the project's guide (set_project_guide), with the averages and ratios as dynamic elements: name each with its \
				formula, for me to create in KJUB (project editor, the dimension's Dynamics); this server doesn't create them.
				""".formatted(project, blank(goal) ? "" : " (goal: " + goal + ")"));
	}

}
