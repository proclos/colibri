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

package com.proclos.etlcomponents.job;

import com.proclos.etl.core.util.Errors;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.util.Tuple;

import io.opentelemetry.context.Context;

public class RemoteHandler {

	public static class RemoteSession {
		private final String apiBaseUrl;
		private String bearerToken;

		private RemoteSession(String apiBaseUrl) {
			this.apiBaseUrl = apiBaseUrl;
		}
	}

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String BACKUPS = "application/gzip, application/zip, application/json"; // the ETL and PAD backups are gzip, the OLAP ones zip

	private final ExecutionState state;

	private void fail(Logger log, String reason, Throwable cause) {
		if (state != null) {
			state.fail(log, reason, cause);
		} else {
			log.error(reason, cause);
		}
	}

	private CompletableFuture<JsonNode> watchExecution(RemoteSession session, Long executionId, ExecutionState state) {
		CompletableFuture<JsonNode> future = new CompletableFuture<>();
		ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
		long[] lastMessage = { 0L };
		// Captured on the caller's thread, inside the current execution's span/
		// baggage (set up by ExecutionController.startSpan()) -- the polling task
		// below runs on this method's own dedicated scheduler thread, which has no
		// OTel context of its own. Without wrapping, every log.info/log.error call
		// here (mirroring the remote job's own log lines locally) carries no
		// EXECUTION_ID/LOCATOR baggage, and ExecutionLogRecordExporter silently
		// drops any log record with no EXECUTION_ID attribute -- so this remote
		// job's execution was never actually logged, same idiom as
		// ExecutionController.add()'s Context.current().wrap(execution).
		Context context = Context.current();

		ScheduledFuture<?> scheduledFuture = scheduler.scheduleWithFixedDelay(context.wrap(() -> {
			if (future.isDone()) {
				return;
			}
			try {
				if (!state.isExecutable()) {
					future.complete(null);
					return;
				}
				JsonNode d = getExecution(session, executionId);
				mirrorLog(session, executionId, lastMessage); // after the state: of a finished run it is complete
				if (d.path("finished").asBoolean(false)) {
					if (d.path("errors").asInt(0) > 0) {
						fail(log, "Remote execution: " + d.path("firstError").asText("ended with errors"), null);
					} else if (!d.path("status").asText().startsWith("Completed")) { // stopped there, for example
						fail(log, "Remote execution ended without completing: " + d.path("status").asText(), null);
					}
					future.complete(d);
				}
			} catch (Exception e) {
				fail(log, "Error getting execution update: " + Errors.describe(e), Errors.internal(e));
				future.completeExceptionally(e);
			}
		}), 1, 5, TimeUnit.SECONDS);

		future.whenComplete((d, ex) -> {
			scheduledFuture.cancel(false);
			scheduler.shutdown();
		});

		return future;
	}

	private Logger log;
	private RemoteConfig config;
	private final HttpClient httpClient;

