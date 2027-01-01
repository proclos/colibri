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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.security.token.AccessToken;
import com.proclos.colibriweb.security.token.AccessTokenService;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * The OLAP API, the client API and the KJUB MCP server read Views and dashboards through one path ({@code ViewReads},
 * {@code OlapLookup}): the same View gives the same figures and the same refusals through all three.
 */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationReadPathsTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	/** A status and the answer: JSON of the REST APIs, the text of an MCP tool (200, or 0 for a tool's error). */
	private record Answer(int status, JsonNode json, String text) {
	}

	@TestHTTPResource("/")
	URL root;

	@Inject
	EntityManager manager;

	@Inject
	AccessTokenService tokens;

	private final HttpClient http = HttpClient.newHttpClient();
	private String key;
	private String session;
	private String server = "kjub";

	private HttpResponse<String> send(String method, String path, String token, Object body, String... headers) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(root.toString().replaceFirst("/$", "") + path)).timeout(Duration.ofMinutes(3))
				.header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
		if (headers.length > 0) {
			request.headers(headers);
		}
		return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)))
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	private String user = "tester";
	private List<String> groups = List.of();
	private String[] roles = { "etladmin", "viewadmin" };

	private Answer rest(String path, Object body) throws IOException, InterruptedException {
		HttpResponse<String> r = send("POST", "/api/olap" + path, TestInstallation.token(user, groups, roles), body);
		return new Answer(r.statusCode(), JSON.readTree(r.body()), r.body());
	}

	private Answer client(String method, String path, Object body) throws IOException, InterruptedException {
		HttpResponse<String> r = send(method, "/api/client/v1" + path, key, body);
		return new Answer(r.statusCode(), JSON.readTree(r.body()), r.body());
	}

	private JsonNode mcp(String method, Object params, boolean notification) throws IOException, InterruptedException {
		Map<String, Object> message = new HashMap<>(Map.of("jsonrpc", "2.0", "method", method, "params", params));
		if (!notification) {
			message.put("id", 1);
		}
		List<String> headers = new ArrayList<>(List.of("Accept", "application/json, text/event-stream"));
		if (session != null) {
			headers.addAll(List.of("Mcp-Session-Id", session));
		}
		HttpResponse<String> r = send("POST", "/mcp/" + server, TestInstallation.token(user, groups, roles), message, headers.toArray(String[]::new));
		assertTrue(r.statusCode() < 300, () -> method + ": " + r.statusCode() + " " + r.body());
		r.headers().firstValue("Mcp-Session-Id").ifPresent(s -> session = s);
		if (notification) {
			return null;
		}
		// JSON, or the same as a server-sent event
		String json = r.body().lines().filter(l -> l.startsWith("data:")).map(l -> l.substring(5)).filter(l -> l.contains("\"id\"")).findFirst().orElse(r.body());
		return JSON.readTree(json);
	}

	private Answer tool(String name, Map<String, Object> arguments) throws IOException, InterruptedException {
		JsonNode result = mcp("tools/call", Map.of("name", name, "arguments", arguments), false).path("result");
		assertTrue(result.has("content"), () -> name + ": " + result);
		return new Answer(result.path("isError").asBoolean() ? 0 : 200, null, result.path("content").path(0).path("text").asText());
	}

	/** A key for the client API of a new user with this role. */
	private String key(String name, String role, String... groups) {
		return QuarkusTransaction.requiringNew().call(() -> {
			ColibriUser user = new ColibriUser();
			user.setUsername(name);
			user.setEnabled(true);
			user.getRoles().add(manager.createQuery("from ColibriRole r where r.name = :role", ColibriRole.class).setParameter("role", role).getResultList().get(0));
			for (String group : groups) {
				user.getGroups().add(manager.createQuery("from ColibriGroup g where g.name = :name", ColibriGroup.class).setParameter("name", group).getSingleResult());
			}
			manager.persist(user);
			manager.flush();
			return tokens.create(user, "test", 30, List.of(AccessToken.SCOPE_OLAP_READ)).key();
		});
	}

	private void logIn() throws IOException, InterruptedException {
		key = key("spreadsheet", "viewadmin");
		connect("kjub");
	}

	/** Starts a session with one of the MCP servers. */
	private void connect(String name) throws IOException, InterruptedException {
		server = name;
		session = null;
		mcp("initialize", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(), "clientInfo", Map.of("name", "test", "version", "1")), false);
		mcp("notifications/initialized", Map.of(), true);
	}

	/** The View's grid as text: the columns' header tuples, then per row its member labels (not from MCP) and formatted cells. */
	private static List<String> grid(JsonNode answer) {
		List<String> grid = new ArrayList<>();
		answer.path("columns").forEach(c -> grid.add(join(c, null)));
		for (JsonNode row : answer.path("rows")) {
			grid.add(join(row.path("members"), "label") + " | " + join(row.path("cells"), "formatted"));
		}
		return grid;
	}

	private static String join(JsonNode list, String field) {
		List<String> values = new ArrayList<>();
		list.forEach(n -> values.add((field == null ? n : n.path(field)).asText().trim()));
		return String.join(" / ", values);
	}

	private static List<String> cells(JsonNode row) {
		List<String> values = new ArrayList<>();
		row.path("cells").forEach(c -> values.add(c.path("formatted").asText().trim()));
		return values;
	}

	/** The rows of an MCP answer's table, header first, each as its cells. */
	private static List<List<String>> table(String text) {
		List<List<String>> rows = new ArrayList<>();
		text.lines().filter(l -> l.startsWith("|") && !l.startsWith("| ---")).forEach(l -> {
			String[] parts = l.split("\\|", -1);
			rows.add(List.of(parts).subList(1, parts.length - 1).stream().map(String::trim).toList());
		});
		return rows;
	}

	/** The View through all three APIs: the same page, or the same refusal; the grid (empty when refused). */
	private List<String> same(JsonNode view, String connection, int offset) throws Exception {
		String name = view.path("name").asText() + " from " + offset + " as " + user;
		long id = view.path("id").asLong();
		Answer rest = rest("/data/views/" + id, Map.of("maxRows", 3, "offset", offset));
		Answer client = client("POST", "/databases/" + connection + "/views/" + id + "/data", Map.of("max_rows", 3, "offset", offset));
		Answer mcp = tool("run_view", Map.of("connection", connection, "view", String.valueOf(id), "maxRows", 3, "offset", offset));
		assertEquals(rest.status(), client.status(), name + ": " + rest.text() + " / " + client.text());
		assertEquals(rest.status() == 200 ? 200 : 0, mcp.status(), name + ": " + mcp.text());
		if (rest.status() != 200) {
			assertEquals(400, rest.status(), name + ": " + rest.text());
			assertEquals(rest.json().path("error").asText(), client.json().path("detail").asText(), name);
			assertEquals(rest.json().path("error").asText(), mcp.text(), name);
			return List.of();
		}
		assertEquals(grid(rest.json()), grid(client.json()), name);
		assertEquals(rest.json().path("truncated"), client.json().path("truncated"), name);
		sameTable(name, rest.json(), mcp.text());
		assertEquals(rest.json().path("truncated").asBoolean(), mcp.text().contains("next page: offset"), name);
		return grid(rest.json());
	}

	/** The layout of a View, not saved, through the two APIs that take one. */
	private void sameUnsaved(JsonNode view, JsonNode layout, String connection) throws Exception {
		String name = view.path("name").asText() + ", unsaved, as " + user;
		String cube = view.path("cube").asText();
		long id = view.path("id").asLong();
		Answer rest = rest("/data/query", Map.of("connectionId", Long.valueOf(connection), "cube", cube, "layout", layout, "viewId", id, "maxRows", 3));
		Answer mcp = tool("preview_view", Map.of("connection", connection, "cube", cube, "layout", layout, "view", String.valueOf(id), "max_rows", 3));
		assertEquals(rest.status() == 200 ? 200 : 0, mcp.status(), name + ": " + rest.text() + " / " + mcp.text());
		if (rest.status() != 200) {
			assertEquals(rest.json().path("error").asText(), mcp.text(), name);
			return;
		}
		assertEquals(rest.json().path("rows").size(), table(mcp.text()).size() - 1, name);
	}

	/** The table of an MCP answer has the columns and cells of the OLAP API's answer. */
	private static void sameTable(String name, JsonNode rest, String text) {
		List<List<String>> table = table(text);
		int headers = rest.path("rowHeaders").size();
		List<String> columns = new ArrayList<>();
		rest.path("columns").forEach(c -> columns.add(join(c, null)));
		assertEquals(columns, table.get(0).subList(headers, table.get(0).size()), name);
		assertEquals(rest.path("rows").size(), table.size() - 1, name);
		for (int r = 0; r < rest.path("rows").size(); r++) {
			assertEquals(cells(rest.path("rows").get(r)), table.get(r + 1).subList(headers, table.get(r + 1).size()), name + ", row " + r);
		}
	}

	@Test
	void aViewIsTheSameThroughEveryApi() throws Exception {
		Api api = new Api(root);
		api.sample("climate", "Climate");
		logIn();
		List<JsonNode> views = new ArrayList<>();
		api.get("/api/olap/views?project=Climate&limit=100").path("items").forEach(views::add);
		assertTrue(views.size() > 2, "the sample's Views: " + views.size());
		String connection = views.get(0).path("connectionId").asText();
		boolean paged = false;
		for (JsonNode view : views) {
			long id = view.path("id").asLong();
			for (int offset : new int[] { 0, 3 }) {
				List<String> grid = same(view, connection, offset);
				paged |= offset > 0 && grid.stream().anyMatch(l -> l.contains(" | "));
			}
			sameUnsaved(view, api.get("/api/olap/views/" + id).path("layout"), connection);
		}
		assertTrue(paged, "a View with a second page");

		JsonNode view = views.get(0);
		refusals(api, view, connection);
		dashboard(api, connection);
		JsonNode countries = sameRanking(connection, 0);
		assertEquals("China", countries.path("ranked").path(0).path("element").asText()); // resource/samples/climate/questions.md, question 1
		assertEquals(12289, countries.path("ranked").path(0).path("value").asDouble(), 1);
		assertEquals(0.318, countries.path("ranked").path(0).path("share").asDouble(), 0.001);
		wrongRankings(connection);
		strangers(view.path("id").asLong(), connection);
		assertEquals(403, rest("/data/rank", ranking(connection, 0)).status());
		restricted(api, views, connection);
	}

	/** A viewer whose group sees Europe only: every API shows the same figures, none of them anything of another continent. */
	private void restricted(Api api, List<JsonNode> views, String connection) throws Exception {
		QuarkusTransaction.requiringNew().run(() -> {
			ColibriGroup group = new ColibriGroup();
			group.setName("Europeans");
			group.setActive(true);
			manager.persist(group);
		});
		api.send("PUT", "/api/olap/projects/" + views.get(0).path("projectId").asLong() + "/access", "application/json",
				"{\"viewerGroups\": [\"Europeans\"]}".getBytes(StandardCharsets.UTF_8));
		long dimension = api.get("/api/olap/dimensions?name=Country&connectionId=" + connection).path("items").get(0).path("id").asLong();
		api.post("/api/olap/dimension-access", Map.of("dimensionId", dimension, "name", "Europe only", "group", "Europeans", "filters",
				List.of(Map.of("value", "Europe", "accept", "accept", "operator", "equal", "mode", "nodesToBases"))));
		user = "tester";
		roles = new String[] { "etladmin", "viewadmin" };
		Map<String, Long> ids = elementIds(dimension);
		assertTrue(ids.containsKey("China") && ids.containsKey("Europe"), ids.toString());
		assertEquals(ids.size(), Set.copyOf(ids.values()).size());
		user = "european";
		roles = new String[] { "viewer" };
		groups = List.of("Europeans");
		Map<String, Long> visible = elementIds(dimension); // the ids of the database, not of the tree built for this user
		assertTrue(visible.containsKey("Europe") && !visible.containsKey("China"), visible.toString());
		visible.forEach((name, id) -> assertEquals(ids.get(name), id, name));
		key = key("spreadsheet european", "viewer", "Europeans");

		int shown = 0;
		for (JsonNode view : views) {
			shown += same(view, connection, 0).isEmpty() ? 0 : 1;
			same(view, connection, 3);
			sameUnsaved(view, api.get("/api/olap/views/" + view.path("id").asLong()).path("layout"), connection);
			String all = rest("/data/views/" + view.path("id").asLong(), Map.of()).text() + client("POST",
					"/databases/" + connection + "/views/" + view.path("id").asLong() + "/data", Map.of()).text()
					+ tool("run_view", Map.of("connection", connection, "view", view.path("id").asText(), "maxRows", 500)).text();
			for (String hidden : List.of("Asia", "Africa", "China")) {
				assertFalse(all.contains(hidden), view.path("name").asText() + " shows " + hidden + ": " + all);
			}
		}
		assertTrue(shown > 2, "Views with an answer: " + shown);

		// single cells: Europe has the same value for everyone, China is as unknown as a wrong name
		Map<String, Object> select = Map.of("Country", List.of("Europe"), "Year", List.of("2024"), "Source", List.of("Coal"));
		Answer europe = tool("query_cells", Map.of("connection", connection, "cube", "Emissions", "select", select));
		assertEquals(200, europe.status(), europe.text());
		assertTrue(europe.text().contains("974.95"), europe.text());
		Answer china = tool("query_cells", Map.of("connection", connection, "cube", "Emissions", "select",
				Map.of("Country", List.of("China"), "Year", List.of("2024"), "Source", List.of("Coal"))));
		assertEquals(0, china.status(), china.text());
		assertTrue(tool("find_elements", Map.of("connection", connection, "dimension", "Country", "text", "China")).text().startsWith("No element"));
		assertFalse(client("GET", "/databases/" + connection + "/dimensions/Country/elements", null).text().contains("China"));

		JsonNode countries = sameRanking(connection, 0);
		assertEquals("Europe", countries.path("parent").asText()); // the top of what this user sees
		assertFalse(countries.toString().contains("China"), countries.toString());
		Map<String, Object> world = new HashMap<>(ranking(connection, 1));
		world.put("parent", "Asia");
		assertEquals(400, rest("/data/rank", world).status());

		dashboardIsTheSame(api, connection);
	}

	private static Map<String, Object> ranking(String connection, int depth) {
		return Map.of("connectionId", Long.valueOf(connection), "cube", "Emissions", "dimension", "Country", "depth", depth, "limit", 5, "select",
				Map.of("Year", "2024"));
	}

	/** The countries by emissions through both APIs that rank: the same elements in the same order; the OLAP API's answer. */
	private JsonNode sameRanking(String connection, int depth) throws Exception {
		JsonNode rest = ok(rest("/data/rank", ranking(connection, depth)));
		Answer mcp = tool("rank_elements", Map.of("connection", connection, "cube", "Emissions", "dimension", "Country", "depth", depth, "top", 5, "select",
				Map.of("Year", "2024")));
		assertEquals(200, mcp.status(), mcp.text());
		List<List<String>> table = table(mcp.text());
		assertEquals(5, rest.path("ranked").size(), rest.toString());
		assertEquals(rest.path("ranked").size(), table.size() - 1, mcp.text());
		double last = Double.MAX_VALUE;
		for (int i = 0; i < rest.path("ranked").size(); i++) {
			JsonNode e = rest.path("ranked").get(i);
			assertTrue(table.get(i + 1).get(1).contains(e.path("element").asText()), mcp.text());
			assertEquals(e.path("value").asDouble(), Double.parseDouble(table.get(i + 1).get(3)), 0.01, mcp.text());
			assertTrue(e.path("value").asDouble() <= last, rest.toString());
			last = e.path("value").asDouble();
		}
		return rest;
	}

	private void wrongRankings(String connection) throws Exception {
		for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of("dimension", "Nowhere"), Map.of("parent", "Nowhere"), Map.of("depth", -1),
				Map.of("limit", 0), Map.of("select", Map.of("Yaer", "2024")), Map.of("measure", "CO2"))) {
			Map<String, Object> request = new HashMap<>(ranking(connection, 1));
			request.putAll(wrong);
			Answer answer = rest("/data/rank", request);
			assertEquals(400, answer.status(), wrong + ": " + answer.text());
		}
	}

	/** A KJUB viewer in none of the sample's groups: nothing is listed, and what is asked for by id is not there. */
	private void strangers(long view, String connection) throws Exception {
		user = "stranger"; // not the tester, who created the sample
		roles = new String[] { "viewer" };
		key = key("spreadsheet stranger", "viewer");
		assertEquals(403, rest("/data/views/" + view, Map.of()).status());
		assertEquals(404, client("POST", "/databases/" + connection + "/views/" + view + "/data", Map.of()).status());
		assertEquals(0, client("GET", "/databases", null).json().path("items").size());
		for (String name : List.of("run_view", "get_view")) {
			Answer answer = tool(name, Map.of("connection", connection, "view", String.valueOf(view)));
			assertEquals(0, answer.status(), answer.text());
			assertTrue(answer.text().contains("not found"), answer.text());
		}
		assertFalse(tool("list_cubes", Map.of()).text().contains("Climate"));
	}

	private static JsonNode ok(Answer answer) {
		assertEquals(200, answer.status(), answer.text());
		return answer.json();
	}

	/** The same request refused by all three, with the same reason. */
	private void refused(int status, String code, String reason, long view, String connection, Map<String, Object> options) throws Exception {
		Answer fromRest = rest("/data/views/" + view, options);
		Answer fromClient = client("POST", "/databases/" + connection + "/views/" + view + "/data", options);
		Map<String, Object> arguments = new HashMap<>(options);
		arguments.putAll(Map.of("connection", connection, "view", String.valueOf(view)));
		Answer fromMcp = tool("run_view", arguments);
		assertEquals(status, fromRest.status(), fromRest.text());
		assertEquals(status, fromClient.status(), fromClient.text());
		assertEquals(code, fromClient.json().path("code").asText());
		assertEquals(0, fromMcp.status(), fromMcp.text());
		for (String text : List.of(fromRest.json().path("error").asText(), fromClient.json().path("detail").asText(), fromMcp.text())) {
			assertTrue(text.contains(reason), text);
		}
	}

	private void refusals(Api api, JsonNode view, String connection) throws Exception {
		long id = view.path("id").asLong();
		refused(400, "view_failed", "Dimension Nowhere is not a filter dimension", id, connection, Map.of("filters", Map.of("Nowhere", "x")));
		assertEquals(400, rest("/data/views/" + id, Map.of("offset", -1)).status());
		assertEquals(400, client("POST", "/databases/" + connection + "/views/" + id + "/data", Map.of("offset", -1)).status());
		// a View that isn't there, with the closest name
		String wrong = view.path("name").asText().toUpperCase();
		Answer missing = client("POST", "/databases/" + connection + "/views/" + Api.encode(wrong) + "/data", Map.of());
		assertEquals(404, missing.status(), missing.text());
		assertEquals("view_not_found", missing.json().path("code").asText());
		assertTrue(missing.json().path("detail").asText().contains(view.path("name").asText()), missing.text());
		assertTrue(tool("run_view", Map.of("connection", connection, "view", wrong)).text().contains(view.path("name").asText()));

		// inactive: not listed, but it opens, as in KJUB
		active(id, false);
		assertEquals(200, rest("/data/views/" + id, Map.of("maxRows", 1)).status());
		assertEquals(200, client("POST", "/databases/" + connection + "/views/" + id + "/data", Map.of("max_rows", 1)).status());
		assertEquals(200, tool("run_view", Map.of("connection", connection, "view", String.valueOf(id))).status());
		assertFalse(tool("list_views", Map.of("connection", connection)).text().contains("(id " + id + ","));
		active(id, true);

		// a deactivated project: 409 everywhere, and its connections are not offered
		api.send("PUT", "/api/etl/projects/Climate", "application/json", "{\"active\": false}".getBytes(StandardCharsets.UTF_8));
		try {
			refused(409, "project_deactivated", "deactivated", id, connection, Map.of());
			assertFalse(client("GET", "/databases", null).text().contains("Climate/"));
			assertFalse(tool("list_cubes", Map.of()).text().contains("Climate/"));
		} finally {
			api.send("PUT", "/api/etl/projects/Climate", "application/json", "{\"active\": true}".getBytes(StandardCharsets.UTF_8));
		}
		assertTrue(client("GET", "/databases", null).text().contains("Climate/"));
	}

	private void active(long view, boolean active) {
		QuarkusTransaction.requiringNew().run(() -> manager.find(View.class, view).setActive(active));
	}

	private long dashboardIsTheSame(Api api, String connection) throws Exception {
		long id = api.get("/api/olap/dashboards?project=Climate").path("items").get(0).path("id").asLong();
		JsonNode fromRest = ok(rest("/data/dashboards/" + id, Map.of("rows", 5)));
		Answer fromMcp = tool("check_dashboard", Map.of("connection", connection, "dashboard", String.valueOf(id), "rows", 5));
		assertEquals(200, fromMcp.status(), fromMcp.text());
		assertTrue(fromRest.path("widgets").size() > 1);
		for (JsonNode widget : fromRest.path("widgets")) {
			assertTrue(widget.path("error").isMissingNode() || widget.path("error").isNull(), widget.toString());
			assertTrue(fromMcp.text().contains("widget id " + widget.path("widgetId").asLong() + ": " + widget.path("type").asText()), fromMcp.text());
			for (JsonNode chart : widget.path("charts")) {
				List<String> labels = new ArrayList<>();
				chart.path("labels").forEach(l -> labels.add(l.asText()));
				assertTrue(fromMcp.text().contains("): " + String.join(", ", labels)), fromMcp.text());
			}
		}
		return id;
	}

	private void dashboard(Api api, String connection) throws Exception {
		long id = dashboardIsTheSame(api, connection);
		// one registered read for the whole dashboard: its limit stops every widget, through both APIs
		String limit = System.getProperty(OlapReadRegistry.API_LIMIT);
		System.setProperty(OlapReadRegistry.API_LIMIT, "1ms");
		try {
			Answer stopped = rest("/data/dashboards/" + id, Map.of());
			assertEquals(503, stopped.status(), stopped.text());
			Answer tool = tool("check_dashboard", Map.of("connection", connection, "dashboard", String.valueOf(id)));
			assertEquals(0, tool.status(), tool.text());
			assertTrue(tool.text().contains("OLAP read stopped"), tool.text());
		} finally {
			if (limit == null) {
				System.clearProperty(OlapReadRegistry.API_LIMIT);
			} else {
				System.setProperty(OlapReadRegistry.API_LIMIT, limit);
			}
		}
		assertTrue(OlapReadRegistry.getInstance().running().isEmpty());
	}

	private String text(String path) throws IOException, InterruptedException {
		HttpResponse<String> r = send("GET", path, TestInstallation.token(user, groups, roles), null);
		assertEquals(200, r.statusCode(), path + ": " + r.body());
		return r.body();
	}

	private int status(String method, String path, Object body) throws IOException, InterruptedException {
		return send(method, path, TestInstallation.token(user, groups, roles), body).statusCode();
	}

	private JsonNode etl(String method, String path, Object body) throws IOException, InterruptedException {
		HttpResponse<String> r = send(method, "/api/etl" + path, TestInstallation.token(user, groups, roles), body);
		assertTrue(r.statusCode() < 300, () -> path + ": " + r.statusCode() + " " + r.body());
		return JSON.readTree(r.body());
	}

	private static String said(Answer tool) {
		assertEquals(200, tool.status(), tool.text());
		return tool.text();
	}

	/** Reads without a View, the help and the guide: the OLAP API's answers and the KJUB tools'. */
	@Test
	void cubesAreReadTheSameWithoutAView() throws Exception {
		Api api = new Api(root);
		api.sample("climate", "Climate");
		connect("kjub");
		String connection = null;
		for (JsonNode c : api.get("/api/olap/connections?limit=500").path("items")) {
			connection = "Climate".equals(c.path("projectName").asText()) ? c.path("id").asText() : connection;
		}
		Map<String, Object> select = Map.of("Country", List.of("China", "World"), "Year", List.of("2024"), "Source", List.of("Coal"));
		JsonNode values = ok(rest("/data/values", Map.of("connectionId", Long.valueOf(connection), "cube", "Emissions", "select", select)));
		List<List<String>> table = table(said(tool("query_cells", Map.of("connection", connection, "cube", "Emissions", "select", select))));
		assertEquals(2, values.path("cells").size(), values.toString());
		assertEquals(3, table.size());
		int country = 0;
		while (!"Country".equals(values.path("dimensions").path(country).asText())) {
			country++;
		}
		assertEquals("World", values.path("cells").path(1).path("elements").path(country).asText());
		assertEquals(15805, Math.round(values.path("cells").path(1).path("value").asDouble()));
		assertEquals(15805, Math.round(Double.parseDouble(table.get(2).get(table.get(2).size() - 1))));
		for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of("Nowhere", List.of("x")), Map.of("Country", List.of("Atlantis"), "Year", List.of("2024")))) {
			assertEquals(wrong.containsKey("Nowhere") ? 400 : 404, rest("/data/values", Map.of("connectionId", Long.valueOf(connection), "cube", "Emissions", "select", wrong)).status(), wrong.toString());
			assertEquals(0, tool("query_cells", Map.of("connection", connection, "cube", "Emissions", "select", wrong)).status(), wrong.toString());
		}

		long dimension = 0;
		for (JsonNode d : api.get("/api/olap/dimensions?limit=500").path("items")) {
			dimension = "Country".equals(d.path("name").asText()) ? d.path("id").asLong() : dimension;
		}
		JsonNode found = JSON.readTree(text("/api/olap/dimensions/" + dimension + "/search?text=united&limit=2"));
		assertTrue(found.path("total").asInt() > 2, found.toString());
		assertEquals(2, found.path("elements").size());
		String finds = said(tool("find_elements", Map.of("connection", connection, "dimension", "Country", "text", "united", "limit", 2)));
		found.path("elements").forEach(e -> assertTrue(finds.contains("- " + e.path("element").asText()), finds));
		assertTrue(finds.contains((found.path("total").asInt() - 2) + " more"), finds);
		assertEquals(400, status("GET", "/api/olap/dimensions/" + dimension + "/search?text=", null));

		// attributes: the other sample has some
		api.sample("hummingsun", "Hummingsun");
		JsonNode product = api.get("/api/olap/dimensions?project=Hummingsun&connection=olap&name=Product").path("items").path(0);
		String attributePath = "/dimensions/" + product.path("id").asLong() + "/attribute-values";
		String other = product.path("connectionId").asText();
		JsonNode attributes = ok(rest(attributePath, Map.of("limit", 5)));
		List<List<String>> read = table(said(tool("read_attributes", Map.of("connection", other, "dimension", "Product", "limit", 5))));
		assertEquals(5, attributes.path("elements").size(), attributes.toString());
		assertTrue(attributes.path("total").asInt() > 5 && attributes.path("columns").size() > 1, attributes.toString());
		for (int i = 0; i < 5; i++) {
			JsonNode element = attributes.path("elements").path(i);
			List<String> row = new ArrayList<>(List.of(element.path("element").asText()));
			element.path("values").forEach(v -> row.add(v.asText().trim()));
			assertEquals(row, read.get(i + 1));
		}
		JsonNode chosen = ok(rest(attributePath, Map.of("elements", List.of(read.get(1).get(0), "Atlantis"))));
		assertEquals("Atlantis", chosen.path("missing").path(0).asText(), chosen.toString());
		assertEquals(1, chosen.path("elements").size());
		assertEquals(400, rest(attributePath, Map.of("attributes", List.of("Nowhere"))).status());

		String cube = "/api/olap/connections/" + connection + "/cubes/";
		String description = text(cube + "Emissions/description");
		assertTrue(description.contains("Country"), description);
		assertTrue(said(tool("describe_cube", Map.of("connection", connection, "cube", "Emissions"))).startsWith(description));
		assertEquals(404, status("GET", cube + "Nowhere/description", null));
		JsonNode guides = JSON.readTree(text("/api/olap/connections/" + connection + "/guides"));
		String guide = said(tool("read_guide", Map.of("connection", connection)));
		guides.forEach(g -> assertTrue(guide.contains(g.path("guide").asText()), guide));

		assertEquals(text("/api/olap/help/view").trim(), said(tool("read_help", Map.of("page", "view"))).trim());
		assertTrue(said(tool("read_help", Map.of())).startsWith(text("/api/olap/help")));
		assertEquals(404, status("GET", "/api/olap/help/nowhere", null));

		user = "stranger";
		roles = new String[] { "viewer" };
		assertEquals(403, rest("/data/values", Map.of("connectionId", Long.valueOf(connection), "cube", "Emissions", "select", select)).status());
		assertEquals(403, rest(attributePath, Map.of()).status());
		assertEquals(403, status("GET", "/api/olap/dimensions/" + dimension + "/search?text=united", null));
		assertEquals(403, status("GET", cube + "Emissions/description", null));
		assertEquals(403, status("GET", "/api/olap/connections/" + connection + "/guides", null));
	}

	/** Name and id of the dimension's elements for this user: the query's, which browsing and searching must agree with. */
	private Map<String, Long> elementIds(long dimension) throws Exception {
		Map<String, Long> ids = new HashMap<>();
		ok(rest("/dimensions/" + dimension + "/query", Map.of("format", "flat"))).path("elements")
				.forEach(e -> ids.put(e.path("name").asText(), e.path("id").asLong()));
		JsonNode browsed = JSON.readTree(text("/api/olap/dimensions/" + dimension + "/elements?depth=2&limit=500"));
		JsonNode found = JSON.readTree(text("/api/olap/dimensions/" + dimension + "/search?text=e&limit=500")).path("elements");
		assertTrue(browsed.size() > 0 && found.size() > 0, browsed + " " + found);
		for (JsonNode e : browsed) {
			assertEquals(ids.get(e.path("name").asText()), e.path("id").asLong(), e.toString());
			e.path("children").forEach(c -> assertEquals(ids.get(c.path("name").asText()), c.path("id").asLong(), c.toString()));
		}
		found.forEach(e -> assertEquals(ids.get(e.path("element").asText()), e.has("id") ? e.path("id").asLong() : null, e.toString()));
		return ids;
	}

	/** Checks, profiles, logs and the reference: the ETL API's report is the ETL tool's answer. */
	@Test
	void anEtlProjectIsCheckedTheSame() throws Exception {
		Api api = new Api(root);
		String project = "Checked";
		api.project(project);
		connect("etl");
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>CheckedTest</database></connection>");
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>checked-test</database><mode>Embedded</mode></connection>");
		for (String[] d : new String[][] { { "Item", "A", "B" }, { "Month", "Jan", "Feb" } }) {
			api.component(project, Api.table(d[0] + "s", "type|element", "N|" + d[1], "N|" + d[2]));
			api.component(project, "<transform name=\"" + d[0] + "Tree\" type=\"TreeNC\"><sources><source nameref=\"" + d[0] + "s\" /></sources><target>"
					+ "<type><input nameref=\"type\" /></type><element><input nameref=\"element\" /></element></target></transform>");
			api.component(project, "<load name=\"" + d[0] + "\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"" + d[0] + "Tree\" /><dimension name=\"" + d[0]
					+ "\"><elements mode=\"update\" /><consolidations mode=\"update\" /><attributes mode=\"inactive\" /></dimension></load>");
		}
		api.component(project, Api.table("Facts", "Item|Month|Value", "A|Jan|4", "A|Jan|6", "B|Jan|1", "X|Feb|2.5"));
		String cube = "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Sales\" /></load>";
		api.component(project, cube);
		String of = "/projects/" + project;

		// the profile
		JsonNode profile = etl("POST", of + "/extracts/Facts/profile", null);
		assertEquals(4, profile.path("rows").asInt(), profile.toString());
		assertTrue(profile.path("complete").asBoolean());
		assertEquals(3, profile.path("columns").path(0).path("distinct").asInt());
		assertEquals(2, profile.path("columns").path(0).path("values").path("A").asInt());
		assertEquals("Item", profile.path("columns").path(0).path("name").asText());
		assertEquals(13.5, profile.path("columns").path(2).path("sum").asDouble());
		assertEquals(profile.path("report").asText(), said(tool("profile_data", Map.of("project", project, "scope", "extracts", "name", "Facts"))));
		assertFalse(etl("POST", of + "/extracts/Facts/profile", Map.of("maxRows", 2)).path("complete").asBoolean());
		assertEquals(5, etl("POST", of + "/adhoc/profile", Map.of("connection", "db", "query", "select x from system_range(1, 5)")).path("rows").asInt());
		assertEquals(400, status("POST", "/api/etl" + of + "/adhoc/profile", Map.of()));

		// the load before its database exists, then with an unknown element
		assertFalse(etl("POST", of + "/loads/Sales/check", null).path("ok").asBoolean());
		assertFalse(etl("GET", of + "/olap", null).path(0).path("exists").asBoolean());
		api.run(project, "loads", "Item");
		api.run(project, "loads", "Month");
		JsonNode check = etl("POST", of + "/loads/Sales/check", null);
		assertFalse(check.path("ok").asBoolean(), check.toString());
		assertTrue(check.path("complete").asBoolean());
		assertEquals(3, check.path("cells").asInt());
		assertEquals("X", check.path("columns").path(0).path("unknown").path("examples").path(0).asText());
		assertEquals(check.path("report").asText(), said(tool("check_cube_load", Map.of("project", project, "name", "Sales"))));
		JsonNode good = etl("POST", of + "/adhoc/check", Map.of("xml", cube, "sourceXml", Api.table("Other", "Item|Month|Value", "A|Jan|4")));
		assertTrue(good.path("ok").asBoolean(), good.toString());
		assertEquals(400, status("POST", "/api/etl" + of + "/loads/Item/check", Map.of()));

		// jobs, their steps
		api.component(project, "<job name=\"default\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Sales\" /></executions></job>");
		JsonNode job = etl("GET", of + "/jobs/default/check", null);
		assertEquals(job.path("report").asText(), said(tool("check_job", Map.of("project", project))));
		assertEquals(404, status("GET", "/api/etl" + of + "/jobs/nowhere/check", null));
		int version = etl("GET", of + "/jobs/default", null).path("version").asInt();
		etl("PATCH", of + "/jobs/default/steps", Map.of("add", List.of("load Item", "load Month"), "after", "start", "version", version));
		String xml = etl("GET", of + "/jobs/default", null).path("xml").asText();
		assertTrue(xml.indexOf("Item") < xml.indexOf("Month") && xml.indexOf("Month") < xml.indexOf("Sales"), xml);
		assertEquals(409, status("PATCH", "/api/etl" + of + "/jobs/default/steps", Map.of("remove", List.of("load Item"), "version", version)));
		assertEquals(400, status("PATCH", "/api/etl" + of + "/jobs/default/steps", Map.of("remove", List.of("load Nowhere"))));
		assertTrue(etl("GET", of + "/jobs/default/check", null).path("ok").asBoolean());

		// a run: its progress and its log
		long id = etl("POST", "/executions", Map.of("project", project, "scope", "jobs", "name", "default", "wait", true, "timeout", 170)).path("id").asLong();
		JsonNode progress = etl("GET", "/executions/" + id + "/progress", null);
		assertEquals(3, progress.path("loadsPlanned").asInt(), progress.toString());
		assertEquals(3, progress.path("loadsDone").asInt(), progress.toString());
		assertEquals(progress.path("report").asText(), said(tool("watch_execution", Map.of("id", id))));
		JsonNode analysis = etl("GET", "/executions/" + id + "/analysis?level=INFO", null);
		assertTrue(analysis.path("groups").size() > 0, analysis.toString());
		assertEquals(analysis.path("report").asText(), said(tool("analyze_log", Map.of("id", id, "level", "INFO"))));
		int all = etl("GET", "/executions/" + id + "/log", null).path("total").asInt();
		int sales = etl("GET", "/executions/" + id + "/log?component=LOADS.sales", null).path("total").asInt();
		assertTrue(sales > 0 && sales < all, sales + " of " + all);
		assertEquals(0, etl("GET", "/executions/" + id + "/log?text=no%20such%20text", null).path("total").asInt());

		// what the project reaches
		JsonNode olap = etl("GET", of + "/olap", null).path(0);
		assertEquals("Sales", olap.path("cubes").path(0).path("name").asText(), olap.toString());
		assertEquals(2, olap.path("dimensions").size());
		assertTrue(said(tool("describe_olap", Map.of("project", project))).contains("- Sales: Item, Month"));
		JsonNode selectors = etl("GET", of + "/connections/db/selectors", null).path("selectors");
		assertTrue(selectors.size() > 0);
		String connection = said(tool("describe_connection", Map.of("project", project, "connection", "db")));
		selectors.fieldNames().forEachRemaining(n -> assertTrue(connection.contains(n), connection));

		// the reference
		assertEquals(text("/api/etl/reference/loads?section=Cube").trim(), said(tool("read_reference", Map.of("page", "loads", "section", "Cube"))).trim());
		assertEquals(text("/api/etl/reference").trim(), said(tool("read_reference", Map.of())).trim());
		assertEquals(404, status("GET", "/api/etl/reference/nowhere", null));
		assertTrue(etl("GET", "/component-types?scope=loads&name=Cube", null).toString().contains("\"outline\""));

		// who may not see the project, and who may only view it
		user = "stranger";
		roles = new String[] { "etluser" };
		for (String path : List.of("/extracts/Facts/profile", "/loads/Sales/check")) {
			assertEquals(403, status("POST", "/api/etl" + of + path, Map.of()), path);
		}
		for (String path : List.of("/jobs/default/check", "/olap", "/connections/db/selectors")) {
			assertEquals(403, status("GET", "/api/etl" + of + path, null), path);
		}
		for (String path : List.of("/progress", "/analysis")) {
			assertEquals(403, status("GET", "/api/etl/executions/" + id + path, null), path);
		}
		user = "tester";
		assertEquals(200, status("POST", "/api/etl" + of + "/loads/Sales/check", Map.of()));
		for (Map<String, Object> only : List.<Map<String, Object>>of(Map.of("variables", Map.of("x", "1")), Map.of("sourceXml", Api.table("Other", "Item|Month|Value", "A|Jan|4")))) {
			assertEquals(403, status("POST", "/api/etl" + of + "/loads/Sales/check", only), only.toString());
		}
		assertEquals(403, status("POST", "/api/etl" + of + "/adhoc/profile", Map.of("connection", "db", "query", "select 1")));
		assertEquals(403, status("PATCH", "/api/etl" + of + "/jobs/default/steps", Map.of("remove", List.of("load Item"))));
	}

	private static String changeId(String answer) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("Change id (\\w+):").matcher(answer);
		assertTrue(m.find(), answer);
		return m.group(1);
	}

	/** What an AI client changed is listed and taken back through REST, newest first, only by its user, and repeated. */
	@Test
	void changesOfAnAiClientAreUndoneThroughRest() throws Exception {
		Api api = new Api(root);
		String project = "Undone";
		api.project(project);
		String one = Api.table("Rows", "a", "1");
		String path = "/projects/" + project + "/extracts/Rows";
		connect("etl");
		String created = changeId(said(tool("save_component", Map.of("project", project, "scope", "extracts", "name", "Rows", "xml", one))));
		int version = etl("GET", path, null).path("version").asInt();
		String replaced = changeId(said(tool("save_component",
				Map.of("project", project, "scope", "extracts", "name", "Rows", "xml", Api.table("Rows", "a", "2"), "version", version))));
		JsonNode changes = etl("GET", "/changes", null);
		assertEquals(replaced, changes.path(0).path("id").asText(), changes.toString());
		assertTrue(changes.path(0).path("possible").asBoolean());
		assertEquals("MCP", changes.path(0).path("source").asText());
		assertEquals(created, changes.path(1).path("id").asText());
		assertFalse(changes.path(1).path("possible").asBoolean(true));
		assertTrue(etl("GET", "/changes/" + replaced + "/comparison", null).path(0).path("xmlDiff").asText().contains("+"), "the changed lines");
		assertEquals(409, status("POST", "/api/etl/changes/" + created + "/undo", null)); // not the newest
		user = "stranger";
		assertEquals(0, etl("GET", "/changes", null).size());
		assertEquals(404, status("POST", "/api/etl/changes/" + replaced + "/undo", null));
		user = "tester";
		roles = new String[] { "etluser", "viewer" };
		assertEquals(403, status("POST", "/api/etl/changes/" + replaced + "/undo", null));
		assertEquals(403, status("GET", "/api/etl/changes", null));
		assertEquals(403, status("GET", "/api/olap/changes", null));
		roles = new String[] { "etladmin", "viewadmin" };
		JsonNode undone = etl("POST", "/changes/" + replaced + "/undo", null);
		assertEquals(created, undone.path("next").asText(), undone.toString());
		assertTrue(undone.path("report").asText().startsWith("Restored"), undone.toString());
		assertTrue(etl("GET", path, null).path("xml").asText().contains("<value>1</value>"));
		assertEquals(404, status("POST", "/api/etl/changes/" + replaced + "/undo", null)); // done already
		assertTrue(etl("GET", "/changes", null).path(0).path("undone").asBoolean());
		// repeated, and taken back once more
		assertTrue(etl("POST", "/changes/" + replaced + "/redo", null).path("report").asText().startsWith("Repeated"));
		assertTrue(etl("GET", path, null).path("xml").asText().contains("<value>2</value>"));
		assertEquals(409, status("POST", "/api/etl/changes/" + replaced + "/redo", null));
		etl("POST", "/changes/" + replaced + "/undo", null);
		// a later change through REST is recorded too, and goes first
		api.component(project, Api.table("Rows", "a", "3"));
		assertEquals(409, status("POST", "/api/etl/changes/" + created + "/undo", null));
		assertEquals(409, status("POST", "/api/etl/changes/" + replaced + "/redo", null));
		JsonNode rest = etl("GET", "/changes?source=REST", null);
		assertEquals("changed", rest.path(0).path("action").asText(), rest.toString());
		// a created one goes
		String second = changeId(said(tool("save_component", Map.of("project", project, "scope", "extracts", "name", "Second", "xml", Api.table("Second", "a", "1")))));
		assertTrue(etl("POST", "/changes/" + second + "/undo", null).path("next").isMissingNode());
		assertEquals(404, status("GET", "/api/etl/projects/" + project + "/extracts/Second", null));

		// KJUB: a View, and a dashboard
		api.sample("climate", "Climate");
		connect("kjub");
		JsonNode view = api.get("/api/olap/views?project=Climate&limit=100").path("items").path(0);
		String connection = view.path("connectionId").asText();
		JsonNode layout = api.get("/api/olap/views/" + view.path("id").asLong()).path("layout");
		String saved = changeId(said(tool("save_view", Map.of("connection", connection, "cube", view.path("cube").asText(), "name", "Undo me", "layout", layout))));
		String dashboard = changeId(said(tool("save_dashboard", Map.of("connection", connection, "name", "Undo me too"))));
		JsonNode kjub = JSON.readTree(text("/api/olap/changes"));
		assertEquals(List.of(dashboard, saved), List.of(kjub.path(0).path("id").asText(), kjub.path(1).path("id").asText()), kjub.toString());
		for (String change : List.of(dashboard, saved)) {
			JsonNode answer = ok(rest("/changes/" + change + "/undo", Map.of()));
			assertTrue(answer.path("report").asText().startsWith("Deleted"), answer.toString());
		}
		for (JsonNode change : JSON.readTree(text("/api/olap/changes?source=mcp"))) {
			assertTrue(change.path("undone").asBoolean(), change.toString());
		}
		assertFalse(text("/api/olap/views?project=Climate&limit=100").contains("Undo me"));
		assertFalse(text("/api/olap/dashboards?project=Climate&limit=100").contains("Undo me too"));
		// both ways read the same list: the tool finds nothing left to take back
		assertEquals(0, tool("undo_change", Map.of("change", Long.valueOf(saved))).status());
	}
}
