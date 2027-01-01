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
package com.proclos.etl.components.connection;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * The Google Analytics Data API (GA4, v1beta) over REST: {@code runReport} and {@code metadata} of a property.
 * Authenticates with a key file as Google issues it: a service account's key ({@code "type": "service_account"}) or
 * a person's login ({@code "type": "authorized_user"}, as {@code gcloud auth application-default login} writes it).
 * Retries 429, 500 and 503 with truncated exponential backoff, as Google advises.
 */
public class GA4Client {

	private static final Logger log = LogManager.getLogger(GA4Client.class);

	public static final String SCOPE = "https://www.googleapis.com/auth/analytics.readonly";
	static final String BASE = "https://analyticsdata.googleapis.com/v1beta/";
	static final int MAX_RETRIES = 5;

	/** One HTTP exchange; replaced in tests. */
	public interface Transport {
		Answer send(String method, URI uri, String body, String token) throws IOException, InterruptedException;
	}

	public record Answer(int status, String body) {
	}

	/** Waits between retries; replaced in tests. */
	interface Sleeper {
		void sleep(long millis) throws InterruptedException;
	}

	private static final ObjectMapper mapper = new ObjectMapper();

	private final Supplier<String> token;
	private final Transport transport;
	Sleeper sleeper = Thread::sleep;
	String base = BASE;

	GA4Client(Supplier<String> token, Transport transport) {
		this.token = token;
		this.transport = transport;
	}

	/** A client for the key file's text (JSON). */
	public static GA4Client of(String keyJson) throws ComponentRuntimeException {
		GoogleCredentials credentials = credentials(keyJson);
		return new GA4Client(() -> {
			try {
				credentials.refreshIfExpired();
				return credentials.getAccessToken().getTokenValue();
			} catch (IOException e) {
				throw new IllegalStateException("Google Analytics: no access token for the key: " + e.getMessage(), e);
			}
		}, httpTransport());
	}

	static GoogleCredentials credentials(String keyJson) throws ComponentRuntimeException {
		if (keyJson == null || keyJson.isBlank()) {
			throw new ComponentRuntimeException("Google Analytics: no credentials given");
		}
		String type;
		try {
			JsonNode key = mapper.readTree(keyJson);
			type = key.path("type").asText("");
		} catch (IOException e) {
			throw new ComponentRuntimeException("Google Analytics: the credentials are not a JSON key file");
		}
		if (!List.of("service_account", "authorized_user").contains(type)) {
			throw new ComponentRuntimeException(
					"Google Analytics: the credentials must be a key file of type service_account or authorized_user, not '" + type + "'");
		}
		try {
			return GoogleCredentials.fromStream(new ByteArrayInputStream(keyJson.getBytes(StandardCharsets.UTF_8))).createScoped(List.of(SCOPE));
		} catch (IOException e) {
			throw new ComponentRuntimeException("Google Analytics: the key file could not be read: " + e.getMessage(), e);
		}
	}

	static Transport httpTransport() {
		HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
		return (method, uri, body, token) -> {
			HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).header("Authorization", "Bearer " + token);
			if (body != null) {
				request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
			} else {
				request.method(method, HttpRequest.BodyPublishers.noBody());
			}
			HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			return new Answer(response.statusCode(), response.body());
		};
	}

	/** The property's name in the API: {@code properties/123}; digits or the full name are accepted. */
	static String propertyName(String property) throws ComponentRuntimeException {
		String p = property == null ? "" : property.trim();
		if (p.startsWith("properties/")) {
			p = p.substring("properties/".length());
		}
		if (!p.matches("\\d+")) {
			throw new ComponentRuntimeException("Google Analytics: the property must be the GA4 property id (digits), not '" + property + "'");
		}
		return "properties/" + p;
	}

	public JsonNode runReport(String property, JsonNode request) throws ComponentRuntimeException {
		return call("POST", propertyName(property) + ":runReport", request.toString(), property);
	}

	/** The dimensions and metrics of the property, its custom ones included; property 0 gives the common ones only. */
	public JsonNode metadata(String property) throws ComponentRuntimeException {
		String name = property == null || property.isBlank() ? "properties/0" : propertyName(property);
		return call("GET", name + "/metadata", null, property);
	}

	/** Checks that the key gives a token. */
	public void checkToken() throws ComponentRuntimeException {
		try {
			token.get();
		} catch (IllegalStateException e) {
			throw new ComponentRuntimeException(e.getMessage(), e);
		}
	}

	private JsonNode call(String method, String path, String body, String property) throws ComponentRuntimeException {
		URI uri = URI.create(base + path);
		try {
			for (int attempt = 0;; attempt++) {
				Answer answer = transport.send(method, uri, body, token.get());
				if (answer.status() / 100 == 2) {
					return mapper.readTree(answer.body());
				}
				if (retryable(answer.status()) && attempt < MAX_RETRIES) {
					long wait = Math.min(32000, 1000L << attempt) + ThreadLocalRandom.current().nextLong(1000);
					log.info("Google Analytics answered " + answer.status() + ", retry in " + wait + " ms");
					sleeper.sleep(wait);
					continue;
				}
				throw new ComponentRuntimeException(error(answer, property));
			}
		} catch (IllegalStateException e) {
			throw new ComponentRuntimeException(e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ComponentRuntimeException("Google Analytics: interrupted", e);
		} catch (IOException e) {
			throw new ComponentRuntimeException("Google Analytics: " + e.getMessage(), e);
		}
	}

	static boolean retryable(int status) {
		return status == 429 || status == 500 || status == 503;
	}

	/** Google's error message, with a hint for a missing access. */
	static String error(Answer answer, String property) {
		String message = answer.body();
		String status = "";
		try {
			JsonNode error = mapper.readTree(answer.body()).path("error");
			if (error.has("message")) {
				message = error.get("message").asText();
				status = error.path("status").asText("");
			}
		} catch (IOException e) {
			// not JSON: the body as it is
		}
		String text = "Google Analytics: " + message + " (" + answer.status() + (status.isEmpty() ? "" : " " + status) + ")";
		if (answer.status() == 403 && property != null && !property.isBlank()) {
			text += ". The account of the key needs at least Viewer access to the GA4 property " + property;
		}
		return text;
	}
}
