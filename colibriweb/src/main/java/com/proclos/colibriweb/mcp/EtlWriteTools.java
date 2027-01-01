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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.etl.documentation.EtlSecrets;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.etl.documentation.DocumentationBuilder;
import com.proclos.colibriweb.rest.etl.ComponentResource;
import com.proclos.colibriweb.rest.etl.JobEdit;
import com.proclos.colibriweb.rest.etl.DataResource;
import com.proclos.colibriweb.rest.etl.DependencyResource;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.EtlRestSupport;
import com.proclos.colibriweb.rest.etl.ExecutionResource;
import com.proclos.colibriweb.rest.etl.ProjectResource;
import com.proclos.colibriweb.rest.etl.ProjectVariableResource;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.ObjectChange;
import com.proclos.colibriweb.undo.ObjectChange.Action;
import com.proclos.colibriweb.undo.ObjectType;
import com.proclos.colibriweb.undo.UndoService;
import com.proclos.etl.core.util.NamingUtil;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/**
 * The ETL server's writes (plan ai-mcp-integration §6.1): components, a job's steps, project variables, the project's
 * guide, a component's description, tags and active; each a change that {@code undo_component} takes back
 * ({@link ChangeTools}). Needs {@code etlmanager} or above.
 */
@McpServer(EtlMcpTools.SERVER)
public class EtlWriteTools {

	private static final Logger log = LogManager.getLogger(EtlWriteTools.class);

	@Inject
	McpSupport mcp;

	@Inject
	EtlRestSupport support;

	@Inject
	ComponentResource components;

	@Inject
	DependencyResource dependencies;

	@Inject
	DataResource data;

	@Inject
	ExecutionResource executions;

	@Inject
	ChangeTools changes;

	@Inject
	UndoService undo;

	@Inject
	ProjectVariableResource projectVariables;

	@Inject
	ProjectResource projects;

	// ---------------------------------------------------------------- write

