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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The running application's REST APIs, called as an administrator of both scopes. */
class Api {

	private static final Path SAMPLES = Path.of("../resource/samples");
	private static final ObjectMapper JSON = new ObjectMapper();

	private final String root;
	private final HttpClient client = HttpClient.newHttpClient();

	private final String[] roles;
	private String user = "tester";

	Api(URL root) {
		this(root, "etladmin", "viewadmin");
	}

	/** Calls with a token of these roles. */
	Api(URL root, String... roles) {
		this.root = root.toString().replaceFirst("/$", "");
		this.roles = roles;
	}

	/** The same calls as another user. */
	Api as(String name) {
		user = name;
		return this;
	}

	static String encode(String name) {
		return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
	}

	byte[] send(String method, String path, String type, byte[] body) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + path)).timeout(Duration.ofMinutes(3))
				.header("Authorization", "Bearer " + TestInstallation.token(user, roles)).header("Content-Type", type)
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body)).build();
		HttpResponse<byte[]> answer = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
		assertTrue(answer.statusCode() < 300, () -> method + " " + path + ": " + answer.statusCode() + " " + new String(answer.body(), StandardCharsets.UTF_8));
		return answer.body();
	}

	/** The status of a call that may be refused. */
	int status(String method, String path, String type, byte[] body) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(root + path)).timeout(Duration.ofMinutes(3))
				.header("Authorization", "Bearer " + TestInstallation.token(user, roles)).header("Content-Type", type)
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body)).build();
		return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	JsonNode get(String path) throws IOException, InterruptedException {
		return JSON.readTree(send("GET", path, "application/json", null));
	}

	JsonNode post(String path, Object body) throws IOException, InterruptedException {
		return JSON.readTree(send("POST", path, "application/json", JSON.writeValueAsBytes(body)));
	}

	void project(String name) throws IOException, InterruptedException {
		post("/api/etl/projects", Map.of("name", name));
	}

	void file(String path, String content) throws IOException, InterruptedException {
		send("PUT", "/api/etl/files/" + path, "application/octet-stream", content.getBytes(StandardCharsets.UTF_8));
	}

	String file(String path) throws IOException, InterruptedException {
		return new String(send("GET", "/api/etl/files/" + path, "application/octet-stream", null), StandardCharsets.UTF_8);
	}

	/** Saves a component, its scope and name read from the XML's root. */
	void component(String project, String xml) throws IOException, InterruptedException {
		String scope = xml.substring(1, xml.indexOf(' ')) + "s";
		String name = xml.replaceFirst("(?s)^<\\w+ name=\"([^\"]*)\".*", "$1");
		send("PUT", "/api/etl/projects/" + encode(project) + "/" + scope + "/" + encode(name), "application/xml", xml.getBytes(StandardCharsets.UTF_8));
	}

	/** An extract of constant rows; the first one holds the columns' names, values are separated by "|". */
	static String table(String name, String... rows) {
		StringBuilder xml = new StringBuilder("<extract name=\"" + name + "\" type=\"ConstantTable\"><data>");
		for (int i = 0; i < rows.length; i++) {
			xml.append(i == 0 ? "<header>" : "<row>");
			for (String value : rows[i].split("\\|", -1)) {
				xml.append("<value>").append(value).append("</value>");
			}
			xml.append(i == 0 ? "</header>" : "</row>");
		}
		return xml.append("</data></extract>").toString();
	}

	/** Runs a component to its end; it must end without errors. */
	JsonNode run(String project, String scope, String name) throws IOException, InterruptedException {
		JsonNode e = post("/api/etl/executions", Map.of("project", project, "scope", scope, "name", name, "wait", true, "timeout", 170));
		assertTrue(e.path("finished").asBoolean(), e.toString());
		assertEquals(0, e.path("errors").asInt(), () -> project + "." + scope + "." + name + ": " + e);
		assertTrue(e.path("status").asText().startsWith("Completed"), e.toString());
		return e;
	}

	/** Runs a component that is expected to fail; its log. */
	String fail(String project, String scope, String name) throws IOException, InterruptedException {
		JsonNode e = post("/api/etl/executions", Map.of("project", project, "scope", scope, "name", name, "wait", true, "timeout", 170));
		assertTrue(e.path("finished").asBoolean(), e.toString());
		assertTrue(e.path("errors").asInt() > 0, () -> project + "." + scope + "." + name + " did not fail: " + e);
		assertEquals("Failed", e.path("status").asText(), e::toString);
		return get("/api/etl/executions/" + e.path("id").asLong() + "/log?level=WARN").toString();
	}

	/** The rows of an extract or transform, each as its values joined with "|". */
	List<String> rows(String project, String scope, String name) throws IOException, InterruptedException {
		JsonNode answer = post("/api/etl/projects/" + encode(project) + "/" + scope + "/" + encode(name) + "/data", Map.of("format", "json", "lines", 1000));
		List<String> rows = new ArrayList<>();
		for (JsonNode row : answer.path("rows")) {
			List<String> values = new ArrayList<>();
			row.forEach(v -> values.add(v.isNull() ? "" : v.asText()));
			rows.add(String.join("|", values));
		}
		return rows;
	}

	/** Loads one of the sample projects and runs it. */
	void sample(String folder, String project) throws IOException, InterruptedException {
		try (Stream<Path> files = Files.list(SAMPLES.resolve(folder).resolve("files"))) {
			for (Path f : files.toList()) {
				send("PUT", "/api/etl/files/samples/" + folder + "/" + f.getFileName(), "application/octet-stream", Files.readAllBytes(f));
			}
		}
		send("PUT", "/api/etl/projects/" + project + "/backup", "application/octet-stream", zip(Files.readString(SAMPLES.resolve(folder).resolve(folder + ".xml"))));
		run(project, "jobs", "default");
	}

	static String unzip(byte[] file) throws IOException {
		try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(file))) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	static byte[] zip(String xml) throws IOException {
		ByteArrayOutputStream zipped = new ByteArrayOutputStream();
		try (GZIPOutputStream out = new GZIPOutputStream(zipped)) {
			out.write(xml.getBytes(StandardCharsets.UTF_8));
		}
		return zipped.toByteArray();
	}
}
