package com.proclos.colibriweb.system.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The bundled Keycloak's realm (resource/admin/server-setup/keycloak/colibri-realm.json) offers exactly the roles colibri
 * knows: each scope's four roles (modules.xml) and the planner role (M37). A role added to a scope without the realm, or
 * the other way round, fails here.
 */
class BundledRealmRolesTest {

    private static final Path REALM = Path.of("../resource/admin/server-setup/keycloak/colibri-realm.json");
    private static final Path MODULES = Path.of("src/main/resources/META-INF/resources/WEB-INF/config/modules");
    private static final Pattern SCOPE_ROLE = Pattern.compile("\\b(?:adminRole|customerAdminRole|userRole|guestRole)=\"([^\"]+)\"");

    @Test
    void theRealmsClientRolesAreColibrisRoles() throws Exception {
        Set<String> expected = new TreeSet<>();
        for (String scope : new String[] { "01_etl", "02_kjub" }) {
            Matcher m = SCOPE_ROLE.matcher(Files.readString(MODULES.resolve(scope).resolve("modules.xml")));
            while (m.find()) {
                expected.add(m.group(1));
            }
        }
        assertEquals(8, expected.size(), "four roles per scope");
        expected.add(M37.ROLE);

        JsonNode realm = new ObjectMapper().readTree(REALM.toFile());
        Set<String> offered = new TreeSet<>();
        realm.path("roles").path("client").path("colibri").forEach(r -> offered.add(r.path("name").asText()));
        assertEquals(expected, offered);

        // the first user is administrator of both scopes, with roles the realm has
        JsonNode admin = realm.path("users").get(0);
        Set<String> adminRoles = new TreeSet<>();
        admin.path("clientRoles").path("colibri").forEach(r -> adminRoles.add(r.asText()));
        assertEquals(Set.of("etladmin", "viewadmin"), adminRoles);
        assertTrue(offered.containsAll(adminRoles));
    }
}
