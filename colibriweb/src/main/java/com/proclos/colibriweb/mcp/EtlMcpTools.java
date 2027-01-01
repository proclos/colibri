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

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.etl.documentation.EtlSecrets;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.etl.documentation.DocumentationBuilder;
import com.proclos.colibriweb.etl.documentation.EntitySources;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.CatalogResource;
import com.proclos.colibriweb.rest.etl.ComponentResource;
import com.proclos.colibriweb.rest.etl.DataResource;
import com.proclos.colibriweb.rest.etl.DependencyResource;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.ExecutionResource;
import com.proclos.colibriweb.rest.etl.ProjectListResource;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.Response;

/**
 * The ETL MCP server ({@code /mcp/etl}; plan ai-mcp-integration §6.1), its reading tools: projects, components, types
 * and the reference, validation, previews, executions. The other steps are {@link EtlDesignTools}, {@link EtlWriteTools}
 * and {@link EtlRunTools}. Each tool calls the ETL REST API's code as the logged-in user, so project access, validation,
 * version checks and the component history are the API's. Reads need an ETL role, saves and runs {@code etlmanager} or
 * above (the ETL scope's permission {@code manage}). Secrets in component XML never reach the model ({@link EtlSecrets}).
 */
@McpServer(EtlMcpTools.SERVER)
public class EtlMcpTools {

	static final String SERVER = "etl";

	/** A preview reads at most this many rows. */
	static final int MAX_PREVIEW = 200;

	private static final Logger log = LogManager.getLogger(EtlMcpTools.class);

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
	CatalogResource catalog;

	@Inject
	DataResource data;

	@Inject
	ExecutionResource executions;

	@Inject
	EtlReference reference;

	// ---------------------------------------------------------------- read

