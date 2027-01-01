package com.proclos.colibriweb.mcp;

import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Gives the MCP servers' OAuth protected-resource metadata (served by Quarkus OIDC, tenant mcp, at
 * /.well-known/oauth-protected-resource/mcp...) a JSON content type: Quarkus sends the JSON without one, and strict MCP
 * clients then refuse it (Open WebUI's aiohttp: "Attempt to decode JSON with unexpected mimetype"), find no
 * authorization server and log in nowhere. A content type set by Quarkus itself is left as it is.
 */
@ApplicationScoped
public class McpMetadataContentType {

    static final String PATH = "/.well-known/oauth-protected-resource/mcp";

    void registerRoutes(@Observes Router router) {
        router.routeWithRegex("^" + PATH.replace(".", "\\.") + "(/.*)?$").order(-100).handler(ctx -> {
            HttpServerResponse response = ctx.response();
            ctx.addHeadersEndHandler(v -> setJsonIfMissing(response));
            ctx.next();
        });
    }

    static void setJsonIfMissing(HttpServerResponse response) {
        if (response.getStatusCode() == 200 && !response.headers().contains(HttpHeaders.CONTENT_TYPE)) {
            response.putHeader(HttpHeaders.CONTENT_TYPE, "application/json");
        }
    }
}
