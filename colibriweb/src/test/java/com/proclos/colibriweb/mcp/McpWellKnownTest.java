package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;

/** The authorization server the MCP servers' metadata sends clients to. */
class McpWellKnownTest {

    private static Config config(Map<String, String> properties) {
        return new SmallRyeConfigBuilder().withSources(new PropertiesConfigSource(properties, "test", 100)).build();
    }

    @Test
    void theTenantsServerWhenNoOtherIsSet() {
        assertEquals("https://kc.example/realms/api",
                McpWellKnown.authorizationServer(config(Map.of("quarkus.oidc.mcp.auth-server-url", "https://kc.example/realms/api"))));
    }

    @Test
    void thePublicAddressOfAKeycloakColibriReachesInside() {
        assertEquals("https://bi.example/auth/realms/colibri", McpWellKnown.authorizationServer(config(Map.of(
                "quarkus.oidc.mcp.auth-server-url", "http://keycloak:8080/auth/realms/colibri",
                "quarkus.oidc.mcp.resource-metadata.authorization-server", "https://bi.example/auth/realms/colibri"))));
    }

    @Test
    void noneWithoutTheTenant() {
        assertNull(McpWellKnown.authorizationServer(config(Map.of())));
    }
}
