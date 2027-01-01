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

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.proclos.etl.components.TestProject;

/** The connections Mysql and MariaDB against their servers, in throwaway containers (podman or docker): run with -Pdatabase-tests. */
@Tag("databases")
class MysqlTest {

	enum Server {
		Mysql("docker.io/library/mysql:8.4", "MYSQL_ROOT_PASSWORD", "jdbc:mysql"), MariaDB("docker.io/library/mariadb:11", "MARIADB_ROOT_PASSWORD", "jdbc:mariadb");

		private final String image;
		private final String variable;
		private final String protocol;
		private String container;
		private String port;

		Server(String image, String variable, String protocol) {
			this.image = image;
			this.variable = variable;
			this.protocol = protocol;
		}

		private java.sql.Connection connect() throws SQLException {
			return DriverManager.getConnection(protocol + "://127.0.0.1:" + port + "/shop?allowPublicKeyRetrieval=true", "root", "test");
		}

		String connection(String more) {
			return "<connection name=\"db\" type=\"" + name() + "\"><host>127.0.0.1</host><port>" + port + "</port><database>shop</database><user>root</user><password encrypted=\"false\">test</password>" + more
					+ "<parameters><parameter name=\"allowPublicKeyRetrieval\">true</parameter></parameters></connection>";
		}
	}

	private static String engine;

	private static String run(String... command) throws Exception {
		Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		assertTrue(process.waitFor(5, TimeUnit.MINUTES) && process.exitValue() == 0, String.join(" ", command[0], command[1]) + " failed");
		return out;
	}

	@BeforeAll
	static void start() throws Exception {
		try {
			run("podman", "version");
			engine = "podman";
		} catch (java.io.IOException e) {
			engine = "docker";
		}
		for (Server s : Server.values()) { // both start at the same time
			s.container = run(engine, "run", "-d", "--rm", "-e", s.variable + "=test", "-p", "127.0.0.1::3306", s.image);
			s.port = run(engine, "port", s.container, "3306").lines().findFirst().orElseThrow().replaceFirst(".*:", "");
		}
		for (Server s : Server.values()) {
			long deadline = System.currentTimeMillis() + 90_000;
			while (true) {
				try (var c = DriverManager.getConnection(s.protocol + "://127.0.0.1:" + s.port + "/?allowPublicKeyRetrieval=true", "root", "test"); var st = c.createStatement()) {
					st.execute("create database shop character set utf8mb4");
					break;
				} catch (SQLException e) {
					if (System.currentTimeMillis() > deadline) {
						throw e;
					}
					Thread.sleep(300);
				}
			}
			try (var c = s.connect(); var st = c.createStatement()) {
				st.execute("set session sql_mode = ''"); // for the zero date
				st.execute("create table kinds (id int primary key, flag tinyint(1), small tinyint, big bigint unsigned, amount decimal(20,4), ratio double, day date, at datetime, hour time, name varchar(50), note text, bits bit(1))");
				st.execute("insert into kinds values (1, 1, -5, 18446744073709551615, 1234567890123.4500, 0.1, '1931-05-01', '2026-03-29 04:30:15', '08:15:00', 'Größe 😀', 'a;b\"c', b'1')");
				st.execute("insert into kinds values (2, 0, null, 0, -0.0001, null, '0000-00-00', '2026-12-31 23:59:59', null, '', null, b'0')");
				st.execute("create table many (n int primary key, v varchar(20))");
				StringBuilder rows = new StringBuilder("insert into many values (0, 'v0')");
				for (int i = 1; i < 25000; i++) {
					rows.append(",(" + i + ",'v" + i + "')");
				}
				st.execute(rows.toString());
			}
		}
	}

	@AfterAll
	static void stop() throws Exception {
		for (Server s : Server.values()) {
			if (s.container != null) {
				run(engine, "rm", "-f", "-v", s.container);
			}
		}
	}

	private static String extract(String name, String query) {
		return "<extract name=\"" + name + "\" type=\"Relational\"><connection nameref=\"db\"/><query>" + query + "</query></extract>";
	}

	private static String name(Server s, String name) {
		return s.name().toLowerCase() + "-" + name;
	}

	@ParameterizedTest
	@EnumSource
	void everyKindOfValue(Server s) throws Exception {
		TestProject p = new TestProject(name(s, "kinds"), s.connection(""), extract("X", "select id, small, big, amount, ratio, day, at, hour, name, note from kinds order by id"));
		List<String> rows = p.rows("extracts.X");
		assertEquals("id|small|big|amount|ratio|day|at|hour|name|note", rows.get(0));
		assertEquals("1|-5|18446744073709551615|1234567890123.4500|0.1|1931-05-01|2026-03-29 04:30:15|08:15:00|Größe 😀|a;b\"c", rows.get(1).replaceAll("(\\d\\d:\\d\\d:\\d\\d)\\.0", "$1").replace("T", " "));
		assertEquals("2||0|-0.0001|||2026-12-31 23:59:59|||", rows.get(2).replaceAll("(\\d\\d:\\d\\d:\\d\\d)\\.0", "$1").replace("T", " ")); // the zero date is empty
	}

