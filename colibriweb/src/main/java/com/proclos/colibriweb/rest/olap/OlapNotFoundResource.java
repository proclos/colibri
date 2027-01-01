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

import com.proclos.colibriweb.rest.ApiNotFoundResource;

import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

/** A JSON 404 for every path below {@code /api/olap} that no resource serves ({@link ApiNotFoundResource}). */
@Path("/api/olap")
@Produces(MediaType.APPLICATION_JSON)
public class OlapNotFoundResource extends ApiNotFoundResource {

    @Override
    protected RuntimeException notFound(String path) {
        return new OlapApiException(Status.NOT_FOUND, ("No endpoint /api/olap" + (path.isEmpty() ? "" : "/" + path)));
    }
}
