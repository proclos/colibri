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

package com.proclos.colibriweb.rest.olap;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.mcp.KjubHelp;
import com.proclos.colibriweb.system.Security;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;

/** The KJUB help as Markdown, for programs and AI models (people read it at {@code /docs/}). */
@Path("/api/olap/help")
@Tag(name = "OLAP help")
@Produces("text/markdown")
public class HelpResource {

    @Inject
    OlapRestSupport support;

    @Inject
    KjubHelp help;

    @GET
    @Operation(summary = "The KJUB help's index", description = "The core concepts and links to the pages: /help/{page}.")
    public String index() {
        support.requirePermission(Security.VIEW);
        return help.read(null);
    }

    @GET
    @Path("/{page}")
    @Operation(summary = "A page of the KJUB help", description = "As the index links it, e.g. view, dashboard, dynamic-elements.")
    public String page(@PathParam("page") String page) {
        support.requirePermission(Security.VIEW);
        return help.read(page);
    }
}
