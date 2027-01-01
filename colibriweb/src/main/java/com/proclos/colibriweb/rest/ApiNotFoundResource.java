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
package com.proclos.colibriweb.rest;

import org.eclipse.microprofile.openapi.annotations.Operation;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

/**
 * A JSON 404 for every path below an API's base path that no resource serves. Without it such a request falls through to
 * the web application, which answers with a redirect to the browser login (also with a valid token). A subclass per API
 * has the API's base path, the same class path as that API's other resources, and makes the API's exception; the
 * regular expression is on the methods, where it is the least specific match and never shadows a real endpoint (as a
 * class path it would win over the API's own base path). A path below another resource's class path never gets here:
 * {@link ApiNotFoundRoute} answers it.
 */
public abstract class ApiNotFoundResource {

    /** The exception that answers 404 in the API's format, for the path below its base. */
    protected abstract RuntimeException notFound(String path);

    /** The base path itself (no resource answers there; the expression below needs at least one character). */
    @GET
    @Operation(hidden = true)
    public Object getBase() {
        throw notFound("");
    }

    @POST
    @Operation(hidden = true)
    public Object postBase() {
        throw notFound("");
    }

    @GET
    @Path("{path: .+}")
    @Operation(hidden = true)
    public Object get(@PathParam("path") String path) {
        throw notFound(path);
    }

    @POST
    @Path("{path: .+}")
    @Operation(hidden = true)
    public Object post(@PathParam("path") String path) {
        throw notFound(path);
    }

    @PUT
    @Path("{path: .+}")
    @Operation(hidden = true)
    public Object put(@PathParam("path") String path) {
        throw notFound(path);
    }

    @PATCH
    @Path("{path: .+}")
    @Operation(hidden = true)
    public Object patch(@PathParam("path") String path) {
        throw notFound(path);
    }

    @DELETE
    @Path("{path: .+}")
    @Operation(hidden = true)
    public Object delete(@PathParam("path") String path) {
        throw notFound(path);
    }
}
