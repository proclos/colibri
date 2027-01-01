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
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.proclos.etl.components.TestProject;

/**
 * The connection Sqlserver against a server in a throwaway container (podman or docker, x86-64): run with -Pdatabase-tests and
 * ACCEPT_EULA=Y in the environment. With it, who runs the test accepts Microsoft's licence of the image; without, it is skipped.
 */
@Tag("databases")
@EnabledIfEnvironmentVariable(named = "ACCEPT_EULA", matches = "Y", disabledReason = "Microsoft's licence of the image is not accepted (ACCEPT_EULA=Y)")
class SqlserverTest {

	private static final String IMAGE = "mcr.microsoft.com/mssql/server:2022-latest";
	private static final String PASSWORD = "Test-1234";
	private static String engine;
	private static String container;
	private static String port;

	private static String run(String... command) throws Exception {
		Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		assertTrue(process.waitFor(5, TimeUnit.MINUTES) && process.exitValue() == 0, String.join(" ", command[0], command[1]) + " failed");
		return out;
	}

	private static java.sql.Connection connect(String database) throws SQLException {
		return DriverManager.getConnection("jdbc:sqlserver://127.0.0.1:" + port + ";trustServerCertificate=true;database=" + database, "sa", PASSWORD);
	}

	@BeforeAll
	static void start() throws Exception {
		try {
			run("podman", "version");
			engine = "podman";
		} catch (java.io.IOException e) {
			engine = "docker";
		}
		container = run(engine, "run", "-d", "--rm", "-e", "ACCEPT_EULA=Y", "-e", "MSSQL_PID=Developer", "-e", "MSSQL_MEMORY_LIMIT_MB=2048", "-e", "MSSQL_SA_PASSWORD=" + PASSWORD, "-p", "127.0.0.1::1433", IMAGE);
		port = run(engine, "port", container, "1433").lines().findFirst().orElseThrow().replaceFirst(".*:", "");
		long deadline = System.currentTimeMillis() + 90_000;
		while (true) {
			try (var c = connect("master"); var st = c.createStatement()) {
				st.execute("create database shop");
				break;
			} catch (SQLException e) {
				if (System.currentTimeMillis() > deadline) {
					throw e;
				}
				Thread.sleep(300);
			}
		}
		try (var c = connect("shop"); var st = c.createStatement()) {
			st.execute("create schema extra");
			st.execute("create table kinds (id int primary key, flag bit, small tinyint, big bigint, amount decimal(20,4), price money, ratio float, day date, at datetime2(0), hour time(0), name nvarchar(50), note nvarchar(max), guid uniqueidentifier)");
			st.execute("insert into kinds values (1, 1, 200, 9223372036854775807, 1234567890123.4500, 12.5, 0.1, '1931-05-01', '2026-03-29 04:30:15', '08:15:00', N'Größe 😀', N'a;b\"c', '6F9619FF-8B86-D011-B42D-00C04FC964FF')");
			st.execute("insert into kinds (id, flag, name) values (2, 0, '')");
			st.execute("create table many (n int primary key, v varchar(20))");
			st.execute("insert into many select value, concat('v', value) from generate_series(0, 24999)");
			st.execute("create procedure some_rows @least int as select n, v from many where n >= @least order by n");
		}
	}

	@AfterAll
	static void stop() throws Exception {
		if (container != null) {
			run(engine, "rm", "-f", "-v", container);
		}
	}

	private static String connection(String more) {
		return "<connection name=\"db\" type=\"Sqlserver\"><host>127.0.0.1</host><port>" + port + "</port><database>shop</database><user>sa</user><password encrypted=\"false\">" + PASSWORD + "</password>" + more
				+ "<parameters><parameter name=\"trustServerCertificate\">true</parameter></parameters></connection>";
	}

	private static String extract(String name, String query) {
		return "<extract name=\"" + name + "\" type=\"Relational\"><connection nameref=\"db\"/><query>" + query + "</query></extract>";
	}

	private static String load(String mode, String table) {
		return "<load name=\"L\" type=\"Relational\"><connection nameref=\"db\"/><source nameref=\"S\"/><mode>" + mode + "</mode>" + table + "</load>";
	}

	@Test
	void everyKindOfValue() throws Exception {
		new TestProject("mssql-kinds", connection(""), extract("X", "select * from kinds order by id")).assertRows("extracts.X", "id|flag|small|big|amount|price|ratio|day|at|hour|name|note|guid",
				"1|true|200|9223372036854775807|1234567890123.4500|12.5000|0.1|1931-05-01|2026-03-29 04:30:15.0|08:15:00|Größe 😀|a;b\"c|6F9619FF-8B86-D011-B42D-00C04FC964FF", "2|false|||||||||||");
	}

