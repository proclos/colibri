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

package com.proclos.colibriweb.security;

import java.util.List;
import java.util.Optional;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.oidc.TenantResolver;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class PathBasedTenantResolver implements TenantResolver {

    /** The core's APIs with the bearer tenant "api". */
    static final List<String> API_PATHS = List.of("/api/etl", "/api/olap");

    /** Further APIs with the same tenant, from a private part (its microprofile-config.properties). */
    @ConfigProperty(name = "colibri.api.extension-paths")
    Optional<List<String>> extensionPaths = Optional.empty();

    @Override
    public String resolve(RoutingContext context) {
        String path = context.normalizedPath();
        if (path != null && (startsWithAny(path, API_PATHS) || startsWithAny(path, extensionPaths.orElse(List.of())))) {
            return "api";
        }
        if (path != null && (path.equals("/mcp") || path.startsWith("/mcp/") || path.startsWith("/.well-known/oauth-protected-resource/mcp"))) {
            return "mcp"; // the MCP servers: bearer tokens of the web login's realm (plan ai-mcp-integration)
        }
        if (path != null && path.startsWith("/q/openapi") && bearer(context)) {
            return "api"; // the APIs' description for API clients with their token; in a browser it stays behind the web login
        }
        return null;
    }

    private static boolean startsWithAny(String path, List<String> prefixes) {
        return prefixes.stream().anyMatch(path::startsWith);
    }

    /** Whether the request brings a bearer token. */
    static boolean bearer(RoutingContext context) {
        String header = context.request() == null ? null : context.request().getHeader("Authorization");
        return header != null && header.regionMatches(true, 0, "Bearer ", 0, 7);
    }
}
