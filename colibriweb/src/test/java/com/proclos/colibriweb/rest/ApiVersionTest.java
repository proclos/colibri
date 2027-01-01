package com.proclos.colibriweb.rest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Project;

class ApiVersionTest {

    @Test
    void theVersionComesFromTheBodyOrIfMatch() {
        assertNull(ApiSupport.expectedVersion(null, null));
        assertNull(ApiSupport.expectedVersion(null, "*"));
        assertEquals(7, ApiSupport.expectedVersion(7, null));
        assertEquals(12, ApiSupport.expectedVersion(null, "\"12\""));
        assertEquals(12, ApiSupport.expectedVersion(null, "W/\"12\""));
        assertEquals(12, ApiSupport.expectedVersion(null, "12"));
        assertEquals(12, ApiSupport.expectedVersion(12, "\"12\""));
    }

    @Test
    void contradictionsAndNonsenseAre400() {
        assertEquals(400, assertThrows(ApiException.class, () -> ApiSupport.expectedVersion(1, "2")).getStatus().getStatusCode());
        assertEquals(400, assertThrows(ApiException.class, () -> ApiSupport.expectedVersion(null, "abc")).getStatus().getStatusCode());
    }

    @Test
    void anotherVersionIs409() {
        Project p = new Project();
        p.setVersion(4);
        assertDoesNotThrow(() -> ApiSupport.requireVersion(p, null, "Project x")); // no version given: as before
        assertDoesNotThrow(() -> ApiSupport.requireVersion(p, 4, "Project x"));
        ApiException e = assertThrows(ApiException.class, () -> ApiSupport.requireVersion(p, 3, "Project x"));
        assertEquals(409, e.getStatus().getStatusCode());
        assertTrue(e.getMessage().contains("version 4") && e.getMessage().contains("expects 3"), e.getMessage());
    }
}
