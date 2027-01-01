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

import java.util.ArrayList;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.ApiStatus;
import com.proclos.colibriweb.system.Security;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Transactional
@Path("/api/olap")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP", description = "OLAP REST API: views, dynamic elements, cell formats and the lookups needed to build them")
public class OlapStatusResource {

    @Inject
    OlapRestSupport support;

    @GET
    @Path("/status")
    @Operation(summary = "Check authentication", description = "Returns the caller, its roles and its write permissions in the OLAP scope, version and build. Open to every caller with a KJUB role (viewer, viewmanager, viewadmin), the door of every /api/olap endpoint.")
    public ApiStatus status() {
        ApiStatus result = ApiStatus.of(support);
        result.permissions = new ArrayList<>();
        for (String action : List.of(Security.EDIT, Security.MANAGE, Security.ADMIN)) {
            if (support.hasPermission(action)) {
                result.permissions.add(action);
            }
        }
        return result;
    }
}
