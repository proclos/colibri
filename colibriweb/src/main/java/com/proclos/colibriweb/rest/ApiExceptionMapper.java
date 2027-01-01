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

import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import com.proclos.colibriweb.rest.client.ClientApiExceptionMapper;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * Answers an {@link ApiException} in the format of the API that was called: {@link ApiError} in the ETL, OLAP and PAD APIs,
 * problem details in the client API (whose shared code throws the OLAP API's exceptions).
 */
public class ApiExceptionMapper {

    @ServerExceptionMapper
    public Response map(ApiException e, UriInfo uri) {
        if (ApiErrorMapper.isClientApi(ApiErrorMapper.path(uri))) {
            return ClientApiExceptionMapper.answer(e);
        }
        return Response.status(e.getStatus()).type(MediaType.APPLICATION_JSON)
                .entity(new ApiError(e.getStatus().getStatusCode(), e.getMessage(), e.getProblems())).build();
    }
}
