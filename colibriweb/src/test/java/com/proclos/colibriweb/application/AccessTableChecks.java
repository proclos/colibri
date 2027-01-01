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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;

/**
 * Every endpoint of an access table (kept in line with the sources by AccessTableTest) refuses who may not use it: without a
 * token, without a role, and with each role below what its row asks for. For the started application.
 */
public abstract class AccessTableChecks {

	/** What a role may do in its scope, as TaskController creates the roles on an empty database. */
	private static final Map<String, Set<String>> PERMISSIONS = Map.of(
			"etladmin", Set.of("ADMIN", "MANAGE", "EDIT", "VIEW"), "etlmanager", Set.of("MANAGE", "EDIT", "VIEW"), "etluser", Set.of("EDIT", "VIEW"), "etlobserver", Set.of("VIEW"),
			"viewadmin", Set.of("ADMIN", "MANAGE", "EDIT", "VIEW"), "viewmanager", Set.of("MANAGE", "EDIT", "VIEW"), "viewer", Set.of("EDIT", "VIEW"), "reporter", Set.of("VIEW"));

	private static final Pattern ROW = Pattern.compile("(GET|POST|PUT|PATCH|DELETE) (/\\S+) \\| (.*?) \\| (.*?) \\| \\S+");
	/** The check a method begins with; one named later may hold for a part of the request only. */
	private static final Pattern PERMISSION = Pattern.compile("^requirePermission\\(([A-Z]+)\\)");
	/** Bodies to try until one gets past the parser: what reads the body runs before the method's own check. */
	private static final String[][] BODIES = { { "application/json", "{}" }, { "application/json", "[]" }, { "application/xml", "<x/>" }, { "application/octet-stream", "x" } };

	record Endpoint(String method, String path, String door, String checks) {

		/** The path with an id and names that exist nowhere. */
		String concrete() {
			return path.replace("{scope}", "jobs").replaceAll("\\{(id|change|[a-z]+Id)(:[^}]*)?}", "999999999").replaceAll("\\{[^}]*}", "nothing");
		}
	}

	@TestHTTPResource("/")
	URL root;

	final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build();

	private final Path table;
	private final int atLeast;

	protected AccessTableChecks(String table, int atLeast) {
		this.table = Path.of(table);
		this.atLeast = atLeast;
	}

	@Test
	void everyEndpointRefusesWhoMayNotUseIt() throws Exception {
		List<Endpoint> endpoints = endpoints();
		assertTrue(endpoints.size() >= atLeast, "only " + endpoints.size() + " endpoints read");
		List<String> wrong = new ArrayList<>();
		for (Endpoint e : endpoints) {
			boolean open = "permit".equals(e.door);
			expect(wrong, e, "no token", call(e, null), open ? Set.of(200) : e.path.startsWith("/api/") ? Set.of(401) : Set.of(302));
			if (open || "authenticated".equals(e.door)) {
				continue;
			}
			Set<String> door = Set.of(e.door.split(","));
			expect(wrong, e, "no role", call(e, TestInstallation.token("norole")), Set.of(403));
			Matcher needed = PERMISSION.matcher(e.checks);
			String permission = needed.find() ? needed.group(1) : e.checks.startsWith("requireCreate") ? "MANAGE" : null;
			for (var role : PERMISSIONS.entrySet()) {
				boolean refused = !door.contains(role.getKey()) || permission != null && !role.getValue().contains(permission);
				if (refused) {
					expect(wrong, e, role.getKey(), call(e, TestInstallation.token("user-" + role.getKey(), role.getKey())), Set.of(403));
				}
			}
		}
		assertEquals("", String.join("\n", wrong));
	}

	/** The other direction: a role that may list things gets its (empty) lists, so the refusals above are no accident. */
	@Test
	void listsAnswerWhoMayUseThem() throws Exception {
		List<String> wrong = new ArrayList<>();
		for (Endpoint e : endpoints()) {
			if (!"GET".equals(e.method) || e.path.contains("{") || "authenticated".equals(e.door) || !e.door.matches("permit|[a-z]+admin|(etl|view).*")) {
				continue;
			}
			String admin = e.door.contains("etladmin") ? "etladmin" : e.door.matches("[a-z]+admin") ? e.door : "viewadmin";
			int status = call(e, TestInstallation.token("user-" + admin, admin));
			if (status == 401 || status == 403 || status == 500) {
				wrong.add(e.path + " as " + admin + ": " + status);
			}
		}
		assertEquals("", String.join("\n", wrong));
	}

	@Test
	void pagesSendToTheLogin() throws Exception {
		List<String> wrong = new ArrayList<>();
		for (String row : table()) {
			if (row.startsWith("PAGE ")) {
				String page = row.split(" ")[1];
				HttpResponse<String> answer = client.send(request(page).header("Accept", "text/html").GET().build(), HttpResponse.BodyHandlers.ofString());
				if (answer.statusCode() != 302 || !answer.headers().firstValue("Location").orElse("").startsWith(TestInstallation.login())) {
					wrong.add(page + ": " + answer.statusCode());
				}
			}
		}
		assertEquals("", String.join("\n", wrong));
	}

	private static void expect(List<String> wrong, Endpoint e, String who, int status, Set<Integer> expected) {
		if (!expected.contains(status)) {
			wrong.add(e.method + " " + e.path + " (" + who + "): " + status + ", not " + expected);
		}
	}

	HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(root.toString().replaceFirst("/$", "") + path)).timeout(Duration.ofSeconds(30));
	}

	int call(Endpoint e, String token) throws IOException, InterruptedException {
		boolean noBody = "GET".equals(e.method) || "DELETE".equals(e.method);
		int status = 0;
		for (String[] body : BODIES) {
			HttpRequest.Builder request = request(e.concrete()).header("Accept", "application/json, */*").header("Content-Type", body[0]);
			if (token != null) {
				request.header("Authorization", "Bearer " + token);
			}
			request.method(e.method, noBody ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body[1]));
			status = client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
			if (noBody || status != 400 && status != 415) {
				break;
			}
		}
		return status;
	}

	private List<String> table() throws IOException {
		return Files.readAllLines(table);
	}

	private List<Endpoint> endpoints() throws IOException {
		return table().stream().map(ROW::matcher).filter(Matcher::matches).map(m -> new Endpoint(m.group(1), m.group(2), m.group(3), m.group(4))).toList();
	}
}
