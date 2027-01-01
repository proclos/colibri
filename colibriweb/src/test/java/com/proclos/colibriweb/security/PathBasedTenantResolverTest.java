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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;

/** Which OIDC tenant a request goes to: the APIs and the OpenAPI description with a token to "api", the rest to the web login. */
class PathBasedTenantResolverTest {

	private static RoutingContext request(String path, String authorization) {
		HttpServerRequest req = (HttpServerRequest) Proxy.newProxyInstance(HttpServerRequest.class.getClassLoader(), new Class<?>[] { HttpServerRequest.class },
				(p, m, a) -> m.getName().equals("getHeader") && "Authorization".equals(a[0]) ? authorization : null);
		return (RoutingContext) Proxy.newProxyInstance(RoutingContext.class.getClassLoader(), new Class<?>[] { RoutingContext.class },
				(p, m, a) -> switch (m.getName()) {
					case "normalizedPath" -> path;
					case "request" -> req;
					default -> null;
				});
	}

	@Test
	void theApisAndTheirDescriptionWithATokenGoToTheApiTenant() {
		PathBasedTenantResolver r = new PathBasedTenantResolver();
		assertEquals("api", r.resolve(request("/api/olap/databases", null)));
		assertEquals("api", r.resolve(request("/q/openapi", "Bearer abc")));
		assertEquals("api", r.resolve(request("/q/openapi", "bearer abc")));
		assertNull(r.resolve(request("/q/openapi", null)), "in a browser the description stays behind the web login");
		assertNull(r.resolve(request("/q/swagger-ui", "Bearer abc")), "Swagger UI is a page for the browser");
		assertEquals("mcp", r.resolve(request("/mcp/kjub", "Bearer abc")));
		assertNull(r.resolve(request("/ETL/home/home.xhtml", "Bearer abc")));
	}

	@Test
	void anExtensionsApiGoesToTheApiTenantToo() {
		PathBasedTenantResolver r = new PathBasedTenantResolver();
		assertNull(r.resolve(request("/api/x/items", null)));
		r.extensionPaths = Optional.of(List.of("/api/x"));
		assertEquals("api", r.resolve(request("/api/x/items", null)));
	}
}
