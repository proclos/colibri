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
package com.proclos.colibriweb.rest.etl;

import java.util.List;

import com.proclos.colibriweb.rest.ApiException;

import jakarta.ws.rs.core.Response.Status;

/** An error of the ETL REST API ({@link ApiException}): answered as {@code ApiError}. */
public class EtlApiException extends ApiException {

    private static final long serialVersionUID = 1L;

    public EtlApiException(Status status, String message) {
        super(status, message);
    }

    public EtlApiException(Status status, String message, List<String> problems) {
        super(status, message, problems);
    }

    public EtlApiException(Status status, String message, Throwable cause) {
        super(status, message, cause);
    }

    public static EtlApiException notFound(String what, Object id) {
        return new EtlApiException(Status.NOT_FOUND, what + " " + id + " not found");
    }

    public static EtlApiException badRequest(String message) {
        return new EtlApiException(Status.BAD_REQUEST, message);
    }

    public static EtlApiException forbidden(String message) {
        return new EtlApiException(Status.FORBIDDEN, message);
    }

    public static EtlApiException conflict(String message) {
        return new EtlApiException(Status.CONFLICT, message);
    }

    public static EtlApiException conflict(List<String> problems) {
        return new EtlApiException(Status.CONFLICT, problems.get(0), problems);
    }
}
