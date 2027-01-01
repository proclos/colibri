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

package com.proclos.colibriweb.olap.transfer;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.eclipse.microprofile.config.ConfigProvider;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.etl.core.config.Settings;

/**
 * The target's client for its source installation (plan {@code olap-transfer.md}): the source's catalog, one database's
 * description, an export downloaded to a file. Logs in with the password grant of the shared Keycloak client (this installation's
 * own {@code quarkus.oidc.api.*}: every installation uses the same realm and client) and the source user from
 * {@code colibri.olap.transfer.source.user}/{@code .password}.
 */
public class TransferClient {

	private static final ObjectMapper MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

	/** The configured source, or null when none is. */
	public record Source(String name, String url, String user, String password) {

		public static Source configured() {
			var p = Settings.getInstance().getExternalProperties();
			String url = p.getProperty("colibri.olap.transfer.source.url", "").trim();
			if (url.isEmpty()) {
				return null;
			}
			while (url.endsWith("/")) {
				url = url.substring(0, url.length() - 1);
			}
			String name = p.getProperty("colibri.olap.transfer.source.name", "").trim();
			return new Source(name.isEmpty() ? URI.create(url).getHost() : name, url, p.getProperty("colibri.olap.transfer.source.user", "").trim(),
					p.getProperty("colibri.olap.transfer.source.password", ""));
		}
	}

	public record CatalogEntry(String name, boolean loaded, Long cells) {
	}

	public record Catalog(String installation, List<CatalogEntry> databases) {
	}

	public record CubeInfo(String name, Long modified, long cells) {
	}

	public record Description(String name, Long modified, boolean settled, List<CubeInfo> cubes) {
	}

	/** A downloaded export: the file, the sha-256 the source sent, and the database's modification time at the source. */
	public record Download(File file, String sha256, Long modified) {
	}

	/** The source answered with an error status. */
	public static class SourceException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final int status;

		public SourceException(int status, String message) {
			super(message);
			this.status = status;
		}

		/** The HTTP status, or 0 when the source could not be reached. */
		public int getStatus() {
			return status;
		}
	}

	private final Source source;
	private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
	private String token;
	private Instant tokenExpires = Instant.EPOCH;

	public TransferClient(Source source) {
		this.source = source;
	}

	public Source getSource() {
		return source;
	}

	private static String config(String key) {
		return ConfigProvider.getConfig().getOptionalValue(key, String.class).orElse("");
	}

	private synchronized String token() {
		if (token != null && Instant.now().isBefore(tokenExpires)) {
			return token;
		}
		String realm = config("quarkus.oidc.api.auth-server-url");
		if (realm.isBlank() || source.user().isBlank()) {
			throw new SourceException(0, "No login for the source: quarkus.oidc.api.auth-server-url and colibri.olap.transfer.source.user are needed");
		}
		String form = "grant_type=password&client_id=" + encode(config("quarkus.oidc.api.client-id")) + "&client_secret="
				+ encode(config("quarkus.oidc.api.credentials.secret")) + "&username=" + encode(source.user()) + "&password=" + encode(source.password());
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(realm.replaceAll("/+$", "") + "/protocol/openid-connect/token")).timeout(Duration.ofSeconds(30))
					.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() >= 400) {
				throw new SourceException(response.statusCode(), "Login for the source failed: HTTP " + response.statusCode());
			}
			JsonNode root = MAPPER.readTree(response.body());
			token = root.path("access_token").asText();
			tokenExpires = Instant.now().plusSeconds(Math.max(10, root.path("expires_in").asLong(60) - 30));
			return token;
		} catch (SourceException e) {
			throw e;
		} catch (Exception e) {
			throw new SourceException(0, "Login for the source failed: " + e.getMessage());
		}
	}

	private static String encode(String s) {
		return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
	}

	private static String path(String name) {
		return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private HttpRequest.Builder request(String path, Duration timeout) {
		return HttpRequest.newBuilder(URI.create(source.url() + "/api/olap/transfer" + path)).timeout(timeout).header("Authorization", "Bearer " + token());
	}

	private <T> T get(String path, Class<T> type) {
		try {
			HttpResponse<String> response = http.send(request(path, Duration.ofSeconds(300)).header("Accept", "application/json").GET().build(),
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			check(response.statusCode(), path, response.body());
			return MAPPER.readValue(response.body(), type);
		} catch (SourceException e) {
			throw e;
		} catch (Exception e) {
			throw new SourceException(0, "The source " + source.name() + " can't be reached: " + e.getMessage());
		}
	}

	private void check(int status, String path, String body) {
		if (status >= 400) {
			throw new SourceException(status, "The source " + source.name() + " answered " + status + " for " + path + (body == null || body.isBlank() ? "" : ": " + body));
		}
	}

	public Catalog catalog() {
		return get("/catalog", Catalog.class);
	}

	public Description describe(String name) {
		return get("/databases/" + path(name), Description.class);
	}

	public TransferDrillthrough.Availability drillthroughAvailability(String database, String cube) {
		return get("/drillthrough/" + path(database) + "/" + path(cube), TransferDrillthrough.Availability.class);
	}

	/** Runs a drill-through at the source (the copy has no drill-through data of its own). */
	public TransferDrillthrough.Result drillthrough(TransferDrillthrough.Request request) {
		String p = "/drillthrough";
		try {
			HttpResponse<String> response = http.send(
					request(p, Duration.ofSeconds(600)).header("Accept", "application/json").header("Content-Type", "application/json")
							.POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(request), StandardCharsets.UTF_8)).build(),
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			check(response.statusCode(), p, response.body());
			return MAPPER.readValue(response.body(), TransferDrillthrough.Result.class);
		} catch (SourceException e) {
			throw e;
		} catch (Exception e) {
			throw new SourceException(0, "The source " + source.name() + " can't be reached: " + e.getMessage());
		}
	}

	/** Downloads the export of a database to {@code target}, streamed. */
	public Download download(String name, File target) {
		String p = "/databases/" + path(name) + "/export";
		try {
			HttpResponse<InputStream> response = http.send(request(p, Duration.ofHours(2)).header("Accept", "application/zip").GET().build(),
					HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = response.body()) {
				if (response.statusCode() >= 400) {
					check(response.statusCode(), p, new String(in.readNBytes(2000), StandardCharsets.UTF_8));
				}
				Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
			String sha256 = response.headers().firstValue("X-Colibri-Sha256").orElse(null);
			Long modified = response.headers().firstValue("X-Colibri-Modified").map(Long::valueOf).orElse(null);
			return new Download(target, sha256, modified);
		} catch (SourceException e) {
			throw e;
		} catch (Exception e) {
			throw new SourceException(0, "Download of " + name + " from " + source.name() + " failed: " + e.getMessage());
		}
	}
}
