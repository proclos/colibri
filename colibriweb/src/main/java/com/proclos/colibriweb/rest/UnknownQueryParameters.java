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

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Refuses a query parameter that the matched method of the ETL or OLAP API, or an API of a private part
 * ({@code colibri.api.extension-paths}), does not declare (400, naming the ones it takes). Until 2026-12-17 such a parameter
 * was ignored without a word: {@code POST …/adhoc/data?lines=0} read the default 100 lines, since a data read takes its
 * options in the JSON body. The client API ({@code /api/client/v1}) is an external contract and stays lenient.
 */
public class UnknownQueryParameters {

    private static final List<String> CHECKED = List.of("/api/etl", "/api/olap");

    /** Further APIs with the same rule, from a private part (its microprofile-config.properties). */
    @ConfigProperty(name = "colibri.api.extension-paths")
    Optional<List<String>> extensionPaths = Optional.empty();

    private final Map<Method, Set<String>> declared = new ConcurrentHashMap<>();

    @ServerRequestFilter
    public Response check(ContainerRequestContext request, ResourceInfo resource) {
        String path = "/" + request.getUriInfo().getPath().replaceFirst("^/", "");
        if (!checked(path, extensionPaths.orElse(List.of())) || resource == null || resource.getResourceMethod() == null
                || ApiNotFoundResource.class.isAssignableFrom(resource.getResourceMethod().getDeclaringClass())) { // no endpoint has this path: its 404 says so
            return null;
        }
        Set<String> given = request.getUriInfo().getQueryParameters().keySet();
        if (given.isEmpty()) {
            return null;
        }
        Set<String> known = declared.computeIfAbsent(resource.getResourceMethod(), UnknownQueryParameters::queryParameters);
        List<String> unknown = new ArrayList<>(given.stream().filter(p -> !known.contains(p)).sorted().toList());
        if (unknown.isEmpty()) {
            return null;
        }
        String message = message(request.getMethod(), unknown, known) + " (the path matched " + request.getMethod() + " "
                + template(resource) + ")";
        return Response.status(Response.Status.BAD_REQUEST).type(MediaType.APPLICATION_JSON)
                .entity(new ApiError(Response.Status.BAD_REQUEST.getStatusCode(), message, null)).build();
    }

    static boolean checked(String path, List<String> extensions) {
        return Stream.concat(CHECKED.stream(), extensions.stream()).anyMatch(api -> path.startsWith(api + "/"));
    }

    static String message(String method, List<String> unknown, Set<String> known) {
        String names = String.join(", ", unknown);
        String what = (unknown.size() == 1 ? "Unknown query parameter " : "Unknown query parameters ") + names;
        if (known.isEmpty()) {
            return what + ": this request takes none" + ("GET".equals(method) || "DELETE".equals(method) ? "" : "; its options go in the JSON body");
        }
        return what + ": this request takes " + String.join(", ", known)
                + ("GET".equals(method) || "DELETE".equals(method) ? "" : "; its other options go in the JSON body");
    }

    /** The matched endpoint's path template, e.g. /api/etl/projects/{project}/{scope}/{name}. */
    static String template(ResourceInfo resource) {
        jakarta.ws.rs.Path type = resource.getResourceClass() != null ? resource.getResourceClass().getAnnotation(jakarta.ws.rs.Path.class) : null;
        jakarta.ws.rs.Path method = resource.getResourceMethod().getAnnotation(jakarta.ws.rs.Path.class);
        String path = (type != null ? type.value() : "") + (method != null ? "/" + method.value() : "");
        return path.replaceAll("/+", "/");
    }

    static Set<String> queryParameters(Method method) {
        Set<String> names = new TreeSet<>();
        for (Annotation[] annotations : method.getParameterAnnotations()) {
            for (Annotation a : annotations) {
                if (a instanceof QueryParam q) {
                    names.add(q.value());
                }
            }
        }
        return names;
    }
}
