package com.proclos.colibriweb.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.client.ClientApiExceptionMapper;

import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;

class ApiErrorMapperTest {

    @Test
    void onlyApiPathsAreAnswered() {
        assertTrue(ApiErrorMapper.isApi("/api/olap/views/abc"));
        assertTrue(ApiErrorMapper.isApi("/api/client/v1/databases"));
        assertFalse(ApiErrorMapper.isApi("/etl-documentation/Live"));
        assertFalse(ApiErrorMapper.isApi("/ETL/home/home.xhtml"));
        assertFalse(ApiErrorMapper.isApi(null));
        assertFalse(ApiErrorMapper.isApi("/api/etl/companies")); // kept as it was for the external app
    }

    @Test
    void apisAnswerStatusAndError() {
        Response r = ApiErrorMapper.answer("/api/olap/views", 400, "bad");
        assertEquals(400, r.getStatus());
        assertEquals("application/json", r.getMediaType().toString());
        ApiError e = (ApiError) r.getEntity();
        assertEquals(400, e.status);
        assertEquals("bad", e.error);
        assertEquals(null, e.problems);
    }

    @Test
    void theClientApiAnswersRfc7807() {
        Response r = ApiErrorMapper.answer("/api/client/v1/nope", 404, "No endpoint");
        assertEquals("application/problem+json", r.getMediaType().toString());
        ClientApiExceptionMapper.Problem p = (ClientApiExceptionMapper.Problem) r.getEntity();
        assertEquals(404, p.status);
        assertEquals("not_found", p.code);
        assertEquals("No endpoint", p.detail);
        assertEquals("internal_error", ((ClientApiExceptionMapper.Problem) ApiErrorMapper.answer("/api/client/v1", 500, "x").getEntity()).code);
    }

    @Test
    void frameworkMessagesSayWhatWasNotFound() {
        assertTrue(ApiErrorMapper.message(new NotFoundException(), 404, "/api/olap/views/abc").startsWith("No endpoint /api/olap/views/abc"));
        assertTrue(ApiErrorMapper.message(new NotFoundException(), 405, "/api/etl/status").contains("Method not allowed"));
    }

    @Test
    void outsideTheApisTheFrameworksAnswerStays() {
        assertEquals(404, ApiErrorMapper.frameworkDefault(new NotFoundException()).getStatus()); // never 204, as a null answer gave
        assertEquals(400, ApiErrorMapper.frameworkDefault(new com.fasterxml.jackson.core.JsonParseException(null, "bad")).getStatus());
        assertEquals(403, ApiErrorMapper.frameworkDefault(new io.quarkus.security.ForbiddenException()).getStatus());
        assertEquals(401, ApiErrorMapper.frameworkDefault(new io.quarkus.security.UnauthorizedException()).getStatus());
        assertEquals(500, ApiErrorMapper.frameworkDefault(new IllegalStateException("x")).getStatus());
        // a login whose token could not be renewed (Keycloak 503 on stage, 2026-11-24): a new login, not a server error
        assertEquals(401, ApiErrorMapper.frameworkDefault(new io.quarkus.oidc.runtime.TokenAutoRefreshException(null)).getStatus());
    }
}