	/** Two sources of one connection can be read at the same time, fetched as they come or at once. */
	@Test
	void manyRows() throws Exception {
		String join = "<transform name=\"J\" type=\"TableJoin\"><sources><source nameref=\"X\"/><source nameref=\"Y\"/></sources><joins><join type=\"inner\"><left nameref=\"X\"><key nameref=\"n\"/></left><right nameref=\"Y\"><key nameref=\"m\"/></right></join></joins></transform>";
		for (String fetch : List.of("", "<fetch>buffered</fetch>", "<fetch>full</fetch>")) {
			TestProject p = new TestProject("mssql-many" + fetch.length(), connection(fetch), extract("X", "select n, v from many order by n"), extract("Y", "select n as m, v as w from many where n &gt;= 24000"), join);
			assertEquals(25001, p.rows("extracts.X").size(), fetch);
			List<String> joined = p.rows("transforms.J");
			assertEquals(1001, joined.size(), fetch);
			assertTrue(joined.contains("24500|v24500|24500|v24500"), fetch);
		}
	}

	@Test
	void otherWaysToRead() throws Exception {
		String table = "<extract name=\"T\" type=\"RelationalTable\"><connection nameref=\"db\"/><table name=\"many\" schema=\"dbo\"/><columns><column name=\"n\"/></columns><filters><filter name=\"n\"><condition operator=\"Less than\" value=\"2\"/></filter></filters><sorters><sorter name=\"n\" order=\"desc\"/></sorters></extract>";
		String metadata = "<extract name=\"M\" type=\"Metadata\"><connection nameref=\"db\"/><query><selector>table</selector></query></extract>";
		TestProject p = new TestProject("mssql-read", connection(""), table, metadata, extract("P", "exec some_rows 24998"), extract("Wrong", "select nope from many"));
		p.assertRows("extracts.T", "n", "1", "0");
		p.assertRows("extracts.P", "n|v", "24998|v24998", "24999|v24999");
		assertTrue(p.rows("extracts.M").stream().anyMatch(r -> r.contains("|kinds|")), p.rows("extracts.M").toString());
		String reason = p.fails("extracts.Wrong");
		assertTrue(reason.contains("nope"), reason);
		reason = new TestProject("mssql-login", connection("").replace(PASSWORD, "falsch"), extract("X", "select 1 as a")).fails("extracts.X");
		assertTrue(reason.contains("Login failed"), reason);
	}

	@Test
	void loads() throws Exception {
		String[][] steps = { { "create", "k|v,1|Größe 😀,2|b", "1|Größe 😀,2|b" }, { "create", "k|v,1|neu,2|b", "1|neu,2|b" }, { "add", "k|v,3|c", "1|neu,2|b,3|c" }, { "update", "k|v,4|O'Neill,5|a\\b", "4|O'Neill,5|a\\b" },
				{ "delete", "k|v,4|O'Neill", "5|a\\b" } };
		String read = extract("X", "select k, v from [%s].[Ziel] order by k, v");
		for (String schema : List.of("dbo", "extra")) {
			String target = "<table name=\"Ziel\"" + (schema.equals("dbo") ? "" : " schema=\"" + schema + "\"") + "/>";
			for (int i = 0; i < steps.length; i++) {
				TestProject p = new TestProject("mssql-load-" + schema + i, connection(""), table("S", steps[i][1].split(",")), load(steps[i][0], target), read.formatted(schema));
				p.run("loads.L");
				assertEquals(List.of(steps[i][2].split(",")), p.rows("extracts.X").stream().skip(1).toList(), schema + " " + steps[i][0]);
			}
		}
		String sql = "<load name=\"Q\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>%s</query></load>";
		TestProject p = new TestProject("mssql-sql", connection(""), sql.formatted("insert into Ziel values ('6', 'x;y')"), sql.formatted("delete from nowhere").replace("\"Q\"", "\"Bad\""), read.formatted("dbo"));
		p.run("loads.Q");
		p.assertRows("extracts.X", "k|v", "5|a\\b", "6|x;y");
		assertTrue(p.fails("loads.Bad").contains("nowhere"));
	}

	/** What another database delivers, in columns of the right types, also with the types' limits. */
	@Test
	void typesOfTheTable() throws Exception {
		String types = "select 1 as \"id\", 'Tür' as \"t\", cast(3000000000 as bigint) as \"l\", cast(1.25 as double) as \"d\", cast(12345678901234.345 as decimal(20,3)) as \"n\", date '1931-05-01' as \"day\", timestamp '2026-12-30 10:11:12.345' as \"ts\", time '10:11:12' as \"tm\", true as \"b\", cast(7 as tinyint) as \"y\", cast(-300 as smallint) as \"s\", cast(0.5 as real) as \"f\""
				+ " union all select 2, null, null, null, null, null, null, null, null, null, null, null order by 1";
		TestProject p = new TestProject("mssql-types", TestProject.h2("h", "mssqltypes"), connection(""), "<extract name=\"S\" type=\"Relational\"><connection nameref=\"h\"/><query>" + types + "</query></extract>",
				load("create", "<table name=\"Types\"/>"), extract("X", "select * from [Types] order by id"));
		p.run("loads.L");
		p.assertRows("extracts.X", "id|t|l|d|n|day|ts|tm|b|y|s|f", "1|Tür|3000000000|1.25|12345678901234.345|1931-05-01|2026-12-30 10:11:12.345|10:11:12|true|7|-300|0.5", "2|||||||||||");
	}
}
