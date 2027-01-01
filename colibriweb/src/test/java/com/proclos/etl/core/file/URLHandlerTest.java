package com.proclos.etl.core.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.sun.net.httpserver.HttpServer;
import java.net.CookieHandler;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLConnection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/** A login written into an address stays out of messages and the log; each login has its own cookies; time limits are set. */
class URLHandlerTest {

	@Test
	void theLoginIsLeftOutOfMessages() {
		assertEquals("https://host/a.csv", URLHandler.withoutLogin("https://me:secret@host/a.csv"));
		assertEquals("https://host/a.csv?mail=a@b.at", URLHandler.withoutLogin("https://host/a.csv?mail=a@b.at"));
		assertEquals("ftp://host/x", URLHandler.withoutLogin("ftp://me:p@ss@host/x"));
	}

	@Test
	void eachLoginHasItsOwnCookies() throws Exception {
		List<String> received = new CopyOnWriteArrayList<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			received.add(String.valueOf(exchange.getRequestHeaders().getFirst("Cookie")));
			if (received.size() == 1) {
				exchange.getResponseHeaders().add("Set-Cookie", "session=anna; Path=/");
			}
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		server.start();
		CookieHandler before = CookieHandler.getDefault();
		try {
			String address = "http://127.0.0.1:" + server.getAddress().getPort() + "/a.csv";
			get(address, "anna");
			get(address, "bert");
			get(address, "anna");
		} finally {
			server.stop(0);
		}
		assertEquals(List.of("null", "null", "session=anna"), received);
		assertSame(before, CookieHandler.getDefault());
	}

	private static void get(String address, String user) throws Exception {
		URLConnection c = new URLHandler().getUrlObject(address, SSLModes.off, user, "pw");
		assertEquals(30_000, c.getConnectTimeout());
		assertEquals(600_000, c.getReadTimeout());
		c.getInputStream().close();
	}
}
