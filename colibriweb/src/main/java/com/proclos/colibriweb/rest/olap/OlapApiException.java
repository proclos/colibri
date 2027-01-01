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

import com.proclos.colibriweb.rest.ApiException;

import jakarta.ws.rs.core.Response.Status;

/** An error of the OLAP REST API ({@link ApiException}): answered as {@code ApiError}. */
public class OlapApiException extends ApiException {

    private static final long serialVersionUID = 1L;

    public OlapApiException(Status status, String message) {
        super(status, message);
    }

    public OlapApiException(Status status, String message, List<String> problems) {
        super(status, message, problems);
    }

    public OlapApiException(Status status, String message, Throwable cause) {
        super(status, message, cause);
    }

    public static OlapApiException notFound(String what, Object id) {
        return new OlapApiException(Status.NOT_FOUND, what + " " + id + " not found");
    }

    /** 404 with a hint after it: the closest names, or those there are ("; did you mean …?"). */
    public static OlapApiException notFound(String what, Object id, String hint) {
        return new OlapApiException(Status.NOT_FOUND, what + " " + id + " not found" + (hint != null ? hint : ""));
    }

    public static OlapApiException badRequest(String message) {
        return new OlapApiException(Status.BAD_REQUEST, message);
    }

    public static OlapApiException forbidden(String message) {
        return new OlapApiException(Status.FORBIDDEN, message);
    }

    public static OlapApiException conflict(String message) {
        return new OlapApiException(Status.CONFLICT, message);
    }

    public static OlapApiException conflict(List<String> problems) {
        return new OlapApiException(Status.CONFLICT, problems.get(0), problems);
    }

    public static OlapApiException readStopped(String message) {
        OlapApiException e = new OlapApiException(Status.SERVICE_UNAVAILABLE, message);
        e.code("read_stopped");
        return e;
    }

    public static OlapApiException olapUnavailable(String message, Throwable cause) {
        OlapApiException e = new OlapApiException(Status.BAD_GATEWAY, message, cause);
        e.code("olap_unavailable");
        return e;
    }
}