	@Tool(name = "list_projects", description = "Lists the ETL projects you may see, with their descriptions. Start here; then "
			+ "describe_project for the project you work on. A project without ETL components yet (a new, empty one) is not listed; "
			+ "describe_project and the other tools take it by its name.", annotations = @Tool.Annotations(title = "List ETL projects", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listProjects(@ToolArg(description = "Only projects whose name contains this text (ignoring case)", required = false) String search) {
		mcp.etlUser(Security.VIEW);
		Page<EtlPayloads.Project> page = call(() -> projects.list(blank(search) ? null : search.trim(), null, null, true, 0, 500));
		if (page.items.isEmpty()) {
			return blank(search) ? "You may see no ETL project." : "No ETL project you may see matches '" + search + "'.";
		}
		StringBuilder out = new StringBuilder();
		for (EtlPayloads.Project p : page.items) {
			out.append("- ").append(p.name);
			if (Boolean.FALSE.equals(p.active)) {
				out.append(" (inactive)");
			}
			if (!blank(p.description)) {
				out.append(": ").append(oneLine(p.description, 200));
			}
			out.append('\n');
		}
		if (page.total > page.items.size()) {
			out.append("… ").append(page.total - page.items.size()).append(" more; narrow it with search.\n");
		}
		return out.toString();
	}

	@Tool(name = "describe_project", description = "Describes an ETL project: its description, tags and guide, its variables (secret ones "
			+ "without value), its entry points (the jobs and how they start: as a service, on a schedule, by hand, or called from another "
			+ "project), and its active components by scope (connections, extracts, transforms, loads, jobs) with type and description. "
			+ "Read it before you change a project; get_component then shows a component's XML.",
			annotations = @Tool.Annotations(title = "Describe an ETL project", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	@Transactional
	public String describeProject(@ToolArg(description = "The project's name") String project) {
		ColibriUser user = mcp.etlUser(Security.VIEW);
		Project p = call(() -> support.project(project));
		EntitySources sources = new EntitySources(support.em(), support.currentUser(), support.scope(), support::register);
		ProjectDocumentation doc = new DocumentationBuilder(sources).build(p, user.getDisplayName(), null);
		StringBuilder out = new StringBuilder("# Project ").append(doc.name()).append(doc.active() ? "" : " (inactive)").append("\n\nVersion: ").append(p.getVersion())
				.append(" (for set_project_info)\n\n");
		if (!blank(doc.description())) {
			out.append(doc.description().trim()).append("\n\n");
		}
		if (!blank(p.getTags())) {
			out.append("Tags: ").append(p.getTags()).append("\n\n");
		}
		if (!blank(p.getGuide())) {
			out.append("## Guide (written by the project's designers)\n\n").append(p.getGuide().trim()).append("\n\n");
		}
		if (!doc.variables().isEmpty()) {
			out.append("## Variables\n\n");
			for (ProjectDocumentation.Variable v : doc.variables()) {
				out.append("- ").append(v.name()).append(" = ").append(v.hidden() ? "(hidden)" : v.defaultValue() == null ? "" : v.defaultValue());
				if (!blank(v.comment())) {
					out.append(" — ").append(oneLine(v.comment(), 200));
				}
				out.append('\n');
			}
			out.append('\n');
		}
		if (!doc.entryPoints().isEmpty()) {
			out.append("## Entry points\n\n");
			for (ProjectDocumentation.EntryPoint e : doc.entryPoints()) {
				out.append("- job ").append(e.job()).append(": ").append(switch (e.start()) {
				case service -> "runs as a service";
				case scheduled -> "scheduled " + (e.schedule() != null ? e.schedule() : "");
				case manual -> "started by hand or by other jobs";
				});
				if (e.calledFrom() != null && !e.calledFrom().isEmpty()) {
					out.append("; called from ").append(e.calledFrom().stream().map(c -> c.project() + "." + c.job()).toList());
				}
				out.append('\n');
			}
			out.append('\n');
		}
		if (!doc.externalConnections().isEmpty()) {
			out.append("## Connections to other projects\n\n");
			doc.externalConnections().forEach(c -> out.append("- ").append(c.connection()).append(" → project ").append(c.project())
					.append(c.target() != null ? " (" + c.target() + ")" : "").append('\n'));
			out.append('\n');
		}
		for (ProjectDocumentation.Section s : doc.sections()) {
			if (s.items().isEmpty()) {
				continue;
			}
			out.append("## ").append(s.kind().heading).append(" (scope ").append(s.kind().scope).append(")\n\n");
			for (ProjectDocumentation.Item i : s.items()) {
				out.append("- ").append(i.name()).append(" [").append(i.type()).append(']');
				if (!blank(i.description())) {
					out.append(": ").append(oneLine(i.description(), 200));
				}
				if (!blank(i.detail())) {
					out.append(" (").append(oneLine(i.detail(), 120)).append(')');
				}
				out.append('\n');
			}
			out.append('\n');
		}
		if (!doc.invalidComponents().isEmpty()) {
			out.append("## Not valid at the moment\n\n");
			doc.invalidComponents().forEach(c -> out.append("- ").append(c).append('\n'));
		}
		return out.toString();
	}

	@Tool(name = "get_component", description = "Shows an ETL component: its XML (secrets such as passwords appear as (hidden); give "
			+ "them back unchanged when you save), its version (needed to save a change), description, tags, last change, what it refers to "
			+ "and what refers to it, and its earlier versions. With history_id: the XML of that earlier version instead.",
			annotations = @Tool.Annotations(title = "Get an ETL component", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String getComponent(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope, @ToolArg(description = "The component's name") String name,
			@ToolArg(description = "An earlier version's id, as get_component lists them", required = false) Long history_id) {
		mcp.etlUser(Security.VIEW);
		if (history_id != null) {
			EtlPayloads.HistoryEntry h = call(() -> components.historyEntry(project, scope, name, history_id));
			return "Earlier version " + h.id + " of " + project + "." + scope + "." + name + ", saved " + h.saved + (h.savedBy != null ? " by " + h.savedBy : "")
					+ ":\n\n```xml\n" + EtlSecrets.hide(h.xml) + "\n```\n";
		}
		EtlPayloads.Component c = call(() -> components.get(project, scope, name));
		StringBuilder out = new StringBuilder();
		out.append(c.project).append('.').append(c.scope).append('.').append(c.name).append(" [").append(c.type).append("], version ").append(c.version);
		if (Boolean.FALSE.equals(c.active)) {
			out.append(", inactive");
		}
		out.append('\n');
		if (!blank(c.description)) {
			out.append("Description: ").append(c.description.trim()).append('\n');
		}
		if (!blank(c.tags)) {
			out.append("Tags: ").append(c.tags).append('\n');
		}
		out.append("Last changed ").append(c.modified).append(c.modifiedBy != null ? " by " + c.modifiedBy : "").append('\n');
		List<EtlPayloads.Dependency> uses = call(() -> dependencies.dependencies(project, scope, name, true, false));
		List<EtlPayloads.Dependency> usedBy = call(() -> dependencies.dependents(project, scope, name, true));
		out.append("Refers to: ").append(list(uses)).append('\n');
		out.append("Referred to by: ").append(list(usedBy)).append('\n');
		List<EtlPayloads.HistoryEntry> history = call(() -> components.history(project, scope, name));
		if (!history.isEmpty()) {
			out.append("Earlier versions, newest first (history_id, replaced at, by): ");
			out.append(String.join("; ", history.stream().map(h -> h.id + ", " + h.saved + (h.savedBy != null ? ", " + h.savedBy : "")).toList()));
			out.append('\n');
		}
		out.append("\n```xml\n").append(EtlSecrets.hide(c.xml)).append("\n```\n");
		return out.toString();
	}

	@Tool(name = "component_types", description = "Lists the ETL component types of a scope, or describes one type: the outline of its "
			+ "XML from its schema (every element and attribute, how often, allowed values, defaults, each with its meaning from the reference; "
			+ "the XSD itself with xsd true), its parameters, and where read_reference explains it. Use it with read_reference before you write a component of a "
			+ "type you have not seen in the project; copying a similar existing component (get_component) is often the best start.",
			annotations = @Tool.Annotations(title = "ETL component types", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	public String componentTypes(@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope,
			@ToolArg(description = "One type, e.g. Relational, File, TableNormalizer", required = false) String type,
			@ToolArg(description = "With a type: true adds the schema itself (XSD) to the outline", required = false) Boolean xsd) {
		mcp.etlUser(Security.VIEW);
		List<EtlPayloads.ComponentType> types = call(() -> catalog.componentTypes(scope, blank(type) ? null : type.trim()));
		StringBuilder out = new StringBuilder();
		if (blank(type)) {
			out.append("Types of ").append(scope).append(":\n");
			types.forEach(t -> out.append("- ").append(t.type).append(!blank(t.caption) && !t.caption.equals(t.type) ? ": " + t.caption : "")
					.append(t.tree ? " (tree source)" : "").append('\n'));
			out.append("\ncomponent_types with a type gives its schema; read_reference(page=\"").append(page(scope))
					.append("\", section=<type>) its description.\n");
			return out.toString();
		}
		EtlPayloads.ComponentType t = types.get(0);
		out.append(t.scope).append(" type ").append(t.type).append(!blank(t.caption) ? " (" + t.caption + ")" : "").append('\n');
		if (t.allowedConnectionTypes != null && !t.allowedConnectionTypes.isEmpty()) {
			out.append("Connection types it accepts: ").append(t.allowedConnectionTypes).append('\n');
		}
		if (t.parameters != null && !t.parameters.isEmpty()) {
			out.append("Parameters: ").append(t.parameters).append('\n');
		}
		List<String> sections = reference.find(t.type);
		if (!sections.isEmpty()) {
			out.append("Described in read_reference: ").append(sections).append('\n');
		}
		String outline = reference.outline(t.scope, t.type);
		if (outline != null) {
			out.append('\n').append(EtlReference.OUTLINE_LEGEND).append("\n```\n").append(outline).append("```\n");
		}
		if (!blank(t.schema) && (outline == null || Boolean.TRUE.equals(xsd))) {
			out.append("\nSchema:\n```xml\n").append(schemaForModel(t.schema)).append("\n```\n");
		}
		return out.toString();
	}

	private static final Pattern XML_COMMENT = Pattern.compile("(?s)[ \\t]*<!--.*?-->[ \\t]*\\R?");

	/**
	 * A type's XSD without its comments: they are notes for developers (history, migrations, what an old value meant) that a
	 * model would take as instructions. What a user needs is in the reference (read_reference) and the annotations.
	 */
	static String schemaForModel(String xsd) {
		return XML_COMMENT.matcher(xsd).replaceAll("").replaceAll("(\\R)\\s*\\R", "$1").strip();
	}

	@Tool(name = "read_reference", description = "Reads the ETL component reference: what each connection, extract, transform, "
			+ "function, load and job type does, its settings and examples, and the shared concepts (references, variables, tree formats, "
			+ "load modes). Without a page: the index. With a section (e.g. a type's name): only that part of the page; a component type's "
			+ "section ends with the outline of its XML from the schema, every option with its meaning.",
			annotations = @Tool.Annotations(title = "Read the ETL component reference", readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public String readReference(@ToolArg(description = "The page: common, connections, extracts, transforms, functions, loads, jobs", required = false)
	String page, @ToolArg(description = "A heading of the page, e.g. a component type's name", required = false) String section) {
		mcp.etlUser(Security.VIEW);
		return call(() -> reference.read(page, section));
	}

	@Tool(name = "validate_component", description = "Checks a component's XML within its project, as the ETL editor does before saving: "
			+ "the schema, the references to other components, the settings. Nothing is saved. Use it before save_component; it needs the same role, etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Validate an ETL component", readOnlyHint = true, destructiveHint = false, idempotentHint = true,
					openWorldHint = false))
	@Transactional
	public String validateComponent(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope,
			@ToolArg(description = "The component's name (new or existing)") String name, @ToolArg(description = "The component's XML") String xml) {
		mcp.etlUser(Security.MANAGE);
		String full = withSecrets(support, project, scope, name, xml);
		call(() -> components.validate(project, scope, name, full));
		return "Valid: " + project + "." + scope + "." + name + " (nothing saved).";
	}

	@Tool(name = "preview_data", description = "Reads the first rows of an extract or transform: a stored one (scope and name), or one "
			+ "you have written and not saved (xml; it may refer to the project's connections and sources), or an SQL query on one of the "
			+ "project's relational connections (connection and query; only reading statements). Unsaved XML, a query and variables need the "
			+ "role etlmanager or etladmin. Nothing is written anywhere; "
			+ "loads and jobs can't be previewed. Use it to check what a component delivers before you save it or build on it.",
			annotations = @Tool.Annotations(title = "Preview data", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = true))
	public String previewData(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "extracts or transforms (for a stored component, or to keep the hidden secrets of the stored one)", required = false)
			String scope, @ToolArg(description = "The stored component's name", required = false) String name,
			@ToolArg(description = "The XML of an extract or transform to read without saving it", required = false) String xml,
			@ToolArg(description = "Rows to read (default 20, at most " + MAX_PREVIEW + ")", required = false) Integer lines,
			@ToolArg(description = "Variables for this read: name -> value", required = false) Map<String, String> variables,
			@ToolArg(description = "With query: the name of one of the project's relational connections", required = false) String connection,
			@ToolArg(description = "With connection: one SQL statement that only reads (select, with, values, show, describe)", required = false) String query) {
		mcp.etlUser(Security.VIEW);
		int n = lines == null || lines <= 0 ? 20 : Math.min(lines, MAX_PREVIEW);
		Response response;
		if (!blank(query)) {
			EtlPayloads.AdhocDataRequest request = new EtlPayloads.AdhocDataRequest();
			request.connection = connection;
			request.query = query;
			request.lines = n;
			request.format = "json";
			request.variables = variables;
			response = call(() -> data.adhocData(project, request));
		} else if (!blank(xml)) {
			EtlPayloads.AdhocDataRequest request = new EtlPayloads.AdhocDataRequest();
			request.xml = blank(name) ? xml : withSecretsTx(support, project, scope, name, xml);
			request.lines = n;
			request.format = "json";
			request.variables = variables;
			response = call(() -> data.adhocData(project, request));
		} else {
			if (blank(scope) || blank(name)) {
				throw new ToolCallException("Give scope and name of a stored extract or transform, or its xml");
			}
			Scope s = scope(scope);
			if (s != Scope.extracts && s != Scope.transforms) {
				throw new ToolCallException("Only extracts and transforms can be previewed; loads and jobs write when they run.");
			}
			EtlPayloads.DataRequest request = new EtlPayloads.DataRequest();
			request.lines = n;
			request.format = "json";
			request.variables = variables;
			response = call(() -> data.data(project, scope, name, request));
		}
		EtlPayloads.Data result = (EtlPayloads.Data) response.getEntity();
		StringBuilder out = new StringBuilder();
		if (result.execution != null && !result.execution.finished) {
			return "The read is still running after the time limit (execution " + result.execution.id + "); read_execution shows it.";
		}
		if (result.execution != null && result.execution.errors != null && result.execution.errors > 0) {
			out.append("The read failed: ").append(result.execution.firstError).append(" (execution ").append(result.execution.id)
					.append(", read_execution has the log)\n");
			return out.toString();
		}
		if (result.header != null) {
			out.append(String.join(" | ", result.header)).append('\n');
		}
		if (result.rows != null) {
			result.rows.forEach(r -> out.append(String.join(" | ", r)).append('\n'));
		}
		out.append('\n').append(result.count != null ? result.count : 0).append(" rows")
				.append(Boolean.TRUE.equals(result.truncated) ? ", more exist (lines cut the read short)" : ", all there are").append('.');
		if (result.execution != null && result.execution.warnings != null && result.execution.warnings > 0) {
			out.append(" ").append(result.execution.warnings).append(" warnings (read_execution ").append(result.execution.id).append(").");
		}
		return out.toString();
	}

	@Tool(name = "list_executions", description = "Lists the executions (runs and data reads) of a project, or of one of its components, "
			+ "newest first: status, errors, warnings, who started them, when.", annotations = @Tool.Annotations(title = "List executions",
					readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listExecutions(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs", required = false) String scope,
			@ToolArg(description = "The component's name", required = false) String name,
			@ToolArg(description = "Only these statuses, comma-separated, e.g. Failed,Warning", required = false) String status,
			@ToolArg(description = "At most this many (default 20, at most 100)", required = false) Integer limit) {
		mcp.etlUser(Security.VIEW);
		int max = limit == null || limit <= 0 ? 20 : Math.min(limit, 100);
		Page<EtlPayloads.Execution> page = call(
				() -> executions.list(project, blank(scope) ? null : scope, blank(name) ? null : name, blank(status) ? null : status, null, null, null, 0, max));
		if (page.items.isEmpty()) {
			return "No executions.";
		}
		StringBuilder out = new StringBuilder();
		page.items.forEach(e -> out.append(executionLine(e)).append('\n'));
		if (page.total > page.items.size()) {
			out.append("… ").append(page.total - page.items.size()).append(" older.\n");
		}
		return out.toString();
	}

	@Tool(name = "read_execution", description = "Shows an execution: its status, what each component did (rows read and delivered, "
			+ "rows a load took from its source, runtime), and its log (warnings and errors by default).", annotations = @Tool.Annotations(title = "Read an execution", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String readExecution(@ToolArg(description = "The execution's id") Long id,
			@ToolArg(description = "Log messages of this level and above: ERROR, WARN (default), INFO, DEBUG", required = false) String level,
			@ToolArg(description = "At most this many log messages (default 100, at most 1000), the first ones", required = false) Integer limit) {
		mcp.etlUser(Security.VIEW);
		EtlPayloads.Execution e = (EtlPayloads.Execution) call(() -> executions.get(id, false, null)).getEntity();
		StringBuilder out = new StringBuilder(executionLine(e)).append('\n');
		List<EtlPayloads.ExecutionDetail> details = call(() -> executions.details(id));
		if (!details.isEmpty()) {
			out.append("\nComponents (in the order they ended):\n");
			details.forEach(d -> out.append("- ").append(d.locator).append(": ").append(detailLine(d)).append('\n'));
		}
		int max = limit == null || limit <= 0 ? 100 : Math.min(limit, 1000);
		String lvl = blank(level) ? "WARN" : level.trim().toUpperCase();
		Page<EtlPayloads.LogEntry> log = call(() -> executions.log(id, lvl, null, null, null, null, 0, max));
		out.append("\nLog (").append(lvl).append(" and above, ").append(log.total).append(" messages):\n");
		log.items.forEach(m -> out.append(m.time).append(' ').append(m.level).append(' ').append(m.locator != null ? m.locator + ": " : "")
				.append(m.message).append('\n'));
		if (log.total > log.items.size()) {
			out.append("… ").append(log.total - log.items.size()).append(" more.\n");
		}
		return out.toString();
	}

	/**
	 * What one component did in an execution, in words a reader can't misread: the counters are the components' own (a load
	 * counts the rows it took from its source, not what it wrote; a source read by several consumers counts every read).
	 */
	static String detailLine(EtlPayloads.ExecutionDetail d) {
		String runtime = (d.runtime != null ? Math.round(d.runtime) : "?") + " ms";
		long in = d.inputRows != null ? d.inputRows : 0;
		long outRows = d.outputRows != null ? d.outputRows : 0;
		int reads = d.outputCalls != null ? d.outputCalls : 0;
		String scope = d.scope != null ? d.scope : "";
		return switch (scope) {
			case "jobs", "connections" -> runtime;
			case "loads" -> "took " + in + " rows from its source (rows written to the target are not counted here), " + runtime;
			default -> {
				StringBuilder s = new StringBuilder();
				if (in > 0) {
					s.append("read ").append(in).append(" rows, ");
				}
				s.append("delivered ").append(outRows).append(" rows");
				if (reads > 1) {
					s.append(" in ").append(reads).append(" reads (read once by each component that uses it");
					if (outRows % reads == 0) {
						s.append(": ").append(outRows / reads).append(" per read");
					}
					s.append(')');
				}
				yield s.append(", ").append(runtime).toString();
			}
		};
	}

}
