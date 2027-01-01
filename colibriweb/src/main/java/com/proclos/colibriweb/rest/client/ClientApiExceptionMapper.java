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

import java.util.Locale;

import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.proclos.colibriweb.rest.ApiException;

import jakarta.ws.rs.core.Response;

public class ClientApiExceptionMapper {

	/** fluxolap's Problem (fluxolap-api-types). */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public static class Problem {
		@JsonProperty("type")
		public String type = "about:blank";
		public String title;
		public int status;
		public String detail;
		public String code;
		public Integer index;
	}

	@ServerExceptionMapper
	public Response map(ClientApiException e) {
		return answer(e);
	}

	/** Any API error in the client API's format: shared code ({@code ViewReads}, {@code OlapLookup}) throws the OLAP API's. */
	public static Response answer(ApiException e) {
		Problem p = new Problem();
		p.title = e.getStatus().getReasonPhrase();
		p.status = e.getStatus().getStatusCode();
		p.detail = e.getMessage();
		p.code = e.getCode() != null ? e.getCode() : code(e.getStatus());
		p.index = e instanceof ClientApiException c ? c.getIndex() : null;
		return Response.status(e.getStatus()).type("application/problem+json").entity(p).build();
	}

	/** The code of an error without one of its own: the status' name ({@code bad_request}). */
	public static String code(Response.Status status) {
		return status.getReasonPhrase().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
	}
}
