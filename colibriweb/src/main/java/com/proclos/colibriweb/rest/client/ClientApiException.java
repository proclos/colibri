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

import com.proclos.colibriweb.rest.ApiException;

import jakarta.ws.rs.core.Response.Status;

/**
 * An error of the client API, answered as fluxolap's problem details (RFC 9457 with {@code code} and, for batch
 * requests, {@code index}), so a client handles colibri's and fluxolap's errors alike.
 */
public class ClientApiException extends ApiException {

	private static final long serialVersionUID = 1L;

	private final Integer index;

	public ClientApiException(Status status, String code, String detail, Integer index) {
		super(status, detail);
		code(code);
		this.index = index;
	}

	public static ClientApiException badRequest(String code, String detail) {
		return new ClientApiException(Status.BAD_REQUEST, code, detail, null);
	}

	public static ClientApiException notFound(String code, String detail) {
		return new ClientApiException(Status.NOT_FOUND, code, detail, null);
	}

	public static ClientApiException forbidden(String detail) {
		return new ClientApiException(Status.FORBIDDEN, "forbidden", detail, null);
	}

	/** A batch item that was refused, by its position. */
	public static ClientApiException atIndex(Status status, String code, String detail, int index) {
		return new ClientApiException(status, code, detail, index);
	}

	/** An OLAP read stopped by its time limit or a cancel ({@code OlapReadRegistry}): 503, the request may be narrowed and repeated. */
	public static ClientApiException readStopped(String detail) {
		return new ClientApiException(Status.SERVICE_UNAVAILABLE, "read_stopped", detail, null);
	}

	public static ClientApiException olapUnavailable(String detail) {
		return new ClientApiException(Status.BAD_GATEWAY, "olap_unavailable", detail, null);
	}

	public Integer getIndex() {
		return index;
	}
}
