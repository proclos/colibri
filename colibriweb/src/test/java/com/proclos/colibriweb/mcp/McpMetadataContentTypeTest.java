package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;

/** The protected-resource metadata gets a JSON content type where the handler (Quarkus OIDC) sets none. */
class McpMetadataContentTypeTest {

    private Vertx vertx;
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        // stands in for Quarkus OIDC's metadata handler: JSON without a content type
        router.get(McpMetadataContentType.PATH + "*").handler(ctx -> ctx.response().end("{\"resource\":\"x\"}"));
        router.get("/typed").handler(ctx -> ctx.response().putHeader("Content-Type", "text/plain").end("x"));
        router.get("/other").handler(ctx -> ctx.response().end("x"));
        new McpMetadataContentType().registerRoutes(router);
        server = vertx.createHttpServer().requestHandler(router).listen(0).toCompletionStage().toCompletableFuture()
                .get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void stop() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private String contentType(String path) throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + server.actualPort() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.headers().firstValue("Content-Type").orElse(null);
    }

    @Test
    void metadataGetsJson() throws Exception {
        assertEquals("application/json", contentType(McpMetadataContentType.PATH));
        assertEquals("application/json", contentType(McpMetadataContentType.PATH + "/kjub"));
    }

    @Test
    void otherPathsUntouched() throws Exception {
        assertNull(contentType("/other"));
        assertEquals("text/plain", contentType("/typed"));
    }
}