	/** Rows are streamed or fetched at once; two sources of one connection can be read at the same time when they are fetched at once. */
	@ParameterizedTest
	@EnumSource
	void manyRows(Server s) throws Exception {
		String join = "<transform name=\"J\" type=\"TableJoin\"><sources><source nameref=\"X\"/><source nameref=\"Y\"/></sources><joins><join type=\"inner\"><left nameref=\"X\"><key nameref=\"n\"/></left><right nameref=\"Y\"><key nameref=\"m\"/></right></join></joins></transform>";
		for (String fetch : List.of("", "<fetch>buffered</fetch>", "<fetch>full</fetch>")) {
			TestProject p = new TestProject(name(s, "many" + fetch.length()), s.connection(fetch), extract("X", "select n, v from many order by n"), extract("Y", "select n as m, v as w from many where n &gt;= 24000"), join,
					"<transform name=\"U\" type=\"TableView\"><sources><source nameref=\"X\"/></sources><start>24999</start></transform>");
			assertEquals(25001, p.rows("extracts.X").size(), fetch);
			p.assertRows("transforms.U", "n|v", "24998|v24998", "24999|v24999");
			if (s == Server.Mysql && !fetch.contains("full")) { // MySQL's driver can do nothing else on a connection while it streams
				assertTrue(p.fails("transforms.J").contains("Streaming result set"), fetch);
			} else {
				List<String> joined = p.rows("transforms.J");
				assertEquals(1001, joined.size(), fetch);
				assertTrue(joined.contains("24500|v24500|24500|v24500"), fetch);
			}
		}
	}

	@ParameterizedTest
	@EnumSource
	void loads(Server s) throws Exception {
		String load = "<load name=\"L\" type=\"Relational\"><connection nameref=\"db\"/><source nameref=\"S\"/><mode>%s</mode><table name=\"Ziel\"/></load>";
		String sql = "<load name=\"Q\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>%s</query></load>";
		String read = extract("X", "select k, v from `Ziel` order by k, v");
		List<String[]> steps = new ArrayList<>();
		steps.add(new String[] { "create", "k|v,1|Größe 😀,2|b", "1|Größe 😀,2|b" });
		steps.add(new String[] { "add", "k|v,3|c", "1|Größe 😀,2|b,3|c" });
		steps.add(new String[] { "update", "k|v,4|O'Neill,5|a\\b", "4|O'Neill,5|a\\b" });
		for (String[] step : steps) {
			TestProject p = new TestProject(name(s, "load-" + step[0]), s.connection(""), table("S", step[1].split(",")), load.formatted(step[0]), read);
			p.run("loads.L");
			assertEquals(List.of(step[2].split(",")), p.rows("extracts.X").stream().skip(1).toList(), step[0]);
		}
		TestProject p = new TestProject(name(s, "sql"), s.connection(""), sql.formatted("insert into `Ziel` values ('6', 'x;y')"), sql.formatted("delete from nowhere").replace("\"Q\"", "\"Bad\""), read);
		p.run("loads.Q");
		p.assertRows("extracts.X", "k|v", "4|O'Neill", "5|a\\b", "6|x;y");
		assertTrue(p.fails("loads.Bad").contains("nowhere"));
	}

	@ParameterizedTest
	@EnumSource
	void metadataAndErrors(Server s) throws Exception {
		String metadata = "<extract name=\"M\" type=\"Metadata\"><connection nameref=\"db\"/><query><selector>table</selector></query></extract>";
		TestProject p = new TestProject(name(s, "metadata"), s.connection(""), metadata, extract("Wrong", "select nope from many"), extract("Limited", "select n from many order by n limit 2"));
		assertTrue(p.rows("extracts.M").stream().anyMatch(r -> r.contains("|kinds|")), p.rows("extracts.M").toString());
		String reason = p.fails("extracts.Wrong");
		assertTrue(reason.contains("nope"), reason);
		p.assertRows("extracts.Limited", "n", "0", "1");
		reason = new TestProject(name(s, "login"), s.connection("").replace(">test<", ">falsch<"), extract("X", "select 1")).fails("extracts.X");
		assertTrue(reason.contains("Access denied"), reason);
	}
}