	/** @param state of the run this works for: an error here fails it; null outside a run */
	public RemoteHandler(RemoteConfig config, Logger log, ExecutionState state) {
		this.state = state;
		this.log = log;
		this.config = config;
		// ssl=trust: this client accepts the server's certificate unchecked (and the OIDC server's)
		SSLModes ssl = config.getSslMode() == null ? SSLModes.verify : config.getSslMode();
		this.httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).sslContext(SSLUtil.context(ssl)).build();
	}

	public RemoteSession init() throws ComponentRuntimeException {
		String user = config.getUsername();
		String password = config.getPassword();
		String host = config.getHost();
		String port = config.getPort();
		if (user == null || password == null) {
			throw new ComponentRuntimeException("You must specify username (-U) and password (-P) to authenticate.");
		}

		String server = sanitizeBaseUrl(host, port);
		String apiBase = server + "/api"; // paths name their API: /etl, /olap, /pad
		RemoteSession session = new RemoteSession(apiBase);

		try {
			session.bearerToken = obtainBearerToken();
		} catch (Exception e) {
			fail(log, "Failed to connect to Cube Report Server at " + server + ": " + Errors.describe(e), e);
			throw new ComponentRuntimeException(e);
		}
		return session;
	}

	private ObjectNode getVariables(Properties c) {
		ObjectNode variables = MAPPER.createObjectNode();
		if (c != null) {
			for (Object key : c.keySet()) {
				variables.put(key.toString(), c.getProperty(key.toString()));
			}
		}
		return variables;
	}

	public void execute(Locator locator, ExecutionState state, RemoteSession session, Properties context) throws ComponentRuntimeException {
		log.info("Execution of " + locator.toString() + " started. Please wait...");
		Long id;
		try {
			id = startExecution(session, locator.toString(), context);
		} catch (ComponentRuntimeException e) {
			fail(log, "Failed to start the remote execution: " + Errors.describe(e), null);
			return;
		}
		try {
			watchExecution(session, id, state).join();
		} catch (CompletionException e) {
			// error already logged in watchExecution
		}
	}

	public byte[] backup(RemoteSession session, String projectName) throws ComponentRuntimeException {
		byte[] zipData = sendForBytes(session, "GET", "/etl/projects/" + encodePath(projectName) + "/backup", null, null);
		log.info("Backup " + projectName + " successful.");
		return zipData;
	}

	public void restore(RemoteSession session, String projectName, byte[] zipData, String schedules) throws ComponentRuntimeException {
		try {
			// 200: an existing project replaced, 201: created
			HttpResponse<byte[]> response = exchange(session, "PUT", "/etl/projects/" + encodePath(projectName) + "/backup?schedules=" + schedules, zipData,
					"application/gzip", BACKUPS, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() == HttpURLConnection.HTTP_OK) {
				log.info("Updated project " + projectName);
			} else {
				log.info("Created new project " + projectName);
			}
			JsonNode answer = response.body() != null && response.body().length > 0 ? MAPPER.readTree(response.body()) : null;
			for (JsonNode clearance : answer != null ? answer.path("pendingClearances") : MAPPER.createArrayNode()) {
				log.info("Project " + projectName + " there, job " + clearance.asText() + "; manual there until cleared");
			}
		} catch (Exception e) {
			fail(log, "Failed to restore project " + projectName + ": " + Errors.describe(e), Errors.internal(e));
		}
	}

	public Tuple<InputStream, String> backupDB(RemoteSession session, String database) throws ComponentRuntimeException {
		InputStream data = sendForInputStream(session, "GET", "/olap/databases/" + encodePath(database) + "/backup");
		return new Tuple<InputStream, String>(data, null);
	}

	public void finalizeBackupDB(RemoteSession session, String filename) {
		// no-op: REST stream backup endpoint does not create a remote temp file contract
	}

	public void restoreDB(RemoteSession session, String filename, Locator locator) throws ComponentRuntimeException {
		try (InputStream in = new FileInputStream(filename)) {
			sendForBytes(session, "PUT", olapBackupPath(session, locator), in.readAllBytes(), "application/zip");
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
		log.info("Restore DB " + locator.getName() + " successful");
	}

	public byte[] backupUsers(RemoteSession session, String group) throws ComponentRuntimeException {
		String groupQuery = group == null ? "" : encode(group);
		byte[] zipData = sendForBytes(session, "GET", "/etl/backups/users?group=" + groupQuery, null, null);
		log.info("Backup successful.");
		return zipData;
	}

	public void restoreUsers(RemoteSession session, byte[] zipData) throws ComponentRuntimeException {
		try {
			sendForBytes(session, "PUT", "/etl/backups/users", zipData, "application/gzip");
			log.info("Updated users.");
		} catch (Exception e) {
			fail(log, "Failed to restore users: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public byte[] backupPortal(RemoteSession session, List<String> contentFilter) throws ComponentRuntimeException {
		ObjectNode body = MAPPER.createObjectNode();
		ArrayNode groups = MAPPER.createArrayNode();
		if (contentFilter != null) {
			for (String entry : contentFilter) {
				groups.add(entry);
			}
		}
		body.set("group", groups);
		StringBuilder query = new StringBuilder();
		for (JsonNode group : groups) {
			query.append(query.length() == 0 ? "?" : "&").append("groups=").append(encode(group.asText()));
		}
		byte[] zipData = sendForBytes(session, "GET", "/pad/backup" + query, null, null);
		log.info("Backup successful.");
		return zipData;
	}

	public void restorePortal(RemoteSession session, byte[] zipData) throws ComponentRuntimeException {
		try {
			sendForBytes(session, "PUT", "/pad/backup?removeOutdated=false", zipData, "application/gzip");
			log.info("Updated portal.");
		} catch (Exception e) {
			fail(log, "Failed to restore portal config: " + Errors.describe(e), Errors.internal(e));
		}
	}

	/** Creates the execution on the remote side and starts it; its id. */
	private Long startExecution(RemoteSession session, String locator, Properties context) throws ComponentRuntimeException {
		ObjectNode req = MAPPER.createObjectNode();
		req.put("locator", locator);
		req.set("variables", getVariables(context));
		String response = sendForString(session, "POST", "/etl/executions", toJson(req), "application/json");
		return readJson(response, JsonNode.class).path("id").asLong();
	}

	private JsonNode getExecution(RemoteSession session, Long id) throws ComponentRuntimeException {
		return readJson(sendForString(session, "GET", "/etl/executions/" + id, null, "application/json"), JsonNode.class);
	}

	/** Writes what the remote log got since the last call into the local one; the message ids tell what is new, not the time, as the two clocks differ. */
	private void mirrorLog(RemoteSession session, Long id, long[] lastMessage) throws ComponentRuntimeException {
		JsonNode page;
		do {
			page = readJson(sendForString(session, "GET", "/etl/executions/" + id + "/log?level=INFO&after=" + lastMessage[0], null, "application/json"), JsonNode.class);
			for (JsonNode message : page.path("items")) {
				lastMessage[0] = message.path("id").asLong();
				String text = message.path("message").asText().stripTrailing();
				if (!text.isEmpty()) {
					String level = message.path("level").asText();
					log.info("INFO".equals(level) ? text : level + ": " + text); // counted there, not here once more
				}
			}
		} while (page.path("total").asLong() > page.path("items").size() && !page.path("items").isEmpty());
	}

	/** Logs in at the realm of the other installation. A refusal names its reason, never the password. */
	private String obtainBearerToken() throws ComponentRuntimeException {
		String realm = config.getOidcServer();
		if (realm == null || realm.isBlank()) {
			throw new ComponentRuntimeException("No oidcRealm is given: the URL of the realm to log in at.");
		}
		String form = "grant_type=password" + "&client_id=" + encode(config.getClientId()) + "&client_secret=" + encode(config.getClientSecret()) + "&username="
				+ encode(config.getUsername()) + "&password=" + encode(config.getPassword());
		HttpResponse<String> response;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(trimTrailingSlash(realm.trim()) + "/protocol/openid-connect/token")).timeout(Duration.ofSeconds(30))
					.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
			response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to log in at " + realm + ": " + Errors.describe(e), e);
		}
		JsonNode answer = null;
		try {
			answer = MAPPER.readTree(response.body());
		} catch (Exception e) {
			// not JSON: the status tells enough
		}
		String token = answer != null ? answer.path("access_token").asText("") : "";
		if (response.statusCode() >= HttpURLConnection.HTTP_BAD_REQUEST || token.isBlank()) {
			String reason = answer != null ? answer.path("error_description").asText(answer.path("error").asText("")) : "";
			throw new ComponentRuntimeException("Failed to log in at " + realm + ": HTTP " + response.statusCode() + (reason.isBlank() ? "" : ", " + reason));
		}
		return token;
	}

	private String sendForString(RemoteSession session, String method, String path, String body, String contentType) throws ComponentRuntimeException {
		byte[] content = body == null ? null : body.getBytes(StandardCharsets.UTF_8);
		return new String(send(session, method, path, content, contentType, "application/json", HttpResponse.BodyHandlers.ofByteArray()), StandardCharsets.UTF_8);
	}

	private byte[] sendForBytes(RemoteSession session, String method, String path, byte[] body, String contentType) throws ComponentRuntimeException {
		return send(session, method, path, body, contentType, BACKUPS, HttpResponse.BodyHandlers.ofByteArray());
	}

	private InputStream sendForInputStream(RemoteSession session, String method, String path) throws ComponentRuntimeException {
		return send(session, method, path, null, null, BACKUPS, HttpResponse.BodyHandlers.ofInputStream());
	}

	private <T> T send(RemoteSession session, String method, String path, byte[] body, String contentType, String accept, HttpResponse.BodyHandler<T> handler)
			throws ComponentRuntimeException {
		return exchange(session, method, path, body, contentType, accept, handler).body();
	}

	/** A call of the other installation's API; an error status is an exception. A token that has ended meanwhile is replaced once. */
	private <T> HttpResponse<T> exchange(RemoteSession session, String method, String path, byte[] body, String contentType, String accept,
			HttpResponse.BodyHandler<T> handler) throws ComponentRuntimeException {
		try {
			for (boolean again = false;; again = true) {
				HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(session.apiBaseUrl + path)).timeout(Duration.ofSeconds(300))
						.header("Authorization", "Bearer " + session.bearerToken).header("Accept", accept);
				if (body != null && contentType != null) {
					builder.header("Content-Type", contentType);
				}
				builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
				HttpResponse<T> response = httpClient.send(builder.build(), handler);
				if (response.statusCode() < HttpURLConnection.HTTP_BAD_REQUEST) {
					return response;
				}
				String answer = text(response.body());
				if (response.statusCode() != HttpURLConnection.HTTP_UNAUTHORIZED || again) {
					throw new ComponentRuntimeException("HTTP " + response.statusCode() + " calling " + path + ": " + answer);
				}
				session.bearerToken = obtainBearerToken();
			}
		} catch (ComponentRuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	private static String text(Object body) throws IOException {
		if (body instanceof InputStream stream) {
			try (stream) {
				return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			}
		}
		return new String((byte[]) body, StandardCharsets.UTF_8);
	}

	private <T> T readJson(String body, Class<T> clazz) throws ComponentRuntimeException {
		try {
			return MAPPER.readValue(body, clazz);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	private String toJson(Object node) throws ComponentRuntimeException {
		try {
			return MAPPER.writeValueAsString(node);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	/** The other installation's address: https unless the host says otherwise, the port behind a colon. */
	static String sanitizeBaseUrl(String host, String port) {
		String base = trimTrailingSlash(host == null ? "" : host.trim());
		if (!base.contains("://")) {
			base = "https://" + base;
		}
		String number = port == null ? "" : trimTrailingSlash(port.trim()).replaceFirst("^:", "");
		return number.isEmpty() ? base : base + ":" + number;
	}


	/**
	 * Where the OLAP data of a locator is backed up: a plain name is a database of the shared OLAP connection,
	 * project.connections.name the database of that connection (looked up by project and name).
	 */
	private String olapBackupPath(RemoteSession session, Locator locator) throws ComponentRuntimeException {
		if (locator.isRoot()) {
			return "/olap/databases/" + encodePath(locator.getName()) + "/backup";
		}
		String response = sendForString(session, "GET", "/olap/connections?project=" + encode(locator.getRootName()) + "&name=" + encode(locator.getName()), null,
				"application/json");
		JsonNode connections = readJson(response, JsonNode.class).path("items"); // a page
		if (!connections.isArray() || connections.isEmpty()) {
			throw new ComponentRuntimeException("No OLAP connection " + locator + " on the remote side");
		}
		return "/olap/connections/" + connections.get(0).path("id").asLong() + "/backup";
	}

	/** A path segment: as for a query, but a space as %20. */
	private String encodePath(String value) {
		return encode(value).replace("+", "%20");
	}

	private String encode(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	private static String trimTrailingSlash(String value) {
		if (value == null) {
			return null;
		}
		String result = value;
		while (result.endsWith("/")) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}

}
