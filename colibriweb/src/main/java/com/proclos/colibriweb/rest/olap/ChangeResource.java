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

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.ApiChanges;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.Comparison;
import com.proclos.colibriweb.undo.ObjectChange.Source;
import com.proclos.colibriweb.undo.UndoService;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/** The caller's changes, whether made in the web interface, through this API or an AI client, and their undo and redo ({@link UndoService}). */
@Path("/api/olap/changes")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP changes")
public class ChangeResource {

    @Inject
    OlapRestSupport support;

    @Inject
    UndoService undo;

    @GET
    @Operation(summary = "The caller's changes", description = "Of Views, dashboards, dynamic elements, composite attributes, access restrictions, cell formats, dimensions, and KJUB projects and connections, newest first: made in the web interface, through this API or an AI client (source). Kept 30 days, the last 200 of each user (both configurable).")
    public List<ApiChanges.Recorded> list(@Parameter(description = "WEB, REST or MCP") @QueryParam("source") String source,
            @Parameter(description = "With object: the kind, as in items") @QueryParam("type") String type,
            @Parameter(description = "With type: only the changes of the object with this id") @QueryParam("object") Long object,
            @Parameter(description = "Default 100, at most 1000") @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.MANAGE);
        return ApiChanges.list(undo, support.currentUser(), UndoService.KJUB, source, type, object, limit);
    }

    @GET
    @Path("/{change}/comparison")
    @Operation(summary = "What a change did", description = "Object by object: the fields that differ and, for XML, the lines. Secrets are hidden.")
    public List<Comparison> comparison(@PathParam("change") Long change) {
        support.requirePermission(Security.MANAGE);
        return undo.compare(support.currentUser().getUsername(), UndoService.KJUB, change);
    }

    // undo and redo run in a transaction of their own
    @POST
    @Path("/{change}/undo")
    @Operation(summary = "Take a change back", description = "As the MCP server's undo_change. An object's changes go back newest first (409 otherwise, and when the object was changed by someone else since); "
            + "a change of several objects goes back as a whole; 404 for a change that is not the caller's, already undone or expired.")
    public ApiChanges.Undone undo(@PathParam("change") Long change) {
        support.requirePermission(Security.MANAGE);
        return ApiChanges.undone(undo.undo(support.currentUser(), UndoService.KJUB, change, Source.REST));
    }

    @POST
    @Path("/{change}/redo")
    @Operation(summary = "Repeat a change that was taken back", description = "409 when it was not taken back or the object was changed again since.")
    public ApiChanges.Undone redo(@PathParam("change") Long change) {
        support.requirePermission(Security.MANAGE);
        return ApiChanges.undone(undo.redo(support.currentUser(), UndoService.KJUB, change, Source.REST));
    }
}
