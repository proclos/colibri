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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * The other installation of a RemoteJob or SyncJob: this one again, behind a server that hands every call on to it.
 * {@code Here} in a path is {@code There} on the other side. It also is the login server.
 */
final class OtherInstallation {
	private final HttpServer server;
	private final HttpClient client = HttpClient.newHttpClient();
	private final String target;
	private final String[] roles;
	private final Set<String> tokens = ConcurrentHashMap.newKeySet();
	volatile int logins = 0;
	volatile int callsPerToken = Integer.MAX_VALUE;
	private int used = 0;

	/** @param roles the roles of its user {@code tester} */
	OtherInstallation(URL root, String... roles) throws IOException {
		this.roles = roles;
		target = root.toString().replaceFirst("/$", "");
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		server.createContext("/realm/protocol/openid-connect/token", this::login);
		server.createContext("/api", this::pass);
		server.start();
	}

	String address() {
		return "http://localhost:" + server.getAddress().getPort();
	}

	void stop() {
		server.stop(0);
	}

	/** A job of this type that works with the other installation. */
	String job(String type, String content) {
		return "<job name=\"" + type + "\" type=\"" + type + "\"><host>" + address() + "</host><user>tester</user><password encrypted=\"false\">s&amp;cret</password><clientId>colibri</clientId>"
				+ "<clientSecret encrypted=\"false\">x</clientSecret><oidcRealm>" + address() + "/realm</oidcRealm>" + content + "</job>";
	}

	private synchronized void login(HttpExchange exchange) throws IOException {
		String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		if (!form.contains("password=s%26cret") || !form.contains("client_id=colibri")) {
			answer(exchange, 401, "{\"error\":\"invalid_grant\",\"error_description\":\"Invalid user credentials\"}".getBytes(StandardCharsets.UTF_8), "application/json");
			return;
		}
		logins++;
		used = 0;
		String token = TestInstallation.token("tester", roles);
		tokens.clear();
		tokens.add(token);
		answer(exchange, 200, ("{\"access_token\":\"" + token + "\"}").getBytes(StandardCharsets.UTF_8), "application/json");
	}

	private synchronized boolean valid(String authorization) {
		return authorization != null && tokens.contains(authorization.replaceFirst("^Bearer ", "")) && ++used <= callsPerToken;
	}

	private void pass(HttpExchange exchange) throws IOException {
		byte[] body = exchange.getRequestBody().readAllBytes();
		String path = exchange.getRequestURI().toString();
		String authorization = exchange.getRequestHeaders().getFirst("Authorization");
		if (!valid(authorization)) {
			answer(exchange, 401, new byte[0], "text/plain");
			return;
		}
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(target + path.replace("Here", "There"))).header("Authorization", authorization)
				.method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(body));
		for (String header : List.of("Content-Type", "Accept")) {
			if (exchange.getRequestHeaders().getFirst(header) != null) {
				request.header(header, exchange.getRequestHeaders().getFirst(header));
			}
		}
		try {
			HttpResponse<byte[]> answer = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
			answer(exchange, answer.statusCode(), answer.body(), answer.headers().firstValue("Content-Type").orElse("text/plain"));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static void answer(HttpExchange exchange, int status, byte[] body, String type) throws IOException {
		exchange.getResponseHeaders().add("Content-Type", type);
		exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}
}