	@Tool(name = "save_component", description = "Creates or replaces an ETL component with your XML, validated first as the editor "
			+ "does. Only when the user asked for this change. To replace an existing component, give the version get_component showed: a "
			+ "save over a newer version is refused (read it again). Leave hidden secrets as (hidden): the stored values are kept. The "
			+ "previous version stays in the component's history; undo_component takes the save back. Connections: only Olap (its database, and a comment) and ColibriDrill; "
			+ "connections to other systems, secrets, RemoteJob and SyncJob are made by a designer in the ETL editor. The database of a "
			+ "new Olap connection is the user's choice: ask for it, never pick one yourself. When the database is already used by other "
			+ "connections, the save says so: tell the user. Needs the role etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Save an ETL component", readOnlyHint = false, destructiveHint = true, idempotentHint = false,
					openWorldHint = false))
	@Transactional
	public String saveComponent(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope, @ToolArg(description = "The component's name") String name,
			@ToolArg(description = "The component's complete XML") String xml,
			@ToolArg(description = "The version read with get_component; required to replace an existing component", required = false) Integer version) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		Project p = call(() -> support.project(project));
		Scope s = scope(scope);
		var stored = support.findComponent(p, s, name);
		boolean exists = stored != null;
		if (exists && version == null) {
			throw new ToolCallException(project + "." + scope + "." + name + " exists: read it with get_component and give its version to replace it.");
		}
		try {
			EtlWritePolicy.check(scope.trim(), xml, exists ? stored.getType() : null);
		} catch (IllegalArgumentException e) {
			throw new ToolCallException(e.getMessage());
		}
		String database = EtlWritePolicy.olapDatabase(xml);
		boolean newDatabase = database != null && (!exists || !database.equals(EtlWritePolicy.olapDatabase(stored.getComponentXML())));
		String previousXml = exists ? stored.getComponentXML() : null;
		String full = xml != null && xml.contains(EtlSecrets.HIDDEN) ? withSecrets(xml, previousXml) : xml;
		EtlPayloads.Xml body = new EtlPayloads.Xml();
		body.xml = full;
		body.version = version;
		EtlPayloads.Component c = (EtlPayloads.Component) call(() -> components.putJson(project, scope, name, null, body)).getEntity();
		log.info("MCP: " + user.getUsername() + " " + (exists ? "replaced" : "created") + " " + project + "." + scope + "." + name + " (version "
				+ c.version + ") through an AI client");
		return (exists ? "Replaced " : "Created ") + project + "." + scope + "." + name + ", now version " + c.version + "."
				+ (exists ? " The previous version is in its history." : "") + undoHint() + (newDatabase ? databaseInUse(database, p, name) : "");
	}

	@Tool(name = "edit_job", description = "Changes the steps of a job without sending its whole XML: removes steps and adds steps "
			+ "(each written \"type name\", e.g. \"load SalesCube\" or \"job Dimensions\"), the added ones in their order after the step "
			+ "after (\"start\": at the beginning; left out: at the end). Saved as save_component saves: validated first, the previous "
			+ "version in the history, undo_component takes it back. Only when the user asked for this change. Give the version "
			+ "get_component showed. A job in the older form (steps directly below <job>) is refused: rewrite it with save_component. "
			+ "Needs the role etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Edit a job's steps", readOnlyHint = false, destructiveHint = true, idempotentHint = false,
					openWorldHint = false))
	@Transactional
	public String editJob(@ToolArg(description = "The project's name") String project, @ToolArg(description = "The job's name") String name,
			@ToolArg(description = "The version read with get_component") Integer version,
			@ToolArg(description = "Steps to add, in their order, e.g. [\"load TurnoverCube\"]", required = false) List<String> add,
			@ToolArg(description = "The step after which the added ones go, e.g. \"job Salaries\"; \"start\" for the beginning; left out: the end",
					required = false) String after,
			@ToolArg(description = "Steps to remove, e.g. [\"load OldCube\"]", required = false) List<String> remove) {
		mcp.etlUser(Security.MANAGE);
		Project p = call(() -> support.project(project));
		var stored = support.findComponent(p, scope("jobs"), name);
		if (stored == null) {
			throw new ToolCallException("No job " + name + " in project " + project + " (describe_project lists the jobs).");
		}
		String xml;
		try {
			xml = JobEdit.apply(stored.getComponentXML(), add, after, remove);
		} catch (IllegalArgumentException e) {
			throw new ToolCallException(e.getMessage());
		}
		return saveComponent(project, "jobs", name, xml, version);
	}

	@Tool(name = "delete_component", description = "Deletes an ETL component that you created through an AI client (save_component "
			+ "created it; changes are kept 30 days): e.g. a component that "
			+ "turned out not to be needed. Components that others made, or that you did not create through an AI client, are deleted by "
			+ "a designer in the ETL editor. Refused while other components refer to it (change or delete those first), and when it was "
			+ "changed elsewhere since your last change. undo_component creates it again. Only when the user asked for it. Needs the "
			+ "role etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Delete a component you created", readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = false))
	@Transactional
	public String deleteComponent(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope, @ToolArg(description = "The component's name") String name) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		Project p = call(() -> support.project(project));
		Scope s = scope(scope);
		String ref = p.getName() + "." + s.name() + "." + name;
		var stored = support.findComponent(p, s, name);
		if (stored == null) {
			ObjectChange last = undo.lastOfAiClient(user.getUsername(), ObjectType.COMPONENT, null, p.getId(), s.name(), name);
			throw new ToolCallException(last != null && last.getAction() == Action.DELETED
					? "You deleted " + ref + " already (change " + last.getId() + "); undo_component with change " + last.getId() + " creates it again."
					: ref + " does not exist.");
		}
		String refused = undo.notDeletableByAiClient(user.getUsername(), stored);
		if (refused != null) {
			throw new ToolCallException(ref + ": " + refused);
		}
		List<EtlPayloads.Dependency> usedBy = call(() -> dependencies.dependents(p.getName(), s.name(), name, true));
		if (!components(usedBy).isEmpty()) {
			throw new ToolCallException(ref + " is referred to by " + list(usedBy) + ": change or delete those first.");
		}
		call(() -> {
			components.remove(p.getName(), s.name(), name, false);
			return null;
		});
		log.info("MCP: " + user.getUsername() + " deleted " + ref + ", which they created, through an AI client");
		return "Deleted " + ref + "." + undoHint();
	}

	@Tool(name = "undo_component", description = "Takes back a change of yours to an ETL component, project variable, or a project's "
			+ "description, tags and guide: a changed one gets its previous state again, one you created is deleted, one you deleted is there "
			+ "again (without its runs and history). Give the change id the save answered or list_changes shows (change); or project, scope "
			+ "and name for your last change of it through an AI client. What the user changed by hand in the web interface goes back only "
			+ "by its change id, when the user asks for exactly that. An object's changes go back newest first. Changes are kept 30 days. "
			+ "Refused when it was changed by someone else since (its history in the ETL editor restores earlier versions). Only when the "
			+ "user asked for it. The answer shows what changed; redo_change repeats it. Needs the role etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Undo a change of an ETL component", readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = false))
	// no transaction: the undo runs in its own
	public String undoComponent(@ToolArg(name = "project", description = "The project's name (not needed with change)", required = false) String projectArg,
			@ToolArg(name = "scope", description = "connections, extracts, transforms, loads or jobs; variables for a project variable; project for the "
					+ "project's description, tags and guide (then no name) (not needed with change)",
					required = false) String scopeArg,
			@ToolArg(name = "name", description = "The component's (or variable's) name (not needed with change)", required = false) String nameArg,
			@ToolArg(name = "change", description = "The change id the save answered, e.g. 12", required = false) Long changeId) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		if (changeId != null) {
			return changes.undo(user, UndoService.ETL, changeId, null, null);
		}
		if (blank(projectArg) || blank(scopeArg) || blank(nameArg) && !PROJECT.equalsIgnoreCase(scopeArg.trim())) {
			throw new ToolCallException("Give change (the change id a save answered), or project, scope and name.");
		}
		Project p = call(() -> support.project(projectArg));
		if (PROJECT.equalsIgnoreCase(scopeArg.trim())) {
			return changes.undo(user, UndoService.ETL, null, undo.lastOfAiClient(user.getUsername(), ObjectType.PROJECT, p.getId(), null, null, null),
					"project " + p.getName());
		}
		boolean variable = VARIABLES.equalsIgnoreCase(scopeArg.trim());
		String kind = variable ? null : scope(scopeArg).name();
		return changes.undo(user, UndoService.ETL, null, undo.lastOfAiClient(user.getUsername(), variable ? ObjectType.VARIABLE : ObjectType.COMPONENT, null,
				p.getId(), kind, nameArg), p.getName() + "." + scopeArg.trim() + "." + nameArg);
	}

	@Tool(name = "redo_change", description = "Repeats a change that was taken back, as long as the object was not changed again since. Only when "
			+ "the user asked for it. Needs the role etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Redo a change", readOnlyHint = false,
					destructiveHint = true, idempotentHint = false, openWorldHint = false))
	public String redoChange(@ToolArg(name = "change", description = "The id of the change that was taken back") Long changeId) {
		return changes.redo(mcp.etlUser(Security.MANAGE), UndoService.ETL, changeId);
	}

	@Tool(name = "list_changes", description = "The user's own changes of ETL components, project variables and projects, newest first: made "
			+ "through an AI client, in the web interface or through the REST API, with the change id undo_component takes and what stands in "
			+ "the way of an undo. Needs the role etlmanager or etladmin.", annotations = @Tool.Annotations(title = "List my changes", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	public String listChanges(@ToolArg(description = "How many (default 20, at most 200)", required = false) Integer limit) {
		return changes.list(mcp.etlUser(Security.MANAGE), UndoService.ETL, limit);
	}

	/** The scope name a project's own description and tags have in undo_component. */
	static final String PROJECT = "project";

	/** The scope name project variables have in undo_component. */
	static final String VARIABLES = "variables";

	@Tool(name = "set_project_variable", description = "Creates or changes a variable of an ETL project: its value and comment "
			+ "(a field left out keeps its value). Components use a variable as ${name}; a Loop job sets one variable per column of its "
			+ "rows, so each column needs a project variable of that name first; a job or execution can give other values when it runs. "
			+ "Only when the user asked for it, or to define what a component the user asked for needs (tell them). Not for secrets: "
			+ "hidden variables (named _#…) and passwords are set in the ETL editor. Running executions keep their values. The answer "
			+ "names the components that use the variable. undo_component with scope variables takes the change back. Needs the role "
			+ "etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Set an ETL project variable", readOnlyHint = false,
					destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String setProjectVariable(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The variable's name, as components write it in ${…}") String name,
			@ToolArg(description = "The value (text); left out: kept, or empty for a new variable", required = false) String value,
			@ToolArg(description = "What the variable is for", required = false) String comment) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		if (name == null || name.isBlank() || !name.equals(name.trim())) {
			throw new ToolCallException("Give the variable's name, without leading or trailing blanks.");
		}
		if (name.startsWith(NamingUtil.hiddenInternalPrefix())) {
			throw new ToolCallException("Hidden variables (named " + NamingUtil.hiddenInternalPrefix()
					+ "…) hold secrets: they are set in the ETL editor, not through an AI client.");
		}
		if (DocumentationBuilder.isSecretName(name)) {
			// the answer would show the value before
			throw new ToolCallException("The variable " + name + " is named like a secret: its value is set in the ETL editor, not through an AI client.");
		}
		if (value != null && value.contains(EtlSecrets.HIDDEN)) {
			throw new ToolCallException("A value of " + EtlSecrets.HIDDEN + " is a secret's placeholder; secrets are set in the ETL editor.");
		}
		if (value == null && comment == null) {
			throw new ToolCallException("Give value or comment.");
		}
		Project p = call(() -> support.project(project));
		var existing = p.getVariables().stream().filter(v -> name.equals(v.getName())).findFirst().orElse(null);
		String previousValue = existing != null ? existing.getValue() : null;
		EtlPayloads.ProjectVariable body = new EtlPayloads.ProjectVariable();
		body.value = value;
		body.comment = comment;
		EtlPayloads.ProjectVariable result = (EtlPayloads.ProjectVariable) call(() -> projectVariables.put(p.getName(), name, body)).getEntity();
		log.info("MCP: " + user.getUsername() + (existing == null ? " created" : " changed") + " the variable " + name + " of project " + p.getName()
				+ " through an AI client");
		StringBuilder out = new StringBuilder(existing == null ? "Created" : "Changed").append(" the variable ").append(name).append(" of ")
				.append(p.getName()).append(": value ").append(quoted(result.value)).append(", comment ").append(quoted(result.comment));
		if (existing != null && value != null) {
			out.append(" (value before: ").append(quoted(previousValue)).append(')');
		}
		out.append('.').append(undoHint());
		List<String> users = ProjectVariableResource.users(p, name);
		out.append(users.isEmpty() ? "\nNo component uses ${" + name + "} yet." : "\nUsed as ${" + name + "} by: " + String.join(", ", users) + ".");
		return out.toString();
	}

	/** The save's answer on undo. */
	static String undoHint() {
		return ChangeTools.hint("undo_component");
	}

	/**
	 * A warning when other Olap connections already name this database: the save is accepted (the user chose the database),
	 * but they share its data, and a load through one changes what the others read.
	 */
	private String databaseInUse(String database, Project project, String name) {
		List<String> others = support.em()
				.createQuery("from Connection c where c.type = :type and c.active = true", Connection.class)
				.setParameter("type", EtlWritePolicy.OLAP).getResultList().stream()
				.filter(c -> !(c.getProject() == project && name.equals(c.getName())) && database.equalsIgnoreCase(c.getDatabaseName()))
				.map(McpSupport::qualifiedName).sorted().toList();
		if (others.isEmpty()) {
			return "";
		}
		return "\nWarning for the user: the OLAP database " + database + " is already used by " + others.size() + " other connection"
				+ (others.size() == 1 ? "" : "s") + " (" + String.join(", ", others.size() > 10 ? others.subList(0, 10) : others)
				+ (others.size() > 10 ? ", …" : "") + "). They share its data: a load through this connection changes what they read.";
	}

	@Tool(name = "set_project_guide", description = "Writes the project's guide for AI models (Markdown): what its data mean beyond "
			+ "names and types (grain of each cube, measures and how they add up, dimensions, meanings). KJUB's assistant reads it with the "
			+ "project's cubes. Only when the user asked for it, e.g. after agreeing to a model you proposed. An existing guide is replaced "
			+ "only with replace true; give then the guide as describe_project showed it in previous_guide (refused if it changed since). "
			+ "undo_component with scope project takes it back. Needs the role etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Set the project's guide", readOnlyHint = false,
					destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String setProjectGuide(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The guide (Markdown); empty removes it") String guide,
			@ToolArg(description = "true to replace an existing guide", required = false) Boolean replace,
			@ToolArg(description = "With replace: the existing guide as describe_project showed it", required = false) String previous_guide) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		Project p = call(() -> support.project(project));
		String old = p.getGuide();
		if (!blank(old)) {
			if (!Boolean.TRUE.equals(replace)) {
				throw new ToolCallException("Project " + project + " has a guide already: read it (describe_project), and replace it only if the user "
						+ "asked, with replace true and the guide you read as previous_guide.");
			}
			if (previous_guide == null || !old.strip().equals(previous_guide.strip())) {
				throw new ToolCallException("The guide changed since you read it (or previous_guide is missing): read it again with describe_project.");
			}
		}
		EtlPayloads.NewProject change = new EtlPayloads.NewProject();
		change.guide = blank(guide) ? "" : guide;
		call(() -> projects.update(project, null, change));
		log.info("MCP: " + user.getUsername() + " " + (blank(guide) ? "removed" : blank(old) ? "wrote" : "replaced") + " the guide of project " + project
				+ " through an AI client");
		if (blank(old)) {
			return blank(guide) ? "Project " + project + " has no guide." : "Wrote the guide of project " + project + "." + undoHint();
		}
		return (blank(guide) ? "Removed" : "Replaced") + " the guide of project " + project + "." + undoHint() + " The previous guide:\n\n" + old;
	}

	@Tool(name = "set_project_info", description = "Changes an ETL project's description (what the project is for, shown in the "
			+ "project lists and by describe_project) or tags. Only when the user asked for it. The guide for AI models is "
			+ "set_project_guide. undo_component with scope project takes the change back. Needs the role etlmanager or etladmin.",
			annotations = @Tool.Annotations(title = "Change an ETL project's description, tags", readOnlyHint = false, destructiveHint = true,
					idempotentHint = true, openWorldHint = false))
	@Transactional
	public String setProjectInfo(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "The new description; empty removes it", required = false) String description,
			@ToolArg(description = "The new tags, comma-separated; empty removes them", required = false) String tags,
			@ToolArg(description = "The version describe_project showed; a change made meanwhile is then refused", required = false) Integer version) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		if (description == null && tags == null) {
			throw new ToolCallException("Give description or tags");
		}
		Project p = call(() -> support.project(project));
		String previousDescription = p.getDescription();
		String previousTags = p.getTags();
		EtlPayloads.NewProject change = new EtlPayloads.NewProject();
		change.description = description == null ? null : description.strip();
		change.tags = tags;
		change.version = version;
		call(() -> projects.update(project, null, change));
		log.info("MCP: " + user.getUsername() + " changed description/tags of project " + p.getName() + " through an AI client");
		return "Changed project " + p.getName() + ": description " + quoted(p.getDescription()) + ", tags " + quoted(p.getTags())
				+ " (before: description " + quoted(previousDescription) + ", tags " + quoted(previousTags) + ")." + undoHint();
	}

	@Tool(name = "set_component_info", description = "Changes an ETL component's description, tags or whether it is active (an inactive "
			+ "component is skipped by jobs). Only when the user asked for it. Give the version get_component showed; undo_component "
			+ "takes the change back. Needs the role "
			+ "etlmanager or etladmin.", annotations = @Tool.Annotations(title = "Change an ETL component's description, tags, active",
					readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String setComponentInfo(@ToolArg(description = "The project's name") String project,
			@ToolArg(description = "connections, extracts, transforms, loads or jobs") String scope, @ToolArg(description = "The component's name") String name,
			@ToolArg(description = "The version read with get_component") Integer version,
			@ToolArg(description = "The new description", required = false) String description,
			@ToolArg(description = "The new tags, comma-separated", required = false) String tags,
			@ToolArg(description = "Active or not", required = false) Boolean active) {
		ColibriUser user = mcp.etlUser(Security.MANAGE);
		if (description == null && tags == null && active == null) {
			throw new ToolCallException("Give description, tags or active");
		}
		scope(scope);
		EtlPayloads.ComponentChange change = new EtlPayloads.ComponentChange();
		change.version = version;
		change.description = description;
		change.tags = tags;
		change.active = active;
		EtlPayloads.Component c = call(() -> components.patch(project, scope, name, null, change));
		log.info("MCP: " + user.getUsername() + " changed description/tags/active of " + project + "." + scope + "." + name + " through an AI client");
		return "Changed " + project + "." + scope + "." + name + ", now version " + c.version + "." + undoHint();
	}

}
