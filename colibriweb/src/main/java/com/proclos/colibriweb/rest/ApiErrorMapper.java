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


import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.util.Errors;
import com.proclos.colibriweb.rest.client.ClientApiExceptionMapper;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.UriInfo;

/**
 * The errors of the REST APIs that are not their own exceptions, in the APIs' formats: what the framework throws (no
 * method for the path or the HTTP method, a path parameter that is not a number, a media type it cannot read or write),
 * a body that is not valid JSON, and an unexpected exception. Before, these answered with no body at all. The ETL and OLAP
 * APIs (and a private part's) answer {@code {status, error}}, the client API RFC 7807 as its own errors do. Outside {@code /api/} (and
 * for {@code /api/etl/companies}) the answer is the one the framework gives without this class: a mapper that returns
 * {@code null} does not hand the exception on, it answers 204, so the default is rebuilt here ({@link #frameworkDefault}).
 * The APIs' own exceptions have mappers of their own, which are more specific and win.
 */
public class ApiErrorMapper {

    private static final Logger log = LogManager.getLogger(ApiErrorMapper.class);

    @ServerExceptionMapper
    public Response webApplication(WebApplicationException e, UriInfo uri) {
        String path = path(uri);
        int status = e.getResponse() != null ? e.getResponse().getStatus() : 500;
        if (!isApi(path) || status < 400 || e.getResponse().hasEntity()) {
            return frameworkDefault(e); // the framework's own answer: a redirect, a success, or an answer with its body
        }
        if (e.getCause() instanceof JsonProcessingException json) { // a body Jackson could not read, wrapped by the framework
            return json(json, uri);
        }
        return answer(path, status, message(e, status, path));
    }

    @ServerExceptionMapper
    public Response mismatchedInput(MismatchedInputException e, UriInfo uri) {
        return json(e, uri);
    }

    @ServerExceptionMapper
    public Response jsonProcessing(JsonProcessingException e, UriInfo uri) {
        return json(e, uri);
    }

    @ServerExceptionMapper
    public Response unexpected(Exception e, UriInfo uri) {
        String path = path(uri);
        if (!isApi(path) || isAuthentication(e)) {
            return frameworkDefault(e);
        }
        if (isConfiguration(e)) { // the project's or the request's mistake, not the server's: said to the caller, no error in the log
            String message = Errors.describe(e);
            log.info("Refused " + path + ": " + message);
            return answer(path, 409, message);
        }
        log.error("Unexpected error in " + path + ": " + e, e);
        return answer(path, 500, "Unexpected error: " + Errors.describe(e));
    }

    private Response json(JsonProcessingException e, UriInfo uri) {
        String path = path(uri);
        if (!isApi(path)) {
            return frameworkDefault(e);
        }
        String where = e.getLocation() != null ? " (line " + e.getLocation().getLineNr() + ", column " + e.getLocation().getColumnNr() + ")" : "";
        String field = e instanceof MismatchedInputException m && !m.getPath().isEmpty()
                ? " in field " + m.getPathReference().replaceAll("^[^\\[]*\\[", "[").replace("\"", "'")
                : "";
        return answer(path, 400, "The body is not valid JSON for this request" + field + where + ": " + e.getOriginalMessage());
    }

    /**
     * What the framework answers without this class: a {@link WebApplicationException}'s own response, 400 for a body
     * Jackson cannot read, 401/403 for Quarkus' security exceptions, otherwise 500 (logged).
     */
    static Response frameworkDefault(Throwable e) {
        if (e instanceof WebApplicationException w && w.getResponse() != null) {
            return w.getResponse();
        }
        if (e instanceof JsonProcessingException) {
            return Response.status(Status.BAD_REQUEST).build();
        }
        String name = e.getClass().getName();
        if (name.startsWith("io.quarkus.security.")) {
            return Response.status(name.endsWith("ForbiddenException") ? Status.FORBIDDEN : Status.UNAUTHORIZED).build();
        }
        if (isAuthentication(e)) {
            // the login's token could not be renewed (e.g. Keycloak answered 503): a new login, not a server error;
            // seen on stage 2026-11-24 as a 500 with a stack trace (error-handling-and-messages.md step 2)
            log.warn("Login could not be renewed, answered 401: " + e.getClass().getSimpleName()
                    + (e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : ""));
            return Response.status(Status.UNAUTHORIZED).build();
        }
        log.error("Unexpected error: " + e, e);
        return Response.serverError().build();
    }

    /**
     * Quarkus' security exceptions (a refused or failed authentication) and a login whose token could not be renewed
     * ({@code TokenAutoRefreshException}, e.g. Keycloak unreachable). Other OIDC exceptions (also a broken configuration)
     * stay server errors.
     */
    static boolean isAuthentication(Throwable e) {
        String name = e.getClass().getName();
        return name.startsWith("io.quarkus.security.") || name.equals("io.quarkus.oidc.runtime.TokenAutoRefreshException");
    }

    /** A component that is wrongly configured, or can't be created for that; not when a bug lies behind it. */
    static boolean isConfiguration(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (Errors.isInternal(t)) {
                return false;
            }
        }
        Throwable cause = Errors.unwrap(e);
        return isConfigurationType(e) || isConfigurationType(cause);
    }

    private static boolean isConfigurationType(Throwable e) {
        return e instanceof ConfigurationException || e instanceof CreationException;
    }

    /** The message of a framework exception: what was not found or not allowed, rather than "HTTP 404 Not Found". */
    static String message(WebApplicationException e, int status, String path) {
        return switch (status) {
        case 404 -> "No endpoint " + path + " (or a path parameter of the wrong type)";
        case 405 -> "Method not allowed for " + path;
        case 415 -> "Unsupported media type for " + path + ": send application/json (or what the endpoint documents)";
        case 406 -> "Not acceptable: " + path + " cannot answer in the requested media type";
        default -> e.getMessage() != null ? e.getMessage() : Status.fromStatusCode(status) != null ? Status.fromStatusCode(status).getReasonPhrase() : "Error";
        };
    }

    /** The API paths answered here; {@code /api/etl/companies} keeps its behaviour for the external app (plan etl-rest-api.md). */
    static boolean isApi(String path) {
        return path != null && path.startsWith("/api/") && !path.equals("/api/etl/companies");
    }

    static boolean isClientApi(String path) {
        return path != null && (path.equals("/api/client") || path.startsWith("/api/client/"));
    }

    static String path(UriInfo uri) {
        try {
            String p = uri.getPath();
            return p.startsWith("/") ? p : "/" + p;
        } catch (Exception e) {
            return null;
        }
    }

    /** The answer in the format of the API the path belongs to. */
    static Response answer(String path, int status, String message) {
        if (isClientApi(path)) {
            ClientApiExceptionMapper.Problem p = new ClientApiExceptionMapper.Problem();
            Status s = Status.fromStatusCode(status);
            p.title = s != null ? s.getReasonPhrase() : "Error";
            p.status = status;
            p.detail = message;
            p.code = status == 500 ? "internal_error" : s != null ? ClientApiExceptionMapper.code(s) : "error";
            return Response.status(status).type("application/problem+json").entity(p).build();
        }
        return Response.status(status).type(MediaType.APPLICATION_JSON).entity(new ApiError(status, message, null)).build();
    }
}
