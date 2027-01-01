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

import java.util.List;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.olap.OlapLookup;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;

import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;

/**
 * What the MCP servers' tools need of every call: the caller as a colibri user (the bearer token of the installation's
 * login, synced like a login, {@link ApiSupport}), the switch {@code colibri.mcp.enabled}, and the KJUB rights. A tool
 * sees exactly what the user sees in KJUB. Plan: resource/doc-internal/plans/ai-mcp-integration.md.
 */
@RequestScoped
public class McpSupport extends ApiSupport {

	public static final String KJUB = "kjub";

	@ConfigProperty(name = "colibri.mcp.enabled", defaultValue = "false")
	boolean enabled;

	@Inject
	ScopeProvider scopeProvider;

	@Override
	protected void beforeAccess() {
		if (!enabled) {
			throw new ToolCallException("The MCP servers are switched off on this installation (colibri.mcp.enabled)");
		}
	}

	public ColibriScope kjub() {
		ColibriScope scope = scopeProvider.getScopeByName(KJUB);
		if (scope == null) {
			throw new ToolCallException("KJUB is not enabled on this installation");
		}
		return scope;
	}

	/** The caller, who must be allowed to open KJUB. */
	public ColibriUser kjubUser() {
		ColibriUser user = currentUser();
		if (!hasPermission(user, kjub(), Security.VIEW)) {
			throw new ToolCallException("User " + user.getUsername() + " may not use KJUB");
		}
		return user;
	}

	/**
	 * The caller, who may write Views and dynamic elements through the assistant: the KJUB permission {@code manage}
	 * ({@code viewmanager} or {@code viewadmin}; 2026-12-03, plan ai-mcp-integration §6.6).
	 */
	public ColibriUser kjubWriter() {
		ColibriUser user = kjubUser();
		if (!hasPermission(user, kjub(), Security.MANAGE)) {
			throw new ToolCallException("Saving Views and dynamic elements needs the role viewmanager or viewadmin; " + user.getUsername() + " lacks it");
		}
		return user;
	}

	/**
	 * The caller, whose ETL roles must grant {@code action}: {@link Security#VIEW} to read, {@link Security#MANAGE}
	 * ({@code etlmanager} or {@code etladmin}) to save and run (2026-12-01; plan ai-mcp-integration §6.1),
	 * {@link Security#EDIT} to stop one's own execution (as the ETL UI and the API, 2026-12-03).
	 */
	public ColibriUser etlUser(String action) {
		ColibriUser user = currentUser();
		ColibriScope etl = scopeProvider.getDefaultScope();
		if (!hasPermission(user, etl, action)) {
			throw new ToolCallException(Security.VIEW.equals(action) ? "User " + user.getUsername() + " has no ETL role"
					: Security.EDIT.equals(action) ? "Stopping an execution needs the role etluser, etlmanager or etladmin; " + user.getUsername() + " lacks it"
					: "Changing and running ETL projects and components needs the role etlmanager or etladmin; " + user.getUsername() + " lacks it");
		}
		return user;
	}

	/** Connections, Views and dashboards by name or id, as the caller may read them in KJUB; call it in {@link ToolSupport#call}. */
	OlapLookup lookup() {
		return new OlapLookup(em(), kjubUser(), kjub());
	}

	/** The OLAP connections the user may read in KJUB. */
	public List<Connection> readableConnections() {
		return lookup().connections();
	}

	/** "project/connection": unique where connection names repeat across projects. */
	public static String qualifiedName(Connection c) {
		return OlapLookup.qualifiedName(c);
	}

	/** A readable connection by id, "project/connection" or its name alone (refused when the name is ambiguous). */
	public Connection connection(String ref) {
		return ToolSupport.find(() -> lookup().connection(ref), "list_cubes names the ones you may read.");
	}
}
