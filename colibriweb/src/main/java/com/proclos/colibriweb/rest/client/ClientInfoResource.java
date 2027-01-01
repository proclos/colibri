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

package com.proclos.colibriweb.rest.client;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.system.SystemStatus;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/api/client/v1")
@Tag(name = "Client API")
@Produces(MediaType.APPLICATION_JSON)
public class ClientInfoResource {

	public static class Info {
		public String name;
		public String version;
		public String user;
		public List<String> scopes;
	}

	@Inject
	ClientApiSupport support;

	@GET
	@Transactional
	@Operation(summary = "Connection test", description = "The server's name and version, the key's user and scopes (like fluxolap's GET /api/v1).")
	public Info info() {
		Info info = new Info();
		info.name = "colibri";
		info.version = SystemStatus.applicationVersion();
		info.user = support.currentUser().getUsername();
		info.scopes = support.scopes();
		return info;
	}
}
