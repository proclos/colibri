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
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * The web login of the test installation in place of Keycloak: whoever comes is logged in at once as {@link #USER}, an
 * administrator of ETL and KJUB. Only on this machine's loopback address, for browser tests.
 */
final class TestLogin {

	static final String USER = "browser";
	static final String KEY_ID = "test";

	private final HttpServer server;
	private final RSAPublicKey key;
	private final String address;

	TestLogin(RSAPublicKey key) throws IOException {
		this.key = key;
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		address = "http://localhost:" + server.getAddress().getPort() + "/auth";
		server.createContext("/auth/authorize", this::authorize);
		server.createContext("/auth/token", this::token);
		server.createContext("/auth/certs", this::keys);
		server.start();
	}

	String address() {
		return address;
	}

	void stop() {
		server.stop(0);
	}

	private void authorize(HttpExchange exchange) throws IOException {
		Map<String, String> query = new HashMap<>();
		for (String pair : exchange.getRequestURI().getRawQuery().split("&")) {
			String[] parts = pair.split("=", 2);
			query.put(parts[0], URLDecoder.decode(parts.length > 1 ? parts[1] : "", StandardCharsets.UTF_8));
		}
		exchange.getResponseHeaders().add("Location", query.get("redirect_uri") + "?code=test&state=" + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8));
		exchange.sendResponseHeaders(302, -1);
		exchange.close();
	}

	private void token(HttpExchange exchange) throws IOException {
		String token = TestInstallation.webToken(address, USER, "etladmin", "viewadmin");
		answer(exchange, "{\"access_token\":\"" + token + "\",\"id_token\":\"" + token + "\",\"refresh_token\":\"test\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
	}

	private void keys(HttpExchange exchange) throws IOException {
		answer(exchange, "{\"keys\":[{\"kty\":\"RSA\",\"alg\":\"RS256\",\"use\":\"sig\",\"kid\":\"" + KEY_ID + "\",\"n\":\"" + number(key.getModulus()) + "\",\"e\":\""
				+ number(key.getPublicExponent()) + "\"}]}");
	}

	private static void answer(HttpExchange exchange, String json) throws IOException {
		byte[] body = json.getBytes(StandardCharsets.UTF_8);
		exchange.getRequestBody().readAllBytes();
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	private static String number(BigInteger value) {
		byte[] bytes = value.toByteArray();
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes);
	}
}
