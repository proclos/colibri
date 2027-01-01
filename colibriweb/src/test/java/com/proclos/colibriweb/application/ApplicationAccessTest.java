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

package com.proclos.colibriweb.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.system.TaskController;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/** The application starts on an empty database with all its migrations, and its endpoints refuse who may not use them. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationAccessTest extends AccessTableChecks {

	@Inject
	TaskController tasks;

	@Inject
	EntityManager manager;

	ApplicationAccessTest() {
		super("src/test/resources/access-table.txt", 190);
	}

	@Test
	void everyMigrationRunsOnAnEmptyDatabase() {
		TaskController.MigrationState state = tasks.migrationState(manager);
		assertEquals(List.of(), state.pending());
		assertTrue(state.applied().size() >= 5, state.toString());
	}

	@Test
	void aTokenOfAnotherKeyIsRefused() throws Exception {
		String token = TestInstallation.token("user-etladmin", "etladmin");
		int dot = token.lastIndexOf('.');
		char[] signature = token.substring(dot + 1).toCharArray();
		signature[10] = signature[10] == 'A' ? 'B' : 'A';
		assertEquals(401, call(new Endpoint("GET", "/api/etl/projects", "", ""), token.substring(0, dot + 1) + new String(signature)));
	}

	@Test
	void mcpAndMetricsHaveTheirDoors() throws Exception {
		assertEquals(401, call(new Endpoint("POST", "/mcp/etl", "", ""), null));
		assertEquals(401, call(new Endpoint("POST", "/mcp/kjub", "", ""), null));
		assertEquals(302, call(new Endpoint("GET", "/q/metrics", "", ""), null)); // the web login's
	}

	/** Below a resource's own path too, where JAX-RS looks at no other class: not the web login's redirect. */
	@Test
	void anUnknownPathOfAnApiIsAJsonNotFound() throws Exception {
		String token = TestInstallation.token("tester", "etladmin", "viewadmin");
		for (String path : List.of("/api/olap/nope", "/api/olap/databases/Sales/nope", "/api/olap/projects/1/nope", "/api/etl/projects/Sales/nope", "/api/nope")) {
			HttpResponse<String> answer = answer("GET", path, token);
			assertEquals(404, answer.statusCode(), path);
			assertEquals("{\"status\":404,\"error\":\"No endpoint " + path + "\"}", answer.body());
			assertTrue(answer.headers().firstValue("Content-Type").orElse("").startsWith("application/json"), path);
		}
		assertEquals(404, answer("POST", "/api/olap/databases/Sales/nope", token).statusCode());
		assertEquals(401, answer("GET", "/api/olap/databases/Sales/nope", null).statusCode()); // the door stays before it
	}

	/** gzip also for a browser that prefers Brotli: colibri is built without that library (the root POM). */
	@Test
	void answersAreCompressedWithoutBrotli() throws Exception {
		HttpRequest request = HttpRequest.newBuilder(root.toURI().resolve("/css/default/viewtable.css")).header("Accept-Encoding", "br, gzip").build();
		HttpResponse<Void> answer = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());
		assertEquals(200, answer.statusCode());
		assertEquals("gzip", answer.headers().firstValue("Content-Encoding").orElse(""));
		assertThrows(ClassNotFoundException.class, () -> Class.forName("com.aayushatharva.brotli4j.Brotli4jLoader"));
	}

	private HttpResponse<String> answer(String method, String path, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(root.toURI().resolve(path)).method(method, HttpRequest.BodyPublishers.noBody());
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
	}
}
