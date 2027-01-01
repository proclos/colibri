package com.proclos.colibriweb.mcp;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;

import io.vertx.core.http.HttpHeaders;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * The {@code /.well-known} answers MCP clients look for (plan ai-mcp-integration §12, 2026-12-03):
 * <ul>
 * <li>The protected-resource metadata at each server's own path (RFC 9728), {@code /.well-known/oauth-protected-resource/mcp/kjub}
 * and {@code .../mcp/etl}: Quarkus OIDC serves the tenant mcp's metadata only at {@code .../mcp}, so a client that starts
 * its discovery at the server's path ({@code claude mcp login}) got the web login's redirect to an HTML page and failed
 * ("JSON Parse error: Unrecognized token '<'"). The answer is Quarkus's (authorization server, scopes), with the server's
 * own URL as {@code resource}, which the RFC requires to match the URL the client used.</li>
 * <li>404 for every other {@code /.well-known} path, instead of the web login's redirect: a client probing for metadata
 * (an authorization server's, the root path's) then falls back as the specs intend.</li>
 * </ul>
 * The servers come from the configuration ({@code quarkus.mcp.server.<name>.http.root-path}), so a new one is covered.
 */
@ApplicationScoped
public class McpWellKnown {

    static final String METADATA = "/.well-known/oauth-protected-resource";

    void registerRoutes(@Observes Router router) {
        Config config = ConfigProvider.getConfig();
        Map<String, String> servers = servers(config);
        String authServer = authorizationServer(config);
        List<String> scopes = config.getOptionalValues("quarkus.oidc.mcp.resource-metadata.scopes", String.class).orElse(List.of());
        boolean https = config.getOptionalValue("quarkus.oidc.mcp.resource-metadata.force-https-scheme", Boolean.class).orElse(true);
        for (Map.Entry<String, String> s : servers.entrySet()) {
            String path = METADATA + s.getValue();
            router.get(path).order(-110).handler(ctx -> metadata(ctx, s.getValue(), authServer, scopes, https));
        }
        // anything else below /.well-known, but Quarkus's own metadata path (.../mcp) and the ones above
        router.routeWithRegex("^/\\.well-known/.*").order(-105).handler(ctx -> {
            String p = ctx.normalizedPath();
            if (p.equals(METADATA + "/mcp") || servers.values().stream().anyMatch(v -> p.equals(METADATA + v))) {
                ctx.next();
                return;
            }
            ctx.response().setStatusCode(404).putHeader(HttpHeaders.CONTENT_TYPE, "text/plain").end("Not found");
        });
    }

    /**
     * The authorization server clients are sent to, as in Quarkus's own metadata: {@code resource-metadata.authorization-server}
     * if set, else the one colibri talks to. They differ where colibri reaches Keycloak inside, as the bundled one at
     * {@code http://keycloak:8080}.
     */
    static String authorizationServer(Config config) {
        return config.getOptionalValue("quarkus.oidc.mcp.resource-metadata.authorization-server", String.class)
                .or(() -> config.getOptionalValue("quarkus.oidc.mcp.auth-server-url", String.class)).orElse(null);
    }

    /** name -> root path ("/mcp/kjub") of each configured MCP server. */
    static Map<String, String> servers(Config config) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : config.getPropertyNames()) {
            // named servers only: "quarkus.mcp.server.http.root-path" is the (disabled) default server's
            if (key.startsWith("quarkus.mcp.server.") && key.endsWith(".http.root-path")
                    && key.length() > "quarkus.mcp.server.".length() + ".http.root-path".length()) {
                String name = key.substring("quarkus.mcp.server.".length(), key.length() - ".http.root-path".length());
                Optional<String> path = config.getOptionalValue(key, String.class);
                path.filter(v -> v.startsWith("/mcp/")).ifPresent(v -> result.put(name, v));
            }
        }
        return result;
    }

    private static void metadata(RoutingContext ctx, String serverPath, String authServer, List<String> scopes, boolean https) {
        if (authServer == null) {
            ctx.next();
            return;
        }
        URI uri = URI.create(ctx.request().absoluteURI());
        // as Quarkus's metadata: https forced (a proxy terminates TLS on the servers, standard port), else the request's own
        String scheme = https ? "https" : uri.getScheme();
        String port = !https && uri.getPort() > 0 && uri.getPort() != 80 ? ":" + uri.getPort() : "";
        JsonObject json = new JsonObject().put("resource", scheme + "://" + uri.getHost() + port + serverPath)
                .put("scopes_supported", new JsonArray(new ArrayList<>(scopes)))
                .put("authorization_servers", new JsonArray().add(authServer));
        ctx.response().putHeader(HttpHeaders.CONTENT_TYPE, "application/json").end(json.encode());
    }
}
