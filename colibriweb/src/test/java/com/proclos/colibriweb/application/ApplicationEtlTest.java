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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import com.fasterxml.jackson.databind.JsonNode;

/** Small projects run through the real engine: files and a database in, transforms, files and a database out. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationEtlTest {

	private static final String PROJECT = "Chain";

	@Test
	void aProjectChangedMeanwhileIsNotOverwritten() throws Exception {
		api.project("Guarded");
		String etl = "/api/etl/projects/Guarded";
		int read = api.get(etl).path("version").asInt();
		api.send("PUT", etl, "application/json", ("{\"version\": " + read + ", \"description\": \"first\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(409, api.status("PUT", etl, "application/json", ("{\"version\": " + read + ", \"description\": \"second\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertEquals("first", api.get(etl).path("description").asText());
		api.send("PUT", etl, "application/json", "{\"description\": \"third\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)); // without one, as before
		// the same project through the OLAP API: the same version
		String olap = "/api/olap/projects/" + api.get(etl).path("id").asLong();
		assertEquals(api.get(etl).path("version").asInt(), api.get(olap).path("version").asInt());
		assertEquals(409, api.status("PUT", olap, "application/json", ("{\"version\": " + read + ", \"description\": \"fourth\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertEquals("third", api.get(etl).path("description").asText());
	}

	/** From the build, not from a setting: it was empty everywhere until 2026-12-29. */
	@Test
	void theStatusNamesTheVersion() throws Exception {
		String version = api.get("/api/etl/status").path("version").asText();
		assertTrue(version.matches("\\d+\\.\\d+.*"), "version: '" + version + "'");
		assertEquals(version, api.get("/api/etl/status/details").path("system").path("version").asText());
		assertEquals(version, api.get("/api/olap/status").path("version").asText());
	}

	@TestHTTPResource("/")
	URL root;

	@jakarta.inject.Inject
	jakarta.persistence.EntityManager entityManager;

	private Api api;

	@BeforeEach
	void api() {
		api = new Api(root);
	}

	private static String file(String name, String path) {
		return "<connection name=\"" + name + "\" type=\"File\"><location>FileSystem</location><database>" + path
				+ "</database><header>true</header><delimiter>;</delimiter><quote>\"</quote><encoding>UTF-8</encoding></connection>";
	}

	@Test
	void filesThroughTransformsIntoADatabaseAndAFile() throws Exception {
		api.project(PROJECT);
		// an umlaut, a separator and a quote inside values, an order without a customer, an empty amount
		api.file("chain/orders.csv", "Order;Customer;Amount\n1;A;10.5\n2;B;20\n3;A;4.5\n4;X;7\n5;B;\n");
		api.file("chain/customers.xml", "<customers><customer id=\"A\"><name>Müller; &amp; Söhne</name></customer><customer id=\"B\"><name>The \"B\" Company</name></customer></customers>");
		api.component(PROJECT, file("orders_csv", "chain/orders.csv"));
		api.component(PROJECT, file("result_csv", "chain/result.csv"));
		api.component(PROJECT, "<connection name=\"customers_xml\" type=\"XmlFile\"><location>FileSystem</location><database>chain/customers.xml</database><validation>none</validation></connection>");
		api.component(PROJECT, "<connection name=\"db\" type=\"H2\"><database>chain-test</database><mode>Embedded</mode></connection>");
		api.component(PROJECT, "<extract name=\"Orders\" type=\"File\"><connection nameref=\"orders_csv\" /></extract>");
		api.component(PROJECT, "<extract name=\"Customers\" type=\"Xml\"><connection nameref=\"customers_xml\" /><query><level>/customers/customer</level><fields><field>@id</field><field>name</field></fields></query></extract>");
		api.component(PROJECT, """
				<transform name="Joined" type="TableJoin"><sources><source nameref="Orders" /><source nameref="Customers" /></sources>
				<joins><join type="left outer"><left nameref="Orders"><key nameref="Customer" /></left><right nameref="Customers"><key nameref="@id" /></right></join></joins></transform>""");
		api.component(PROJECT, """
				<transform name="Totals" type="TableAggregation"><sources><source nameref="Joined" /></sources><target>
				<coordinates><coordinate name="Customer"><input nameref="Customer" /></coordinate><coordinate name="Name"><input nameref="name" /></coordinate></coordinates>
				<measures><measure name="Orders" aggregate="count"><input nameref="Order" /></measure><measure name="Amount" aggregate="sum"><input nameref="Amount" /></measure></measures>
				</target></transform>""");
		api.component(PROJECT, "<load name=\"ToDatabase\" type=\"Relational\"><connection nameref=\"db\" /><source nameref=\"Totals\" /><mode>create</mode><table name=\"totals\" /></load>");
		api.component(PROJECT, "<extract name=\"FromDatabase\" type=\"Relational\"><connection nameref=\"db\" /><query>select * from \"totals\" order by 1</query></extract>");
		api.component(PROJECT, "<load name=\"ToFile\" type=\"File\"><connection nameref=\"result_csv\" /><source nameref=\"FromDatabase\" /><mode>create</mode></load>");
		api.component(PROJECT, "<connection name=\"result_xlsx\" type=\"ExcelFile\"><location>FileSystem</location><database>chain/result.xlsx</database></connection>");
		api.component(PROJECT, "<load name=\"ToExcel\" type=\"Excel\"><connection nameref=\"result_xlsx\" /><source nameref=\"FromDatabase\" /><mode>update</mode><sheet>Totals</sheet><header>true</header></load>");
		api.component(PROJECT, "<extract name=\"FromExcel\" type=\"Excel\"><connection nameref=\"result_xlsx\" /><query>Totals</query><header>true</header></extract>");
		api.component(PROJECT, "<job name=\"default\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"ToDatabase\" /><execution type=\"load\" nameref=\"ToFile\" /><execution type=\"load\" nameref=\"ToExcel\" /></executions></job>");

		api.run(PROJECT, "jobs", "default");

		assertEquals(List.of("A|Müller; & Söhne|2|15", "B|The \"B\" Company|2|20", "X||1|7"), api.rows(PROJECT, "extracts", "FromDatabase"));
		assertEquals("""
				"Customer";"Name";"Orders";"Amount"
				"A";"Müller; & Söhne";"2";"15"
				"B";"The ""B"" Company";"2";"20"
				"X";"";"1";"7"
				""".replace("\n", "\r\n"), api.file("chain/result.csv"));
		assertEquals(List.of("A|Müller; & Söhne|2.0|15.0", "B|The \"B\" Company|2.0|20.0", "X||1.0|7.0"), api.rows(PROJECT, "extracts", "FromExcel"));
		api.run(PROJECT, "jobs", "default"); // a second run replaces, it doesn't add
		assertEquals(3, api.rows(PROJECT, "extracts", "FromDatabase").size());
	}

	@Test
	void joins() throws Exception {
		String project = "Joins";
		api.project(project);
		// equal rows, keys that look alike when they are put together, one column as the partner of two
		api.component(project, Api.table("L", "k1|k2|l", "a@b|c|1", "a|b@c|2", "a|b@c|2", "only|left|3", "same|same|4"));
		api.component(project, Api.table("R", "r1|r2|r", "a@b|c|10", "a|b@c|20", "only|right|30", "only|right|30", "same|same|40"));
		String join = """
				<transform name="J" type="TableJoin"><sources><source nameref="L" /><source nameref="R" /></sources><joins persist="%s"><join type="%s"><left nameref="L"><key nameref="k1" /><key nameref="k2" /></left>
				<right nameref="R"><key nameref="r1" /><key nameref="r2" /></right></join></joins></transform>""";
		List<String> inner = List.of("a@b|c|1|a@b|c|10", "a|b@c|2|a|b@c|20", "a|b@c|2|a|b@c|20", "same|same|4|same|same|40");
		for (String persist : List.of("false", "true")) {
			api.component(project, join.formatted(persist, "inner"));
			assertEquals(inner, api.rows(project, "transforms", "J").stream().sorted().toList(), persist);
			api.component(project, join.formatted(persist, "left outer"));
			assertEquals(5, api.rows(project, "transforms", "J").size(), persist);
			api.component(project, join.formatted(persist, "right outer"));
			assertEquals(6, api.rows(project, "transforms", "J").size(), persist); // both rows without partner, equal or not
			api.component(project, join.formatted(persist, "full"));
			assertEquals(7, api.rows(project, "transforms", "J").size(), persist);
		}
		api.component(project, join.formatted("false", "inner").replace("r2", "r1"));
		assertEquals(List.of("same|same|4|same|same|40"), api.rows(project, "transforms", "J"));
	}

	@Test
	void functions() throws Exception {
		String project = "Functions";
		api.project(project);
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>functions-test</database><mode>Embedded</mode></connection>");
		api.component(project, """
				<extract name="In" type="Relational"><connection nameref="db" /><query>select * from (values (1, 'x@y', 'z', date '1931-05-01', timestamp '2026-12-20 14:30:00', 'Wien'),
				(2, 'x', 'y@z', date '2026-12-20', timestamp '2026-12-21 14:30:00', 'WIEN')) as t("no", "a", "b", "day", "at", "city")</query></extract>""");
		String functions = """
				<transform name="Out" type="FieldTransform"><sources><source nameref="In" /></sources><functions>
				<function name="joined" type="Concatenation"><inputs><input nameref="a" /><input nameref="b" /></inputs><parameters><delimiter>/</delimiter></parameters></function>
				<function name="month" type="DateFormat"><inputs><input nameref="day" /></inputs><parameters><sourceformat>yyyy-MM-dd</sourceformat><targetformat>yyyy-MM</targetformat></parameters></function>
				<function name="hour" type="DateFormat"><inputs><input nameref="at" /></inputs><parameters><targetformat>HH:mm</targetformat></parameters></function>
				<function name="days" type="DateDuration"><inputs><input nameref="day" /><input nameref="at" /></inputs><parameters><unit>days</unit></parameters></function>
				<function name="first" type="UpperLower"><inputs><input nameref="city" /></inputs><parameters><case>firstcase</case></parameters></function>
				<function name="larger" type="Java"><inputs><input nameref="no" type="double" /><input constant="1.5" type="double" /></inputs><parameters><class>java.lang.Math</class><method>max</method></parameters></function>
				<function name="part" type="Java"><inputs><input constant="colibri" type="String" target="class" /><input nameref="no" type="int" /></inputs><parameters><class>java.lang.String</class><method>substring</method></parameters></function>
				<function name="random" type="Random"><parameters><type>int</type></parameters></function>
				</functions></transform>""";
		api.component(project, functions);
		List<String> rows = api.rows(project, "transforms", "Out");
		String text = String.join("\n", rows);
		assertEquals(2, rows.size(), text);
		for (String expected : List.of("x@y/z|1931-05|14:30|34932|Wien|1.5|olibri|", "x/y@z|2026-12|14:30|1|Wien|2|libri|")) {
			assertTrue(text.contains(expected), expected + " not in " + text);
		}
		assertTrue(rows.stream().allMatch(r -> r.matches(".*\\|\\d+(\\.0)?")), text); // the default range of Random gave nothing
	}

	@Test
	void jobsLoopsAndFailures() throws Exception {
		String project = "Jobs";
		api.project(project);
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>jobs-test</database><mode>Embedded</mode></connection>");
		api.send("PUT", "/api/etl/projects/Jobs/variables/n", "application/json", "{\"name\":\"n\",\"value\":\"0\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		api.component(project, "<extract name=\"Numbers\" type=\"Relational\"><connection nameref=\"db\" /><query>select x as \"n\" from system_range(1, 40)</query></extract>");
		api.component(project, "<extract name=\"OfN\" type=\"Relational\"><connection nameref=\"db\" /><query>select ${n} as n, x from system_range(1, ${n})</query></extract>");
		String loop = "<transform name=\"Loop\" type=\"TableLoop\"><sources><source nameref=\"OfN\" /></sources><loops><loop nameref=\"Numbers\" /></loops><parallel>%d</parallel><streaming>%s</streaming></transform>";
		for (String streaming : List.of("false", "true")) {
			for (int parallel : new int[] { 1, 4 }) {
				api.component(project, loop.formatted(parallel, streaming));
				List<String> rows = api.rows(project, "transforms", "Loop");
				assertEquals(820, rows.size(), parallel + " " + streaming);
				assertEquals(820, new java.util.HashSet<>(rows).size(), parallel + " " + streaming);
			}
		}

		// the same job twice in a sequence; a parallel job whose steps are parallel jobs
		api.component(project, "<load name=\"Setup\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query>drop table if exists runs; create table runs (id int); insert into runs values (0)</query></load>");
		api.run(project, "loads", "Setup");
		api.component(project, "<load name=\"Count\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query>insert into runs values (1)</query></load>");
		api.component(project, "<job name=\"One\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Count\" /></executions></job>");
		api.component(project, "<job name=\"Twice\" type=\"Standard\"><executions><execution type=\"job\" nameref=\"One\" /><execution type=\"job\" nameref=\"One\" /></executions></job>");
		for (int i = 1; i <= 3; i++) {
			api.component(project, "<job name=\"Inner" + i + "\" type=\"Parallel\"><executions><execution type=\"load\" nameref=\"Count\" parallel=\"true\" /><execution type=\"job\" nameref=\"One\" parallel=\"true\" /></executions></job>");
		}
		api.component(project, "<job name=\"Nested\" type=\"Parallel\"><executions><execution type=\"job\" nameref=\"Inner1\" parallel=\"true\" /><execution type=\"job\" nameref=\"Inner2\" parallel=\"true\" /><execution type=\"job\" nameref=\"Inner3\" parallel=\"true\" /></executions></job>");
		api.component(project, "<extract name=\"Runs\" type=\"Relational\"><connection nameref=\"db\" /><query>select count(*) as c from runs</query></extract>");
		api.run(project, "jobs", "Twice");
		assertEquals(List.of("3"), api.rows(project, "extracts", "Runs"));
		api.run(project, "jobs", "Nested");
		assertEquals(List.of("9"), api.rows(project, "extracts", "Runs"));

		// a failing statement, and a source that fails while a part of a file is replaced: both leave what was there
		api.component(project, "<load name=\"Bad\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query>insert into runs values (1); insert into nowhere values (1)</query></load>");
		api.fail(project, "loads", "Bad");
		assertEquals(List.of("9"), api.rows(project, "extracts", "Runs"));

		// failStatus none: the processing stops at its error, the mail that follows it runs and sees the errors
		api.component(project, "<job name=\"Processing\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"Bad\" /><execution type=\"load\" nameref=\"Count\" /></executions></job>");
		api.component(project, "<job name=\"Mail\" type=\"Groovy\"><jobscript><![CDATA[if (API.getJobState().getErrors() > 0) API.executeLoad('Count')]]></jobscript></job>");
		String nightly = "<job name=\"Nightly\" type=\"Standard\">%s<executions><execution type=\"job\" nameref=\"Processing\" /><execution type=\"job\" nameref=\"Mail\" /></executions></job>";
		api.component(project, nightly.formatted(""));
		api.fail(project, "jobs", "Nightly");
		assertEquals(List.of("9"), api.rows(project, "extracts", "Runs"));
		api.component(project, nightly.formatted("<failStatus>none</failStatus>"));
		api.fail(project, "jobs", "Nightly");
		assertEquals(List.of("10"), api.rows(project, "extracts", "Runs"));
		// a parallel step with none, whose errors are counted for its master, doesn't stop it
		api.component(project, "<job name=\"Tolerant\" type=\"Standard\"><failStatus>none</failStatus><executions><execution type=\"load\" nameref=\"Bad\" /></executions></job>");
		api.component(project, "<job name=\"Master\" type=\"Parallel\"><executions><execution type=\"job\" nameref=\"Tolerant\" parallel=\"true\" /><execution type=\"load\" nameref=\"Count\" /></executions></job>");
		api.fail(project, "jobs", "Master");
		assertEquals(List.of("11"), api.rows(project, "extracts", "Runs"));
		String before = "\"head\"\n\"1\"\n\"2\"\n";
		api.file("jobs/kept.csv", before);
		api.component(project, file("kept", "jobs/kept.csv"));
		api.component(project, "<extract name=\"Broken\" type=\"Relational\"><connection nameref=\"db\" /><query>select 10 / (3 - x) as v from system_range(1, 5)</query></extract>");
		for (String mode : List.of("insert", "update")) {
			api.component(project, "<load name=\"Replace\" type=\"File\"><connection nameref=\"kept\" /><source nameref=\"Broken\" /><mode>" + mode + "</mode><skip>1</skip></load>");
			api.fail(project, "loads", "Replace");
			assertEquals(before, api.file("jobs/kept.csv"), mode);
		}

		// rows are added to a JSON file, in its encoding, also when it has none yet; a failing source leaves it as it was
		api.component(project, "<connection name=\"json\" type=\"JsonFile\"><location>FileSystem</location><database>jobs/rows.json</database><encoding>ISO-8859-1</encoding></connection>");
		api.component(project, "<extract name=\"None\" type=\"Relational\"><connection nameref=\"db\" /><query>select 'x' as v from runs where id &lt; 0</query></extract>");
		api.component(project, "<extract name=\"One\" type=\"Relational\"><connection nameref=\"db\" /><query>select char(252) as v</query></extract>");
		String json = "<load name=\"Json\" type=\"Json\"><connection nameref=\"json\" /><source nameref=\"%s\" /><mode>%s</mode></load>";
		for (String[] run : new String[][] { { "None", "create" }, { "One", "add" }, { "One", "add" } }) {
			api.component(project, json.formatted(run[0], run[1]));
			api.run(project, "loads", "Json");
		}
		String rows = api.file("jobs/rows.json");
		assertEquals(2, new org.json.JSONObject(rows).getJSONArray("data").length(), rows);
		api.component(project, json.formatted("Broken", "add"));
		api.fail(project, "loads", "Json");
		assertEquals(rows, api.file("jobs/rows.json"));
	}

	/** The caches are streamed into PostgreSQL. One whose source breaks off isn't read by the next step; the run's other caches stay. */
	@Test
	void aCacheThatBrokeOffIsReadAgain() throws Exception {
		String project = "Broken cache";
		api.project(project);
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>broken-cache;LAZY_QUERY_EXECUTION=1</database><mode>Embedded</mode></connection>"); // so the third row fails, not the query
		api.component(project, "<load name=\"Setup\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query>create table t (id int, d int); insert into t values (1, 1), (2, 1), (3, 0), (4, 1); create sequence s</query></load>");
		api.component(project, "<load name=\"Repair\" type=\"RelationalSQL\"><connection nameref=\"db\" /><query>update t set d = 1</query></load>");
		api.component(project, "<extract name=\"Source\" type=\"Relational\"><connection nameref=\"db\" /><query>select id as \"id\", 10 / d as \"v\" from t</query><cache>disk</cache></extract>");
		api.component(project, "<extract name=\"Once\" type=\"Relational\"><connection nameref=\"db\" /><query>select next value for s as \"n\"</query><cache>disk</cache></extract>");
		StringBuilder steps = new StringBuilder();
		for (String[] load : new String[][] { { "Once", "n1" }, { "Source", "v1" }, { "Repair", null }, { "Source", "v2" }, { "Source", "v3" }, { "Once", "n2" } }) {
			if (load[1] != null) {
				api.component(project, "<load name=\"" + load[1] + "\" type=\"Relational\"><connection nameref=\"db\" /><source nameref=\"" + load[0] + "\" /><mode>create</mode><table name=\"" + load[1] + "\" /></load>");
				api.component(project, "<extract name=\"" + load[1] + "\" type=\"Relational\"><connection nameref=\"db\" /><query>select * from \"" + load[1] + "\" order by 1</query></extract>");
			}
			steps.append("<execution type=\"load\" nameref=\"").append(load[1] == null ? load[0] : load[1]).append("\" />");
		}
		api.component(project, "<job name=\"Job\" type=\"Standard\"><failStatus>none</failStatus><executions>" + steps + "</executions></job>");
		api.run(project, "loads", "Setup");
		api.fail(project, "jobs", "Job");
		for (String table : List.of("v2", "v3")) {
			assertEquals(List.of("1|10", "2|10", "3|10", "4|10"), api.rows(project, "extracts", table), table);
		}
		assertEquals(List.of("1"), api.rows(project, "extracts", "n1"));
		assertEquals(List.of("1"), api.rows(project, "extracts", "n2")); // its cache was still there
	}

	/** Update empties a large table with truncate, and with delete where that isn't the same or isn't possible. */
	@Test
	void updateEmptiesAPostgresTable() throws Exception {
		String project = "Truncate";
		String port = org.eclipse.microprofile.config.ConfigProvider.getConfig().getValue("colibri.pg.port", String.class);
		api.project(project);
		api.component(project, "<connection name=\"pg\" type=\"Postgresql\"><host>localhost</host><port>" + port + "</port><database>colibri</database><user>postgres</user><password>test</password></connection>");
		api.component(project, Api.table("In", "n", "1", "2"));
		api.component(project, "<load name=\"Load\" type=\"Relational\"><connection nameref=\"pg\" /><source nameref=\"In\" /><mode>update</mode><table name=\"t\" schema=\"emptied\" /></load>");
		try (var c = java.sql.DriverManager.getConnection("jdbc:postgresql://localhost:" + port + "/colibri", "postgres", "test"); var s = c.createStatement()) {
			s.execute("create schema emptied");
			for (String[] kind : new String[][] { { "plain", "" }, { "small", "delete from emptied.t where n::int > 100" },
					{ "trigger", "create table emptied.gone (n text); create function emptied.log() returns trigger language plpgsql as 'begin insert into emptied.gone values (old.n); return old; end';"
							+ " create trigger log after delete on emptied.t for each row execute function emptied.log()" },
					{ "referenced", "alter table emptied.t add primary key (n); create table emptied.child (n text references emptied.t)" },
					{ "read", "" } }) {
				s.execute("drop table if exists emptied.t cascade; create table emptied.t (n text); insert into emptied.t select x from generate_series(1, 50000) x; " + kind[1]);
				if (kind[0].equals("small")) {
					s.execute("vacuum full emptied.t");
				}
				long before = number(s, "select pg_relation_filenode('emptied.t')");
				if (kind[0].equals("read")) {
					c.setAutoCommit(false);
					number(s, "select count(*) from emptied.t"); // holds the table until this transaction ends
				}
				api.run(project, "loads", "Load");
				assertEquals(2, number(s, "select count(*) from emptied.t"), kind[0]);
				assertEquals(kind[0].equals("plain"), before != number(s, "select pg_relation_filenode('emptied.t')"), kind[0] + ": truncated");
			}
			c.commit();
			assertEquals(50000, number(s, "select count(*) from emptied.gone"));
		}
	}

	/** The load fails anyway, but before it has emptied the table; in colibri's PostgreSQL, whose rows come by COPY, too. */
	@Test
	void aColumnTheTableDoesNotHaveLeavesItsRows() throws Exception {
		String project = "Missing column";
		String port = org.eclipse.microprofile.config.ConfigProvider.getConfig().getValue("colibri.pg.port", String.class);
		api.project(project);
		api.component(project, "<connection name=\"pg\" type=\"Postgresql\"><host>localhost</host><port>" + port + "</port><database>colibri</database><user>postgres</user><password>test</password></connection>");
		api.component(project, Api.table("In", "n|added", "1|x"));
		api.component(project, "<load name=\"Load\" type=\"Relational\"><connection nameref=\"pg\" /><source nameref=\"In\" /><mode>update</mode><table name=\"t\" schema=\"kept\" /></load>");
		try (var c = java.sql.DriverManager.getConnection("jdbc:postgresql://localhost:" + port + "/colibri", "postgres", "test"); var s = c.createStatement()) {
			s.execute("create schema kept; create table kept.t (n text); insert into kept.t values ('old')");
			String reason = api.fail(project, "loads", "Load");
			assertTrue(reason.contains("'added'"), reason);
			assertEquals(1, number(s, "select count(*) from kept.t where n = 'old'"));
		}
	}

	private static long number(java.sql.Statement s, String query) throws java.sql.SQLException {
		try (var r = s.executeQuery(query)) {
			r.next();
			return r.getLong(1);
		}
	}

	@Test
	void aProjectComesBackFromItsBackupUnchanged() throws Exception {
		String project = "Round trip";
		api.project(project);
		api.component(project, file("source", "roundtrip/ä b.csv"));
		api.component(project, "<extract name=\"Rows\" type=\"File\"><connection nameref=\"source\" /><query>select * from \"source\" where \"a\" &lt; '5' and 'ü&amp;' = 'ü&amp;'</query></extract>");
		byte[] first = api.send("GET", "/api/etl/projects/" + Api.encode(project) + "/backup", "application/json", null);
		api.send("DELETE", "/api/etl/projects/" + Api.encode(project), "application/json", null);
		api.send("PUT", "/api/etl/projects/" + Api.encode(project) + "/backup", "application/octet-stream", first);
		JsonNode restored = api.get("/api/etl/projects/" + Api.encode(project));
		assertEquals("/ETL/project/edit.xhtml?id=" + restored.path("id").asLong(), restored.path("editor").asText());
		byte[] second = api.send("GET", "/api/etl/projects/" + Api.encode(project) + "/backup", "application/json", null);
		assertEquals(Api.unzip(first), Api.unzip(second));
		assertArrayEquals(new int[] { 1, 1 }, new int[] { api.get("/api/etl/projects/" + Api.encode(project)).path("components").path("connections").asInt(),
				api.get("/api/etl/projects/" + Api.encode(project)).path("components").path("extracts").asInt() });
	}

	/** Two connections of one name: the restore and the validation refuse the file, the stored project stays as it is. */
	/** A component whose type colibri no longer has (Rule, removed 2026-12-30) doesn't disturb the rest of its project. */
	@Test
	void aProjectWithARemovedTypeStillWorks() throws Exception {
		String project = "Removed type";
		api.project(project);
		api.component(project, Api.table("Rows", "a", "1"));
		api.component(project, file("out", "removedtype.csv"));
		api.component(project, "<load name=\"Good\" type=\"File\"><connection nameref=\"out\" /><source nameref=\"Rows\" /><mode>create</mode></load>");
		api.component(project, "<load name=\"Gone\" type=\"File\"><connection nameref=\"out\" /><source nameref=\"Rows\" /><mode>create</mode></load>");
		api.component(project, "<job name=\"J\" type=\"Groovy\"><jobscript><![CDATA[//API.executeLoad('Gone')\nAPI.executeLoad('Good')]]></jobscript></job>");
		String backup = "/api/etl/projects/" + Api.encode(project) + "/backup";
		String xml = Api.unzip(api.send("GET", backup, "application/json", null));
		int tag = xml.lastIndexOf("<load", xml.indexOf("name=\"Gone\""));
		String old = xml.substring(0, tag) + xml.substring(tag).replaceFirst("type=\"File\"", "type=\"Rule\"");
		api.send("PUT", backup, "application/octet-stream", Api.zip(old));
		api.run(project, "jobs", "J");
		assertTrue(Api.unzip(api.send("GET", backup, "application/json", null)).contains("type=\"Rule\""));
		JsonNode gone = api.post("/api/etl/executions", Map.of("project", project, "scope", "loads", "name", "Gone", "wait", true, "timeout", 60));
		assertEquals("Invalid", gone.path("status").asText(), gone::toString);
		assertTrue(gone.path("firstError").asText().contains("Load type Rule not found"), gone::toString);
		// it has ended: nothing to stop
		JsonNode stopped = api.post("/api/etl/executions/stop", Map.of());
		for (JsonNode execution : stopped) {
			assertNotEquals(gone.path("id").asLong(), execution.path("id").asLong(), stopped::toString);
		}
	}

	@Test
	void aFileWithTwoConnectionsOfOneNameIsRefused() throws Exception {
		String project = "Same name";
		String path = "/api/etl/projects/" + Api.encode(project);
		api.project(project);
		api.component(project, file("source", "samename/first.csv"));
		byte[] before = api.send("GET", path + "/backup", "application/json", null);
		String xml = Api.unzip(before);
		int start = xml.indexOf("<connection ");
		int end = xml.indexOf("</connection>") + "</connection>".length();
		String second = xml.substring(start, end).replace("first.csv", "second.csv");
		for (String name : List.of("source", "SOURCE")) {
			String twice = xml.substring(0, end) + second.replace("name=\"source\"", "name=\"" + name + "\"") + xml.substring(end);
			assertEquals(409, api.status("PUT", path + "/backup", "application/octet-stream", Api.zip(twice)));
			assertEquals(409, api.status("POST", path + "/validate", "application/xml", twice.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		}
		assertEquals(xml, Api.unzip(api.send("GET", path + "/backup", "application/json", null)));
		assertEquals(409, api.status("PUT", path + "/connections/SOURCE", "application/xml", file("SOURCE", "samename/second.csv").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		api.send("POST", path + "/validate", "application/xml", xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	/** Two connections of one name from before the names were checked: no call guesses, the id says which one goes. */
	@Test
	void ofTwoComponentsOfOneNameTheIdTellsWhich() throws Exception {
		String project = "Namesakes";
		String path = "/api/etl/projects/" + project + "/connections/";
		api.project(project);
		api.component(project, file("first", "namesakes/a.csv"));
		api.component(project, file("second", "namesakes/b.csv"));
		api.component(project, "<extract name=\"Rows\" type=\"File\"><connection nameref=\"first\" /></extract>");
		long keep = api.get(path + "first").path("id").asLong();
		long go = api.get(path + "second").path("id").asLong();
		assertEquals(404, api.status("DELETE", path + "first?id=" + go, "application/json", null));
		assertEquals(404, api.status("POST", path + "first/rename?id=" + go, "application/json", "{\"newName\": \"x\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().run(() -> entityManager
				.createNativeQuery("update component set name = 'first', xml_native = xmlparse(document replace(xml_native::text, '\"second\"', '\"first\"')) where id = " + go)
				.executeUpdate());
		assertEquals(409, api.status("GET", path + "first", "application/json", null));
		assertEquals(409, api.status("DELETE", path + "first?force=true", "application/json", null));
		api.send("POST", path + "first/rename?id=" + go, "application/json", "{\"newName\": \"other\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertEquals(keep, api.get(path + "first").path("id").asLong());
		io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().run(() -> entityManager
				.createNativeQuery("update component set name = 'first', xml_native = xmlparse(document replace(xml_native::text, '\"other\"', '\"first\"')) where id = " + go)
				.executeUpdate());
		api.send("DELETE", path + "first?id=" + go, "application/json", null); // the extract still has its connection
		assertEquals(keep, api.get(path + "first").path("id").asLong());
		assertTrue(api.get(path + "first").path("xml").asText().contains("a.csv"));
		assertEquals(409, api.status("DELETE", path + "first", "application/json", null)); // referred to, and registered in the engine
	}

	/** A mistake in what is read is told to the caller, not answered as a server error. */
	@Test
	void aWronglyConfiguredReadIsRefused() throws Exception {
		api.project("Misconfigured");
		String xml = "<extract name=\"x\" type=\"Relational\"><connection nameref=\"missing\" /><query>select 1</query></extract>";
		for (String wrong : List.of(xml, xml.replace("Relational", "NoSuchType"))) {
			byte[] body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(java.util.Map.of("xml", wrong));
			assertEquals(409, api.status("POST", "/api/etl/projects/Misconfigured/adhoc/data", "application/json", body), wrong);
		}
	}

	/** The Jasper load inside the application: expressions compiled at runtime, a table over a second source, an SVG logo, a PDF. */
	@Test
	void aReportBecomesAPdf() throws Exception {
		String project = "Reports";
		api.project(project);
		java.nio.file.Path logo = java.nio.file.Files.createTempFile("logo", ".svg");
		java.nio.file.Files.writeString(logo, "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"50\"><rect width=\"100\" height=\"50\" fill=\"#c03020\"/></svg>");
		String template = """
				<jasperReport name="Invoice" pageWidth="595" pageHeight="842" columnWidth="555" leftMargin="20" rightMargin="20" topMargin="20" bottomMargin="20">
				<style name="bold" default="true" fontSize="10.0" bold="true" pdfFontName="Helvetica-Bold"/>
				<dataset name="Lines"><field name="Item" class="java.lang.String"/><field name="Amount" class="java.lang.String"/>
				<variable name="Total" class="java.lang.Double" calculation="Sum"><expression><![CDATA[Double.parseDouble($F{Amount})]]></expression></variable></dataset>
				<parameter name="Lines" class="java.util.List"/><field name="Customer" class="java.lang.String"/>
				<title height="150">
				<element kind="image" x="0" y="0" width="100" height="50"><expression><![CDATA["%s"]]></expression></element>
				<element kind="textField" x="200" y="0" width="300" height="20"><expression><![CDATA["Invoice for " + $F{Customer}]]></expression></element>
				<element kind="component" x="0" y="60" width="300" height="60"><component kind="table">
				<datasetRun subDataset="Lines"><dataSourceExpression><![CDATA[new net.sf.jasperreports.engine.data.JRMapCollectionDataSource($P{Lines})]]></dataSourceExpression></datasetRun>
				<column kind="single" width="150"><tableFooter height="20"/><detailCell height="20"><element kind="textField" x="0" y="0" width="150" height="20"><expression><![CDATA[$F{Item}]]></expression></element></detailCell></column>
				<column kind="single" width="150"><tableFooter height="20"><element kind="textField" x="0" y="0" width="150" height="20" pattern="#,##0.00"><expression><![CDATA[$V{Total}]]></expression></element></tableFooter>
				<detailCell height="20"><element kind="textField" x="0" y="0" width="150" height="20"><expression><![CDATA[$F{Amount}]]></expression></element></detailCell></column>
				</component></element></title></jasperReport>""".formatted(logo);
		api.component(project, Api.table("Head", "Customer", "Müller"));
		api.component(project, Api.table("Rows", "Item|Amount", "Ticket|1000.5", "Fee|234"));
		api.component(project, "<connection name=\"pdf\" type=\"BinaryFile\"><location>FileSystem</location><database>reports/invoice.pdf</database></connection>");
		String load = """
				<load name="Report" type="Jasper"><connection nameref="pdf" /><sources><source nameref="Head" /><source nameref="Rows" alias="Lines" /></sources>
				<firstSourceIsMain>true</firstSourceIsMain><report>%s</report><cacheReport>true</cacheReport><language>de</language><country>DE</country></load>""";
		// stored as the editor stores it: escaped once more inside the XML
		java.util.function.UnaryOperator<String> stored = org.apache.commons.text.StringEscapeUtils::escapeXml10;
		api.component(project, load.formatted(stored.apply(stored.apply(template))));
		api.run(project, "loads", "Report");
		byte[] pdf = api.send("GET", "/api/etl/files/reports/invoice.pdf", "application/octet-stream", null);
		try (org.apache.pdfbox.pdmodel.PDDocument document = org.apache.pdfbox.Loader.loadPDF(pdf)) {
			String text = new org.apache.pdfbox.text.PDFTextStripper().getText(document);
			for (String part : List.of("Invoice for Müller", "Ticket", "1000.5", "Fee", "1.234,50")) {
				assertTrue(text.contains(part), text);
			}
			assertEquals(0xc03020, new org.apache.pdfbox.rendering.PDFRenderer(document).renderImage(0).getRGB(60, 40) & 0xffffff); // the logo
		} finally {
			java.nio.file.Files.delete(logo);
		}

		// a template of version 6 says what to do
		String old = template.replace("<jasperReport ", "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" ");
		api.component(project, load.formatted(stored.apply(stored.apply(old))));
		String log = api.fail(project, "loads", "Report");
		assertTrue(log.contains("Jaspersoft Studio 7"), log);
	}
}
