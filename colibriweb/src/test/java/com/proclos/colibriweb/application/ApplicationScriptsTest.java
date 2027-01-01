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

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/** The scripts that test the REST APIs of any running installation ({@code scripts/etl-api-test.py}, {@code olap-api-test.py}), run against this one. Needs python3. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationScriptsTest {

	@TestHTTPResource("/")
	URL root;

	@Test
	void theEtlApi() throws Exception {
		new Api(root).project("Another"); // the lists need more than one
		run("etl-api-test.py");
	}

	@Test
	void theOlapApi() throws Exception {
		new Api(root).sample("climate", "Climate");
		run("olap-api-test.py", "--write");
	}

	private void run(String script, String... arguments) throws IOException, InterruptedException {
		List<String> command = new ArrayList<>(List.of("python3", "-I", "../scripts/" + script));
		command.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
		// OLAP_API_FILE empty: not colibriweb/.api, whose login (a password grant on a developer's machine) is another server's
		builder.environment().putAll(Map.of("OLAP_API_BASE_URL", root.toString().replaceFirst("/$", ""), "OLAP_API_USERNAME", "tester", "OLAP_API_TOKEN",
				TestInstallation.token("tester", "etladmin", "viewadmin"), "OLAP_API_FILE", ""));
		builder.environment().keySet().removeAll(List.of("OLAP_API_PASSWORD", "OLAP_API_GROUP"));
		Process process = builder.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		if (exit != 0) {
			System.out.println(threads());
		}
		assertEquals(0, exit, output);
		System.out.println(script + ": " + output.lines().filter(l -> l.matches("\\d+ checks.*|SKIP.*")).toList());
	}

	/** The application's threads in colibri code: a request that hung (a check timed out) is usually still there when the script has ended. */
	private static String threads() {
		StringBuilder dump = new StringBuilder("Threads in colibri code after the failed script:\n");
		Thread.getAllStackTraces().forEach((thread, stack) -> {
			if (Arrays.stream(stack).anyMatch(f -> f.getClassName().startsWith("com.proclos.") && !f.getClassName().contains(".application."))) {
				dump.append('"').append(thread.getName()).append("\" ").append(thread.getState()).append('\n');
				Arrays.stream(stack).limit(40).forEach(f -> dump.append("\tat ").append(f).append('\n'));
			}
		});
		return dump.toString();
	}
}
