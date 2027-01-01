package com.proclos.colibriweb.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;

/** The names an API method takes as query parameters, and the 400 message for others (POST …/adhoc/data?lines=0, 2026-12-17). */
class UnknownQueryParametersTest {

    @SuppressWarnings("unused")
    void list(@PathParam("id") Long id, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit, String body) {
    }

    @SuppressWarnings("unused")
    void read(@PathParam("project") String project, Object body) {
    }

    @Test
    void declaredQueryParameters() throws Exception {
        assertEquals(Set.of("limit", "offset"), UnknownQueryParameters.queryParameters(
                getClass().getDeclaredMethod("list", Long.class, Integer.class, Integer.class, String.class)));
        assertEquals(Set.of(), UnknownQueryParameters.queryParameters(getClass().getDeclaredMethod("read", String.class, Object.class)));
    }

    @Test
    void messages() {
        assertEquals("Unknown query parameter lines: this request takes none; its options go in the JSON body",
                UnknownQueryParameters.message("POST", List.of("lines"), Set.of()));
        assertEquals("Unknown query parameters page, size: this request takes limit, offset",
                UnknownQueryParameters.message("GET", List.of("page", "size"), new java.util.TreeSet<>(Set.of("offset", "limit"))));
    }

    @Test
    void theCoresApisAndThoseOfAPrivatePartAreChecked() {
        assertTrue(UnknownQueryParameters.checked("/api/olap/views", List.of()));
        assertFalse(UnknownQueryParameters.checked("/api/client/v1/views", List.of("/api/extra")));
        assertFalse(UnknownQueryParameters.checked("/api/extra/things", List.of()));
        assertTrue(UnknownQueryParameters.checked("/api/extra/things", List.of("/api/extra")));
        assertFalse(UnknownQueryParameters.checked("/api/extras", List.of("/api/extra")));
    }
}
