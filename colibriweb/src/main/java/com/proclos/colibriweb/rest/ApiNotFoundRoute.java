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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.vertx.http.runtime.RouteConstants;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

/**
 * A 404 in the API's format for what no resource below {@code /api/} serves. {@link ApiNotFoundResource} answers only where no
 * resource's class path matches: once one does ({@code /api/olap/databases} for {@code /api/olap/databases/Sales/nope}), JAX-RS looks
 * at no other class, and the request fell through to the web application, which redirects to the browser login (seen on stage
 * 2026-12-29 as the login server's 403 page). This route runs after the REST endpoints and before the web application; the path
 * policies have checked the caller before it.
 */
@ApplicationScoped
public class ApiNotFoundRoute {

    @Inject
    ObjectMapper mapper;

    void registerRoutes(@Observes Router router) {
        router.route("/api/*").order(RouteConstants.ROUTE_ORDER_DEFAULT - 1).handler(this::answer);
    }

    private void answer(RoutingContext ctx) {
        String path = ctx.normalizedPath();
        if (!ApiErrorMapper.isApi(path)) {
            ctx.next();
            return;
        }
        try (var answer = ApiErrorMapper.answer(path, 404, "No endpoint " + path)) {
            ctx.response().setStatusCode(404).putHeader(HttpHeaders.CONTENT_TYPE, answer.getMediaType().toString())
                    .end(mapper.writeValueAsString(answer.getEntity()));
        } catch (JsonProcessingException e) {
            ctx.fail(e);
        }
    }
}
