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

import java.util.List;

import jakarta.ws.rs.core.Response.Status;

/**
 * An error of the ETL, OLAP or PAD API: an HTTP status, a message, and optionally the single problems (a validation's
 * messages, for example). Answered as {@link ApiError} by {@link ApiExceptionMapper}. Each API has its subclass
 * ({@code EtlApiException}, {@code OlapApiException}, {@code PadApiException}, {@code ClientApiException}) with the
 * factories its resources use. Code shared by several APIs throws one of them, and each API answers it in its own format:
 * the client API as problem details, with {@link #getCode()}.
 */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Status status;
    private final List<String> problems;
    private String code;

    public ApiException(Status status, String message) {
        this(status, message, List.of(), null);
    }

    public ApiException(Status status, String message, List<String> problems) {
        this(status, message, problems, null);
    }

    public ApiException(Status status, String message, Throwable cause) {
        this(status, message, List.of(), cause);
    }

    public ApiException(Status status, String message, List<String> problems, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.problems = problems != null ? problems : List.of();
    }

    public Status getStatus() {
        return status;
    }

    public List<String> getProblems() {
        return problems;
    }

    /** A short machine-readable name of the error ({@code view_not_found}) for the client API; null: the status' name. */
    public String getCode() {
        return code;
    }

    /** Sets {@link #getCode()}: {@code throw OlapApiException.badRequest("…").code("view_empty")}. */
    public ApiException code(String code) {
        this.code = code;
        return this;
    }
}
