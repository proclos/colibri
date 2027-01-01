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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * A new, empty installation for the tests that start the application: throwaway containers of PostgreSQL and the fluxolap
 * server (as in the quick start), temporary directories, no Keycloak (tokens are signed with a key of this run, {@link #token}; the web login is {@link TestLogin}) and no mail. Needs podman or docker.
 * Run with {@code mvn test -Papplication-tests}.
 */
public class TestInstallation implements QuarkusTestResourceLifecycleManager {

	private static final String IMAGE = "docker.io/library/postgres:17-alpine";
	private static final String OLAP_IMAGE = "ghcr.io/vherolf/fluxolap:v5.1.0";
	private static final String PASSWORD = "test";

	private static KeyPair key;
	private static TestLogin login;

	private String engine;
	private String database;
	private String olap;
	private Path directory;

	@Override
	public Map<String, String> start() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			key = generator.generateKeyPair();
			login = new TestLogin((RSAPublicKey) key.getPublic());
			engine = engine();
			database = run(engine, "run", "-d", "--rm", "-e", "POSTGRES_PASSWORD=" + PASSWORD, "-e", "POSTGRES_DB=colibri", "-p", "127.0.0.1::5432", IMAGE);
			olap = run(engine, "run", "-d", "--rm", "-e", "FLUXOLAP_EXAMPLES=", "-e", "FLUXOLAP_UI_DIR=", "-p", "127.0.0.1::7777", OLAP_IMAGE);
			String port = port(database, "5432");
			waitFor(port);
			directory = Files.createTempDirectory("colibri-test");
			Files.createDirectories(directory.resolve("shared"));
			return settings(port, port(olap, "7777"));
		} catch (IOException | GeneralSecurityException | InterruptedException e) {
			throw new IllegalStateException("The test installation could not be started", e);
		}
	}

	private String port(String container, String inside) throws IOException, InterruptedException {
		return run(engine, "port", container, inside).lines().findFirst().orElseThrow().replaceFirst(".*:", "");
	}

	private Map<String, String> settings(String port, String olapPort) {
		Map<String, String> s = new HashMap<>();
		s.put("quarkus.http.test-port", "0");
		s.put("colibri.pg.host", "localhost");
		s.put("colibri.pg.port", port);
		s.put("colibri.pg.user", "postgres");
		s.put("colibri.pg.password", PASSWORD);
		s.put("colibri.pg.dbname", "colibri");
		s.put("colibri.etl.encryption.password", "test-installation");
		s.put("colibri.etl.datadir", directory.resolve("etldata").toString());
		s.put("colibri.flux.data-dir", directory.resolve("flux").toString());
		// OLAP backups pass through this folder (local:server); the built-in one is a server's, not writable everywhere (CI)
		s.put("colibri.olap.shared", directory.resolve("shared") + ":" + directory.resolve("shared"));
		s.put("colibri.olap.host", "localhost");
		s.put("colibri.olap.port", olapPort);
		s.put("colibri.olap.connectionType", "flux-http"); // the public release's engine, in our build too
		s.put("colibri.olap.preload", "");
		s.put("colibri.scopes.enabled", "etl,kjub");
		s.put("colibri.mcp.enabled", "true");
		s.put("colibri.client-api.enabled", "true");
		s.put("quarkus.mailer.mock", "true");
		s.put("quarkus.mailer.password", "");
		s.put("quarkus.oidc.auth-server-url", login.address());
		s.put("quarkus.oidc.discovery-enabled", "false");
		s.put("quarkus.oidc.authorization-path", "/authorize");
		s.put("quarkus.oidc.token-path", "/token");
		s.put("quarkus.oidc.jwks-path", "/certs");
		s.put("quarkus.oidc.jwks.resolve-early", "false");
		s.put("quarkus.oidc.end-session-path", "/logout");
		s.put("quarkus.oidc.client-id", "colibri");
		s.put("quarkus.oidc.credentials.secret", "a-secret-of-the-test-installation-only");
		String publicKey = Base64.getEncoder().encodeToString(key.getPublic().getEncoded());
		for (String tenant : List.of("api", "mcp")) {
			s.put("quarkus.oidc." + tenant + ".auth-server-url", "");
			s.put("quarkus.oidc." + tenant + ".public-key", publicKey);
			s.put("quarkus.oidc." + tenant + ".client-id", "colibri");
			s.put("quarkus.oidc." + tenant + ".roles.role-claim-path", "realm_access/roles");
		}
		return s;
	}

	/** An API token of a user with these roles, as Keycloak would give it. */
	static String token(String user, String... roles) {
		return token(user, List.of(), roles);
	}

	/** As {@link #token(String, String...)}, of a user in these groups. */
	static String token(String user, List<String> groups, String... roles) {
		return sign("", "", user, groups, roles);
	}

	/** Where the pages send who is not logged in. */
	static String login() {
		return login.address();
	}

	/** The token of a web login, as {@link TestLogin} gives it. */
	static String webToken(String issuer, String user, String... roles) {
		return sign(",\"kid\":\"" + TestLogin.KEY_ID + "\"", "\"iss\":\"" + issuer + "\",\"aud\":\"colibri\",\"email\":\"" + user + "@example.invalid\",", user, List.of(), roles);
	}

	private static String sign(String header, String more, String user, List<String> groups, String... roles) {
		long now = System.currentTimeMillis() / 1000;
		String claims = "{" + more + "\"sub\":\"" + user + "\",\"preferred_username\":\"" + user + "\",\"iat\":" + now + ",\"exp\":" + (now + 3600)
				+ ",\"groups\":[" + groups.stream().map(g -> "\"" + g + "\"").collect(Collectors.joining(",")) + "],\"realm_access\":{\"roles\":[" + Stream.of(roles).map(r -> "\"" + r + "\"").collect(Collectors.joining(",")) + "]}}";
		String content = encode(("{\"alg\":\"RS256\",\"typ\":\"JWT\"" + header + "}").getBytes(StandardCharsets.UTF_8)) + "." + encode(claims.getBytes(StandardCharsets.UTF_8));
		try {
			Signature signature = Signature.getInstance("SHA256withRSA");
			signature.initSign(key.getPrivate());
			signature.update(content.getBytes(StandardCharsets.UTF_8));
			return content + "." + encode(signature.sign());
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String encode(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static String engine() throws InterruptedException {
		for (String candidate : List.of("podman", "docker")) {
			try {
				run(candidate, "version");
				return candidate;
			} catch (IOException e) {
				// not there: the next one
			}
		}
		throw new IllegalStateException("The application tests need podman or docker (for PostgreSQL)");
	}

	private static void waitFor(String port) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 60_000;
		while (true) {
			try (var c = DriverManager.getConnection("jdbc:postgresql://localhost:" + port + "/colibri", "postgres", PASSWORD)) {
				return;
			} catch (SQLException e) {
				if (System.currentTimeMillis() > deadline) {
					throw new IllegalStateException("PostgreSQL did not start", e);
				}
				Thread.sleep(250);
			}
		}
	}

	static String run(String... command) throws IOException, InterruptedException {
		Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		if (!process.waitFor(5, TimeUnit.MINUTES) || process.exitValue() != 0) {
			throw new IOException(String.join(" ", List.of(command).subList(0, 2)) + " failed");
		}
		return out;
	}

	@Override
	public void stop() {
		if (login != null) {
			login.stop();
		}
		try {
			for (String container : new String[] { database, olap }) {
				if (container != null) {
					run(engine, "rm", "-f", "-v", container);
				}
			}
			if (directory != null) {
				try (Stream<Path> files = Files.walk(directory)) {
					for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
						Files.deleteIfExists(p);
					}
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
