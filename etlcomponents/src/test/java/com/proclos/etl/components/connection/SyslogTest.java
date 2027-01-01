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

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The connection Syslog with the load and the extract Stream, over TCP. */
class SyslogTest {

	private static String connection(int port) {
		return "<connection name=\"Log\" type=\"Syslog\"><host>127.0.0.1</host><port>" + port + "</port><delimiter>;</delimiter><encoding>UTF-8</encoding></connection>";
	}

	@Test
	void writes() throws Exception {
		try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
			CompletableFuture<List<String>> received = CompletableFuture.supplyAsync(() -> {
				List<String> lines = new ArrayList<>();
				try (Socket s = server.accept(); BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
					for (String l = in.readLine(); l != null; l = in.readLine()) {
						lines.add(l);
					}
				} catch (Exception e) {
					lines.add(e.toString());
				}
				return lines;
			});
			new TestProject("syslog-write", table("S", "id|name", "1|Tür", "2|b"), connection(server.getLocalPort()), "<load name=\"L\" type=\"Stream\"><connection nameref=\"Log\"/><source nameref=\"S\"/></load>").run("loads.L");
			List<String> lines = received.get(20, TimeUnit.SECONDS);
			assertTrue(lines.size() >= 2 && lines.get(0).contains("\"1\";\"Tür\"") && lines.get(1).contains("\"2\";\"b\""), lines.toString());
		}
		assertTrue(new TestProject("syslog-down", table("S", "id", "1"), connection(1), "<load name=\"L\" type=\"Stream\"><connection nameref=\"Log\"/><source nameref=\"S\"/></load>").fails("loads.L").length() > 5);
	}

	/** What the load sent, the extract reads: the header's columns, then the message's. The load's empty last line ends it. */
	@Test
	void reads() throws Exception {
		int port;
		try (ServerSocket free = new ServerSocket(0)) {
			port = free.getLocalPort();
		}
		TestProject reader = new TestProject("syslog-read", connection(port), "<extract name=\"E\" type=\"Stream\"><connection nameref=\"Log\"/><columns>2</columns></extract>");
		TestProject writer = new TestProject("syslog-send", table("S", "id|name", "1|Tür", "2|b;c"), connection(port), "<load name=\"L\" type=\"Stream\"><connection nameref=\"Log\"/><source nameref=\"S\"/></load>");
		CompletableFuture<List<String>> rows = CompletableFuture.supplyAsync(() -> {
			try {
				return reader.rows("extracts.E");
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		boolean open = false;
		for (int i = 0; !open && i < 50; i++) {
			try {
				new Socket(InetAddress.getLoopbackAddress(), port).close();
				open = true;
			} catch (IOException e) {
				Thread.sleep(100);
			}
		}
		writer.run("loads.L");
		List<String> found = rows.get(10, TimeUnit.SECONDS);
		assertEquals("_host|_facility|_date|_level|column1|column2", found.getFirst());
		assertEquals(List.of("user|INFO|1|Tür", "user|INFO|2|b;c"), found.stream().skip(1).map(r -> r.split("\\|")).map(r -> r[1] + "|" + r[3] + "|" + r[4] + "|" + r[5].strip()).toList(), found.toString());
	}
}
