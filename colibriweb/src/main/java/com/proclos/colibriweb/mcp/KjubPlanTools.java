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

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.rest.olap.PlanningResource;
import com.proclos.etl.core.util.Errors;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;

/**
 * Planning through the KJUB MCP server: the planning cubes of a connection, writing plan variants, copying a version,
 * saving or undoing. The OLAP API's {@link PlanningResource} does the work, so its checks apply: the permission
 * {@code plan} (roles planner, viewadmin), the caller's dimension access, the embedded engine. Writes go into the
 * caller's API edit session (the same as the API's), which {@code save_plan} keeps and {@code undo_plan} takes back.
 */
@McpServer(KjubMcpTools.SERVER)
public class KjubPlanTools {

	private static final Logger log = LogManager.getLogger(KjubPlanTools.class);

	private static final ObjectMapper JSON = new ObjectMapper();

	@Inject
	McpSupport support;

	@Inject
	PlanningResource planning;

	static final String CELL_HELP = "The cell as a JSON object: dimension name -> element name, e.g. {\"Plan version\": \"Plan\", \"Time\": \"2027\", "
			+ "\"Measure\": \"Order intake\"}. A dimension left out takes its single top element; the plan dimension must name an open variant.";

	@Tool(name = "list_planning_cubes", description = "Lists the cubes of a connection that can be planned (they have a plan dimension): the "
			+ "actual element (the real figures, read-only), the plan variants (open = writable, locked; and who edits one now), the "
			+ "comparisons (read-only), the measure and time dimensions, and whether you may plan (roles planner or viewadmin). Planning needs "
			+ "the embedded engine (the subscription).", annotations = @Tool.Annotations(title = "List planning cubes", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listPlanningCubes(@ToolArg(description = "The connection (project/connection)") String connection) {
		support.kjubUser();
		Connection c = support.connection(connection);
		PlanningResource.PlanningCubes p = ToolSupport.call(() -> planning.cubes(c.getId()));
		if (p.cubes().isEmpty()) {
			return "No cube of " + McpSupport.qualifiedName(c) + " has a plan dimension.";
		}
		StringBuilder sb = new StringBuilder("Planning cubes of " + McpSupport.qualifiedName(c) + (p.mayPlan() ? " (you may plan)" : " (you may not plan: "
				+ "the role planner or viewadmin is needed)") + ":\n");
		for (PlanningResource.PlanningCube cube : p.cubes()) {
			sb.append("- ").append(cube.cube()).append(" (").append(String.join(" × ", cube.dimensions())).append("): plan dimension ")
					.append(cube.planDimension()).append(", actual element ").append(cube.actual()).append("; variants ")
					.append(cube.variants().stream().map(v -> v.name() + " (" + v.state() + (v.editedBy() != null ? ", edited by " + v.editedBy() : "") + ")")
							.collect(Collectors.joining(", ")));
			if (!cube.comparisons().isEmpty()) {
				sb.append("; comparisons ").append(String.join(", ", cube.comparisons()));
			}
			if (cube.measureDimension() != null) {
				sb.append("; measures in ").append(cube.measureDimension());
			}
			if (!cube.timeDimensions().isEmpty()) {
				sb.append("; time in ").append(String.join(", ", cube.timeDimensions()));
			}
			sb.append('\n');
		}
		return sb.toString();
	}

	@Tool(name = "write_plan", description = "Writes a cell of an open plan variant, only when the user asked for it. kind SET_TO (the new "
			+ "value, default), CHANGE_BY (added) or CHANGE_PERCENT (5 = +5 %). A total (a year, a product family, \"All …\") is spread onto its "
			+ "parts: proportionally (default) or evenly; with like_reference, in the proportions of another version, e.g. next year like this "
			+ "year's actual figures (like_from 2026, like_to 2027), and only onto the parts that version has. The writes go into your edit "
			+ "session on the variant: others see them at once but can't write the variant until save_plan keeps them or undo_plan takes them "
			+ "back (saved by itself after 30 minutes without a write). Tell the user to save or undo. Needs the role planner or viewadmin.",
			annotations = @Tool.Annotations(title = "Write a plan cell", readOnlyHint = false, destructiveHint = true, idempotentHint = false,
					openWorldHint = false))
	public String writePlan(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The planning cube") String cube,
			@ToolArg(description = CELL_HELP) String cell,
			@ToolArg(description = "The number") double value,
			@ToolArg(description = "SET_TO (default), CHANGE_BY or CHANGE_PERCENT", required = false) String kind,
			@ToolArg(description = "A total: PROPORTIONAL (default) or EVENLY", required = false) String spread,
			@ToolArg(description = "Plan like this version (an element of the plan dimension, usually the actual element)", required = false) String like_reference,
			@ToolArg(description = "With like_to: the reference's period as in time element names, e.g. 2026", required = false) String like_from,
			@ToolArg(description = "With like_from: the cell's period, e.g. 2027", required = false) String like_to) {
		support.kjubUser();
		Connection c = support.connection(connection);
		PlanningResource.WriteRequest r = new PlanningResource.WriteRequest();
		r.connectionId = c.getId();
		r.cube = cube;
		r.cell = cell(cell);
		r.value = value;
		r.kind = kind;
		r.spread = spread;
		if (blank(like_reference) != null || blank(like_from) != null || blank(like_to) != null) {
			r.like = new PlanningResource.Like();
			r.like.reference = blank(like_reference);
			r.like.from = blank(like_from);
			r.like.to = blank(like_to);
		}
		PlanningResource.WriteResult w = ToolSupport.call(() -> planning.write(r));
		log.info("MCP: " + support.kjubUser().getUsername() + " wrote plan cell " + w.cell().values() + " of " + w.cube() + " through an AI client");
		StringBuilder sb = new StringBuilder("Written: ").append(cellText(w.cell())).append(" of ").append(w.cube()).append(" is now ")
				.append(number(w.after())).append(" (was ").append(number(w.before())).append(")");
		if (w.written() != null) {
			sb.append("; ").append(w.written()).append(" cell(s) written like the reference");
			if (w.cleared() != null && w.cleared() > 0) {
				sb.append(", ").append(w.cleared()).append(" other cell(s) cleared");
			}
			if (w.unmapped() != null && w.unmapped() > 0) {
				sb.append(", ").append(w.unmapped()).append(" cell(s) of the reference without a counterpart left out");
			}
		}
		sb.append(".");
		if (w.session() != null) {
			sb.append(" Not saved yet: your edit session on ").append(w.session().variant()).append(" of ").append(w.session().cube()).append(" has ")
					.append(w.session().writes()).append(" write(s); save_plan keeps them, undo_plan takes them all back.");
		}
		return sb.toString();
	}

	@Tool(name = "copy_plan_version", description = "Copies a version (the actual figures or a variant) onto an open plan variant, only when the "
			+ "user asked for it: kind CHANGE_PERCENT (default; every number changed by value percent, 0 = an exact copy), SET_TO (the "
			+ "measure's total becomes value, in the proportions of what is copied) or CHANGE_BY (that total changed by value); SET_TO and "
			+ "CHANGE_BY need measure. With a period only that period, onto another one: e.g. period_dimension Time, period_from 2026, "
			+ "period_to 2027 makes this year's figures next year's plan (days and months follow the year). The variant's cells in the copied "
			+ "area are replaced, saved at once: no undo_plan; to take it back, copy again or write the cells. Needs the role planner or "
			+ "viewadmin and access to the whole cube.", annotations = @Tool.Annotations(title = "Copy a plan version", readOnlyHint = false,
					destructiveHint = true, idempotentHint = true, openWorldHint = false))
	public String copyPlanVersion(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The planning cube") String cube,
			@ToolArg(description = "The version copied (the actual element or a variant)") String from,
			@ToolArg(description = "The open variant copied onto") String to,
			@ToolArg(description = "CHANGE_PERCENT (default), SET_TO or CHANGE_BY", required = false) String kind,
			@ToolArg(description = "The number (default 0)", required = false) Double value,
			@ToolArg(description = "With period_from and period_to: the dimension of the period, usually the time dimension", required = false) String period_dimension,
			@ToolArg(description = "The period copied from, e.g. 2026", required = false) String period_from,
			@ToolArg(description = "The period copied onto, e.g. 2027", required = false) String period_to,
			@ToolArg(description = "SET_TO and CHANGE_BY: the measure", required = false) String measure) {
		support.kjubUser();
		Connection c = support.connection(connection);
		PlanningResource.CopyRequest r = new PlanningResource.CopyRequest();
		r.connectionId = c.getId();
		r.cube = cube;
		r.from = from;
		r.to = to;
		r.kind = kind;
		r.value = value;
		r.measure = blank(measure);
		if (blank(period_dimension) != null || blank(period_from) != null || blank(period_to) != null) {
			if (blank(period_dimension) == null || blank(period_from) == null || blank(period_to) == null) {
				throw new ToolCallException("A period needs period_dimension, period_from and period_to.");
			}
			r.period = new PlanningResource.Period();
			r.period.dimension = period_dimension;
			r.period.from = period_from;
			r.period.to = period_to;
		}
		PlanningResource.CopyResult w = ToolSupport.call(() -> planning.copy(r));
		log.info("MCP: " + support.kjubUser().getUsername() + " copied plan version " + from + " onto " + to + " of " + cube + " through an AI client");
		return "Copied " + from + (r.period != null ? " " + r.period.from : "") + " onto " + to + (r.period != null ? " " + r.period.to : "") + " of " + w.cube()
				+ ": " + w.written() + " cell(s) written" + (w.cleared() > 0 ? ", " + w.cleared() + " cleared" : "")
				+ (w.unmapped() > 0 ? ", " + w.unmapped() + " without a counterpart left out (" + number(w.unmappedValue()) + ")" : "") + ". Saved.";
	}

	@Tool(name = "save_plan", description = "Saves your edit sessions of write_plan: keeps the writes and lets others write the variants again. "
			+ "Without cube and variant all of your sessions (of the connection, if given).", annotations = @Tool.Annotations(title = "Save plan changes",
					readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String savePlan(@ToolArg(description = "The connection (project/connection)", required = false) String connection,
			@ToolArg(description = "Only this cube", required = false) String cube,
			@ToolArg(description = "Only this variant", required = false) String variant) {
		support.kjubUser();
		PlanningResource.SessionsResult r = ToolSupport.call(() -> planning.save(sessionRequest(connection, cube, variant)));
		return r.sessions().isEmpty() ? "No open edit session to save." : "Saved: " + sessions(r.sessions());
	}

	@Tool(name = "undo_plan", description = "Takes back every write of your edit sessions of write_plan since they began, only when the user asked "
			+ "for it. Without cube and variant all of your sessions (of the connection, if given). A copy_plan_version is saved at once and "
			+ "not undone here.", annotations = @Tool.Annotations(title = "Undo plan changes", readOnlyHint = false, destructiveHint = true,
					idempotentHint = true, openWorldHint = false))
	public String undoPlan(@ToolArg(description = "The connection (project/connection)", required = false) String connection,
			@ToolArg(description = "Only this cube", required = false) String cube,
			@ToolArg(description = "Only this variant", required = false) String variant) {
		support.kjubUser();
		PlanningResource.SessionsResult r = ToolSupport.call(() -> planning.undo(sessionRequest(connection, cube, variant)));
		return r.sessions().isEmpty() ? "No open edit session to undo." : "Undone: " + sessions(r.sessions());
	}

	@Tool(name = "plan_history", description = "Shows the planning history of a cell, newest first: writes with the value before and after, "
			+ "who and when, and how (mode).", annotations = @Tool.Annotations(title = "Planning history of a cell", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String planHistory(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The planning cube") String cube,
			@ToolArg(description = CELL_HELP) String cell,
			@ToolArg(description = "Most entries (default 10)", required = false) Integer limit) {
		support.kjubUser();
		Connection c = support.connection(connection);
		PlanningResource.HistoryRequest r = new PlanningResource.HistoryRequest();
		r.connectionId = c.getId();
		r.cube = cube;
		r.cell = cell(cell);
		r.limit = limit;
		PlanningResource.HistoryResult h = ToolSupport.call(() -> planning.history(r));
		if (h.entries().isEmpty()) {
			return "No planning history for " + cellText(h.cell()) + " of " + h.cube() + ".";
		}
		return "Planning history of " + cellText(h.cell()) + " of " + h.cube() + ":\n" + h.entries().stream()
				.map(e -> "- " + e.at() + " " + e.user() + " " + e.kind() + (e.before() != null ? " from " + number(e.before()) : "")
						+ (e.value() != null ? " to " + number(e.value()) : "") + (e.mode() != null ? " (" + e.mode() + ")" : ""))
				.collect(Collectors.joining("\n"));
	}

	private PlanningResource.SessionRequest sessionRequest(String connection, String cube, String variant) {
		PlanningResource.SessionRequest r = new PlanningResource.SessionRequest();
		if (blank(connection) != null) {
			r.connectionId = support.connection(connection).getId();
		}
		r.cube = blank(cube);
		r.variant = blank(variant);
		return r;
	}

	private static Map<String, String> cell(String json) {
		if (json == null || json.isBlank()) {
			return Map.of();
		}
		try {
			return JSON.readValue(json, new TypeReference<Map<String, String>>() {
			});
		} catch (Exception e) {
			throw new ToolCallException("cell is no JSON object of dimension -> element name: " + Errors.describe(e));
		}
	}

	private static String cellText(Map<String, String> cell) {
		return String.join(" / ", cell.values());
	}

	private static String sessions(List<PlanningResource.Session> sessions) {
		return sessions.stream().map(s -> s.variant() + " of " + s.cube() + " (" + s.writes() + " write(s))").collect(Collectors.joining(", ")) + ".";
	}

	private static String number(Double d) {
		if (d == null) {
			return "empty";
		}
		return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(d);
	}

	private static String blank(String s) {
		return s == null || s.isBlank() ? null : s;
	}
}
