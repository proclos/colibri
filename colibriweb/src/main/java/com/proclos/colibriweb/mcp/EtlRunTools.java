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

import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;
import com.proclos.colibriweb.rest.etl.ExecutionAnalysis;
import com.proclos.colibriweb.rest.etl.ExecutionResource;
import com.proclos.colibriweb.rest.etl.LogAnalysis;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;

/**
 * The ETL server's runs (plan ai-mcp-integration §6.5): run a component, stop one's own execution, follow an execution
 * against earlier runs, analyse its log on the server.
 */
@McpServer(EtlMcpTools.SERVER)
public class EtlRunTools {

	private static final Logger log = LogManager.getLogger(EtlRunTools.class);

	@Inject
	McpSupport mcp;

	@Inject
	EtlRestSupport support;

	@Inject
	ExecutionResource executions;

	@Inject
	ExecutionAnalysis analysis;

	@Tool(name = "run_component", description = "Runs an ETL component (usually a job or a load) as the ETL editor's run does: it "
			+ "writes to its targets. Only when the user asked you to run it, never to try out a change: use preview_data for that. Waits "
			+ "up to wait_seconds (0: returns at once with the execution's id), then gives the status; watch_execution follows a running "
			+ "execution, analyze_log reads its log, stop_execution stops it. Needs the role "
			+ "etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Run an ETL component", readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = true))
	public String runComponent(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope, @ToolArg(description = "The component's name") String name,
			@ToolArg(description = "Variables for this run: name -> value", required = false) Map<String, String> variables,
			@ToolArg(description = "Seconds to wait for the end (default 60, at most 600; 0: don't wait)", required = false) Integer wait_seconds) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		EtlPayloads.NewExecution body = new EtlPayloads.NewExecution();
		body.project = project;
		body.scope = scope;
		body.name = name;
		body.variables = variables;
		body.timeout = wait_seconds == null || wait_seconds < 0 ? 60 : Math.min(wait_seconds, 600);
		body.wait = body.timeout > 0;
		EtlPayloads.Execution e = (EtlPayloads.Execution) call(() -> executions.create(body)).getEntity();
		log.info("MCP: " + user.getUsername() + " started " + project + "." + scope + "." + name + " (execution " + e.id + ") through an AI client");
		return executionLine(e) + (e.finished ? "" : "\nStill running: watch_execution " + e.id + " follows it.");
	}

	@Tool(name = "stop_execution", description = "Stops a running execution that the user started (through an AI client or the ETL web "
			+ "interface). Executions of other users and scheduled runs are stopped in the ETL web interface, not here. Only when the user asked "
			+ "for it. Needs an ETL role that may stop executions: etluser, etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Stop an execution", readOnlyHint = false, destructiveHint = true,
					idempotentHint = true, openWorldHint = false))
	public String stopExecution(@ToolArg(description = "The execution's id") Long id) {
		ColibriUser user = mcp.etlUser(Security.EDIT); // as the ETL UI and the API (2026-12-03; before: manage)
		EtlPayloads.Execution current = (EtlPayloads.Execution) call(() -> executions.get(id, false, null)).getEntity();
		if (current.user == null || !current.user.equalsIgnoreCase(user.getUsername())) {
			throw new ToolCallException("Execution " + id + " was started by " + (current.user != null ? current.user : "the scheduler or the system")
					+ ". Through an AI client you stop only executions you started yourself; use the ETL web interface to stop it.");
		}
		if (current.finished) {
			return "Execution " + id + " has ended already: " + current.status + ".";
		}
		EtlPayloads.Execution e = call(() -> executions.stop(id));
		log.info("MCP: " + user.getUsername() + " stopped execution " + id + " through an AI client");
		return e.finished ? executionLine(e)
				: "Stop requested for execution " + id + ". It ends when the step running now gives way (a database query may first run to its end); "
						+ "watch_execution " + id + " shows when.";
	}

	// ---------------------------------------------------------------- following runs and their logs (plan ai-mcp-integration §6.5)

	@Tool(name = "watch_execution", description = "Follows an execution: waits up to wait_seconds (it returns earlier when the execution "
			+ "ends or a new error comes), then gives its status, runtime, the number of infos, warnings and errors so far, the step "
			+ "running now and the steps done, the warnings and errors new since the last call (give its cursor as after), and the "
			+ "comparison with earlier runs without errors (runtime: the median of the last 5). Call it again while it runs.",
			annotations = @Tool.Annotations(title = "Watch an execution", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String watchExecution(@ToolArg(description = "The execution's id") Long id,
			@ToolArg(description = "Seconds to wait at most (default 30, at most 300)", required = false) Integer wait_seconds,
			@ToolArg(description = "The cursor of the previous call: only newer warnings and errors are shown", required = false) Long after) {
		mcp.etlUser(Security.VIEW);
		return call(() -> analysis.progress(id, wait_seconds, after)).report;
	}

	@Tool(name = "analyze_log", description = "Analyses an execution's log on the server: the messages grouped by pattern (values, numbers and "
			+ "ids replaced: 1,284 'Element x not found' are one group, with count, time span, steps and examples), per step its runtime, rows and "
			+ "counts by level (slowest first), the messages before each kind of error, and what is new, much more or fewer, or gone against the "
			+ "last run without errors. With raw true: the messages themselves, filtered by level, component and text, page by page.",
			annotations = @Tool.Annotations(title = "Analyse an execution's log", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String analyzeLog(@ToolArg(description = "The execution's id") Long id,
			@ToolArg(description = "The lowest level grouped or shown: ERROR, WARN (default), INFO, DEBUG", required = false) String level,
			@ToolArg(description = "Only messages of steps whose locator contains this text", required = false) String component,
			@ToolArg(description = "Only messages containing this text (ignoring case)", required = false) String text,
			@ToolArg(description = "Compare with the last run without errors (default true)", required = false) Boolean compare,
			@ToolArg(description = "true: the messages themselves instead of the analysis", required = false) Boolean raw,
			@ToolArg(description = "With raw: the first message shown (default 0)", required = false) Integer offset,
			@ToolArg(description = "With raw: how many (default 100, at most 1000)", required = false) Integer limit) {
		mcp.etlUser(Security.VIEW);
		if (!Boolean.TRUE.equals(raw)) {
			return call(() -> analysis.analyze(id, level, component, text, !Boolean.FALSE.equals(compare))).report;
		}
		EtlPayloads.Execution e = (EtlPayloads.Execution) call(() -> executions.get(id, false, null)).getEntity();
		String lvl = blank(level) ? "WARN" : level.trim().toUpperCase();
		int first = offset == null || offset < 0 ? 0 : offset;
		int max = limit == null || limit <= 0 ? 100 : Math.min(limit, 1000);
		Page<EtlPayloads.LogEntry> page = call(() -> executions.log(id, lvl, null, null, component, text, first, max));
		StringBuilder out = new StringBuilder(executionLine(e)).append("\n\n").append(page.total).append(" messages (").append(lvl).append(" and above; times UTC)")
				.append(page.total > first + max ? ", " + first + "–" + (first + max - 1) + " shown" : "").append(":\n");
		for (EtlPayloads.LogEntry m : page.items) {
			out.append(LogAnalysis.time(m.time)).append(' ').append(m.level).append(' ').append(m.locator != null ? m.locator + ": " : "").append(m.message).append('\n');
		}
		return out.toString();
	}
}
