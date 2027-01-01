package com.proclos.etl.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.file.URLHandler;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * ssl=trust against a local HTTPS server with a self-signed certificate for another name ("other.invalid"): trust
 * accepts certificate and name for that connection only, verify refuses, and no JVM default changes.
 */
class SSLUtilTest {

	private static final String BODY = "hello over tls";

	@TempDir
	static Path dir;

	private static HttpsServer server;
	private static String url;

	@BeforeAll
	static void start() throws Exception {
		Path store = dir.resolve("server.p12");
		char[] password = "changeit".toCharArray();
		Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keyalg", "EC",
				"-alias", "server", "-dname", "CN=other.invalid", "-ext", "SAN=dns:other.invalid", "-validity", "2", "-storetype", "PKCS12", "-keystore",
				store.toString(), "-storepass", "changeit").redirectErrorStream(true).start();
		String out = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertEquals(0, keytool.waitFor(), out);

		KeyStore ks = KeyStore.getInstance("PKCS12");
		try (InputStream in = Files.newInputStream(store)) {
			ks.load(in, password);
		}
		KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		kmf.init(ks, password);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(kmf.getKeyManagers(), null, null);

		server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setHttpsConfigurator(new HttpsConfigurator(context));
		server.createContext("/", exchange -> {
			byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		url = "https://127.0.0.1:" + server.getAddress().getPort() + "/file.txt";
	}

	@AfterAll
	static void stop() {
		if (server != null) {
			server.stop(0);
		}
	}

	private static String read(SSLModes mode) throws IOException {
		HttpsURLConnection c = SSLUtil.apply((HttpsURLConnection) URI.create(url).toURL().openConnection(), mode);
		try (InputStream in = c.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	void trustAcceptsCertificateAndNameForThisConnectionOnly() throws Exception {
		javax.net.ssl.SSLSocketFactory jvmDefault = HttpsURLConnection.getDefaultSSLSocketFactory();
		assertThrows(SSLHandshakeException.class, () -> read(SSLModes.verify));
		assertThrows(SSLHandshakeException.class, () -> read(SSLModes.off));
		assertEquals(BODY, read(SSLModes.trust));
		// no JVM default changed by trust
		assertThrows(SSLHandshakeException.class, () -> read(SSLModes.verify));
		assertSame(jvmDefault, HttpsURLConnection.getDefaultSSLSocketFactory());
	}

	@Test
	void fileReadsHonourTrust() throws Exception {
		URLHandler handler = new URLHandler();
		try (InputStream in = handler.getInputStream(url, SSLModes.trust, null, null)) {
			assertEquals(BODY, new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		assertThrows(ComponentRuntimeException.class, () -> handler.getInputStream(url, SSLModes.verify, null, null).close());
	}

	@Test
	void httpClientContext() throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).build();
		HttpClient trusting = HttpClient.newBuilder().sslContext(SSLUtil.context(SSLModes.trust)).build();
		assertEquals(BODY, trusting.send(request, HttpResponse.BodyHandlers.ofString()).body());
		HttpClient verifying = HttpClient.newBuilder().sslContext(SSLUtil.context(SSLModes.verify)).build();
		assertThrows(SSLHandshakeException.class, () -> verifying.send(request, HttpResponse.BodyHandlers.ofString()));
	}
}
