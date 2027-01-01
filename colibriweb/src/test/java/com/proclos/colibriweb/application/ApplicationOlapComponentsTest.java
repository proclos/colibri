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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/** The extract CubeView, the connection ColibriModel, and the script APIs OLAP, DRILL and PROJECT. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationOlapComponentsTest {

	@TestHTTPResource("/")
	URL root;
	@Inject
	EntityManager manager;
	private Api api;

	@BeforeEach
	void api() {
		api = new Api(root);
	}

	private static String tree(String name) {
		return "<transform name=\"" + name + "Tree\" type=\"TreePC\"><sources><source nameref=\"" + name + "\" /></sources><target><parent><input nameref=\"parent\" /></parent>"
				+ "<child><input nameref=\"element\" /></child><attributes><attribute name=\"Label\"><input nameref=\"label\" /></attribute></attributes></target></transform>";
	}

	private static String dimension(String name) {
		return "<load name=\"" + name + "\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"" + name + "Tree\" /><dimension name=\"" + name
				+ "\"><elements mode=\"update\" /><consolidations mode=\"update\" /><attributes mode=\"update\" /></dimension></load>";
	}

	/** Cube Sales: Product (All: P1, P2) x Month (Year: Jan, Feb) x Kind (Both: Plan, Actual). */
	private void cube(String project, String database) throws Exception {
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>" + database + "</database></connection>");
		api.component(project, Api.table("Product", "element|parent|label", "All||Everything", "P1|All|Größe", "P2|All|Second"));
		api.component(project, Api.table("Month", "element|parent|label", "Year||2026", "Jan|Year|January", "Feb|Year|February"));
		api.component(project, Api.table("Kind", "element|parent|label", "Both||Both", "Plan|Both|Plan", "Actual|Both|Actual"));
		for (String d : List.of("Product", "Month", "Kind")) {
			api.component(project, tree(d));
			api.component(project, dimension(d));
			api.run(project, "loads", d);
		}
		api.component(project, Api.table("Facts", "Product|Month|Kind|Value", "P1|Jan|Plan|1234.5", "P1|Feb|Plan|2", "P2|Jan|Plan|3", "P1|Jan|Actual|100", "P2|Feb|Actual|7"));
		api.component(project, "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Sales\" /></load>");
		api.run(project, "loads", "Sales");
	}

	private static String selection(String dimension, String... elements) {
		StringBuilder xml = new StringBuilder("<dimension name=\"" + dimension + "\">");
		for (String e : elements) {
			xml.append(e.startsWith("+") ? "<e open=\"children\">" + e.substring(1) + "</e>" : "<e>" + e + "</e>");
		}
		return xml.append("<expansions /></dimension>").toString();
	}

	/** The project with a View: Kind in the filter, Month in the columns, Product in the rows. */
	private void view(String project, String name, String filter) throws Exception {
		String xml = Api.unzip(api.send("GET", "/api/etl/projects/" + project + "/backup", "application/json", null));
		String view = "<view layout=\"2\" name=\"" + name + "\" type=\"Sales\" rowSum=\"NONE\" breakLines=\"false\" language=\"en\" numberFormat=\"#,##0.00\" zeroSuppression=\"true\" zeroSupMode=\"BOTH\" maxRows=\"0\" drillthroughEnabled=\"false\">"
				+ "<filters>" + selection("Kind", filter).replace("<e>", "<e active=\"true\">") + "</filters><passive /><columns>" + selection("Month", "Year\\Jan", "Year\\Feb", "Year") + "</columns><rows>"
				+ selection("Product", "+All") + "</rows><access /></view>";
		int at = xml.lastIndexOf("</connection>"); // of the part <olap>
		String olap = xml.substring(xml.lastIndexOf("<connection ", at), at);
		String with = olap.contains("<views />") ? olap.replace("<views />", "<views>" + view + "</views>") : olap.contains("<views>") ? olap.replace("<views>", "<views>" + view) : olap + "<views>" + view + "</views>";
		api.send("PUT", "/api/etl/projects/" + project + "/backup", "application/octet-stream", Api.zip(xml.replace(olap, with)));
	}

	private List<String> view(String project, String options) throws Exception {
		api.component(project, "<extract name=\"V\" type=\"CubeView\">" + options + "</extract>");
		return api.rows(project, "extracts", "V");
	}

	@Test
	void aViewAsRows() throws Exception {
		String project = "CubeViews";
		cube(project, "CubeViewTest");
		view(project, "Regions", "Both\\Plan");
		String rows = "<view>Regions</view><ommitColumnHeader>true</ommitColumnHeader>";
		String english = "<language>en</language>";
		List<String> plan = List.of("All|1,237.50|2.00|1,239.50", "P1|1,234.50|2.00|1,236.50", "P2|3.00|0.00|3.00");
		assertEquals(plan, view(project, "<view>Regions</view>" + english + "<ommitColumnHeader>true</ommitColumnHeader>"));
		assertEquals(plan, view(project, rows)); // the View's language
		assertEquals("All|1.237,50|2,00|1.239,50", view(project, rows + "<language>de</language>").get(0));
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("update component set language = null where dtype = 101 and name = 'Regions'").executeUpdate());
		assertEquals("All|1.237,50|2,00|1.239,50", view(project, rows).get(0)); // neither has one: the installation's
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("update component set language = 'en' where dtype = 101 and name = 'Regions'").executeUpdate());
		// without the option the column headers are a row, too
		List<String> withHeader = new ArrayList<>(List.of("|Jan|Feb|Year"));
		withHeader.addAll(plan);
		assertEquals(withHeader, view(project, "<view>Regions</view>" + english));
		assertEquals(List.of("1,237.50|2.00|1,239.50", "1,234.50|2.00|1,236.50", "3.00|0.00|3.00"),
				view(project, "<view>Regions</view>" + english + "<ommitColumnHeader>true</ommitColumnHeader><ommitRowHeader>true</ommitRowHeader>"));
		// another filter element and format; several elements at once
		String filter = "<view>Regions</view><filter><dimension name=\"Kind\" element=\"%s\" /></filter>" + english + "<ommitColumnHeader>true</ommitColumnHeader>";
		assertEquals(List.of("All|100.00|7.00|107.00", "P1|100.00|0.00|100.00", "P2|0.00|7.00|7.00"), view(project, filter.formatted("Actual")));
		assertEquals("All|1,337.50|9.00|1,346.50", view(project, filter.formatted("*[Plan|Actual]")).get(0));
		assertEquals("All|1237.5|2.0|1239.5", view(project, "<view>Regions</view><numberFormat>0.0</numberFormat>" + english + "<ommitColumnHeader>true</ommitColumnHeader>").get(0));
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("update component set numberformat = '0.000' where dtype = 101 and name = 'Regions'").executeUpdate());
		assertEquals("All|1237.500|2.000|1239.500", view(project, "<view>Regions</view>" + english + "<ommitColumnHeader>true</ommitColumnHeader>").get(0)); // the View's
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("update component set numberformat = '#,##0.00' where dtype = 101 and name = 'Regions'").executeUpdate());
		// a dashboard's view of the same name is another one; two saved ones can't be told apart
		long view = api.get("/api/olap/views?project=" + project).path("items").path(0).path("id").asLong();
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("insert into component (id, version, dtype, name, project_id, connection_id, type, active) "
				+ "select -1, 0, 111, name, project_id, connection_id, type, true from component where id = " + view).executeUpdate());
		assertEquals(plan, view(project, "<view>Regions</view>" + english + "<ommitColumnHeader>true</ommitColumnHeader>"));
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("update component set dtype = 101 where id = -1").executeUpdate());
		assertEquals(409, api.status("PUT", "/api/etl/projects/" + project + "/extracts/V", "application/xml", ("<extract name=\"V\" type=\"CubeView\">" + rows + "</extract>").getBytes()));
		QuarkusTransaction.requiringNew().run(() -> manager.createNativeQuery("delete from component where id = -1").executeUpdate());
		// what isn't there: the missing view is refused when the extract is saved, the rest when it runs
		assertEquals(409, api.status("PUT", "/api/etl/projects/" + project + "/extracts/V", "application/xml", "<extract name=\"V\" type=\"CubeView\"><view>Nope</view></extract>".getBytes()));
		api.component(project, "<connection name=\"out\" type=\"File\"><location>FileSystem</location><database>cubeview/out.csv</database><header>true</header><delimiter>;</delimiter></connection>");
		api.component(project, "<load name=\"L\" type=\"File\"><connection nameref=\"out\" /><source nameref=\"V\" /><mode>create</mode></load>");
		api.file("cubeview/out.csv", "before");
		for (String[] wrong : new String[][] { { filter.formatted("Nothing"), "Nothing" }, { filter.formatted("Plan").replace("Kind", "Sort"), "Sort" } }) {
			api.component(project, "<extract name=\"V\" type=\"CubeView\">" + wrong[0] + "</extract>");
			String log = api.fail(project, "loads", "L");
			assertTrue(log.contains(wrong[1]), log);
		}
	}

	/** The function OlapData: one cell per row, consolidated ones too; what isn't there is a warning and an empty value. */
	@Test
	void cellsForRows() throws Exception {
		String project = "OlapDataCells";
		cube(project, "OlapDataTest");
		api.component(project, Api.table("Cells", "p|m", "P1|Jan", "P2|Feb", "All|Year", "nope|Jan"));
		String transform = "<transform name=\"T\" type=\"FieldTransform\"><sources><source nameref=\"Cells\" /></sources><functions><function name=\"plan\" type=\"OlapData\"><inputs><input nameref=\"p\" /><input nameref=\"m\" />%s</inputs>"
				+ "<parameters><connection>olap</connection><cube>%s</cube></parameters></function></functions></transform>";
		api.component(project, transform.formatted("<input constant=\"Plan\" />", "Sales"));
		assertEquals(List.of("P1|Jan|1234.5", "P2|Feb|0", "All|Year|1239.5", "nope|Jan|"), api.rows(project, "transforms", "T"));
		api.component(project, transform.formatted("", "Sales")); // a dimension without an element
		assertEquals("P1|Jan|", api.rows(project, "transforms", "T").getFirst());
	}

	private static String job(String script) {
		return "<job name=\"J\" type=\"Groovy\"><jobscript><![CDATA[" + script + "]]></jobscript></job>";
	}

	/** Runs the script; the lines it logged with {@code say}, numbered as the log keeps equal lines only once. */
	private List<String> said(String project, String script) throws Exception {
		api.component(project, job("n = 0; say = { LOG.info('SAID ' + (++n) + ' ' + it) }\n" + script));
		JsonNode run = api.run(project, "jobs", "J");
		List<String> lines = new ArrayList<>();
		for (JsonNode m : api.get("/api/etl/executions/" + run.path("id").asLong() + "/log?level=INFO").path("items")) {
			if (m.path("message").asText().startsWith("SAID ")) {
				lines.add(m.path("message").asText().strip().replaceFirst("SAID \\d+ ", ""));
			}
		}
		return lines;
	}

	@Test
	void olapFromScripts() throws Exception {
		String project = "OlapScripts";
		cube(project, "OlapScriptsTest");
		assertEquals(List.of("1234.5", "1346.5", "P1", "P2", "null", "OlapScriptsTest"), said(project, """
				say(OLAP.data('olap', 'Sales', ['P1', 'Jan', 'Plan'] as String[]))
				say(OLAP.data('olap', 'Sales', ['All', 'Year', 'Both'] as String[]))
				e = OLAP.getElementByName('olap', 'Product', 'P1'); say(e.getName())
				id = OLAP.getElementByName('olap', 'Product', 'P2').getId() as int; say(OLAP.getElementById('olap', 'Product', id).getName())
				say(OLAP.getElementByName('olap', 'Product', 'none'))
				say(OLAP.getDatabase('olap').getName())
				"""));
		// a new name keeps the values
		assertEquals(List.of("1234.5", "3.0"), said(project, """
				OLAP.erename('olap', 'Product', 'P1', 'New')
				OLAP.erename('olap', 'Product', ['P2', 'All'] as String[], ['Zwei', 'All'] as String[])
				say(OLAP.data('olap', 'Sales', ['New', 'Jan', 'Plan'] as String[])); say(OLAP.data('olap', 'Sales', ['Zwei', 'Jan', 'Plan'] as String[]))
				"""));
		for (String[] wrong : new String[][] { { "OLAP.data('olap', 'Nope', ['a'] as String[])", "Cube Nope does not exist" }, { "OLAP.data('olap', 'Sales', ['New', 'Jan'] as String[])", "Number of dimensions" },
				{ "OLAP.data('olap', 'Sales', ['New', 'Jan', 'x'] as String[])", "Element x does not exist" }, { "OLAP.getElementByName('olap', 'Nope', 'a')", "Dimension Nope does not exist" },
				{ "OLAP.getDatabase('nope')", "nope" }, { "OLAP.clearCube('olap', 'Nope')", "Cube Nope not found" }, { "OLAP.erename('olap', 'Product', 'Zwei', 'New')", "New" } }) {
			api.component(project, job(wrong[0]));
			String log = api.fail(project, "jobs", "J");
			assertTrue(log.contains(wrong[1]), wrong[0] + ": " + log);
		}
		// a missing element is only a warning when the script says so
		assertEquals(List.of("null"), said(project, "OLAP.setLogLevel('WARN'); say(OLAP.data('olap', 'Sales', ['x', 'Jan', 'Plan'] as String[]))"));
	}

	@Test
	void databasesSavedAndRestored() throws Exception {
		String project = "OlapBackups";
		cube(project, "OlapBackupsTest");
		api.file("olapbackups/readme.txt", "x");
		api.component(project, "<connection name=\"dir\" type=\"Directory\"><location>FileSystem</location><database>olapbackups</database></connection>");
		String value = "say(OLAP.data('olap', 'Sales', ['P1', 'Jan', 'Plan'] as String[]))\n";
		assertEquals(List.of("true", "0.0", "true", "1234.5"), said(project, """
				say(OLAP.backupDatabase('olap', 'OlapBackupsTest', 'dir'))
				OLAP.clearCube('olap', 'Sales')
				""" + value + "say(OLAP.restoreDatabase('olap', 'OlapBackupsTest', 'dir'))\n" + value));
		// all databases: those changed since their last backup
		assertEquals(List.of("1234.5"), said(project, "OLAP.backupDatabases('olap', 'dir', false); OLAP.clearCube('olap', 'Sales'); OLAP.restoreDatabases('olap', 'dir')\n" + value));
		for (String wrong : List.of("OLAP.backupDatabase('olap', 'NoSuchDatabase', 'dir')", "OLAP.restoreDatabase('olap', 'NoSuchDatabase', 'dir')", "OLAP.restoreDatabases('olap', 'nodir')")) {
			api.component(project, job(wrong));
			String log = api.fail(project, "jobs", "J");
			assertTrue(log.contains("NoSuchDatabase") || log.contains("nodir"), wrong + ": " + log);
		}
	}

	@Test
	void currencies() throws Exception {
		String project = "Currency";
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>CurrencyTest</database></connection>");
		api.component(project, Api.table("Time", "element|parent|label", "2026-12-30||x"));
		api.component(project, Api.table("Currencies", "element|parent|label", "USD||x", "CHF||x", "XXX||x"));
		for (String d : List.of("Time", "Currencies")) {
			api.component(project, tree(d));
			api.component(project, dimension(d));
			api.run(project, "loads", d);
		}
		api.component(project, Api.table("Facts", "Time|Currencies|Value", "2026-12-30|USD|1.25", "2026-12-30|CHF|0.5"));
		api.component(project, "<load name=\"Rates\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Rates\" /></load>");
		api.run(project, "loads", "Rates");
		assertEquals(List.of("12.5", "8.0", "4.0", "10.0", "10.0"), said(project, """
				c = { from, to -> OLAP.convertCurrency('olap', 'Rates', '2026-12-30', from, to, 10d) }
				say(c('EUR', 'USD')); say(c('USD', 'EUR')); say(c('USD', 'CHF')); say(c('EUR', 'EUR')); say(c('CHF', 'CHF'))
				"""));
		for (String[] wrong : new String[][] { { "'2026-12-30', 'EUR', 'GBP'", "GBP" }, { "'2025-01-01', 'EUR', 'USD'", "2025-01-01" }, { "'2026-12-30', 'XXX', 'EUR'", "XXX" }, { "'2026-12-30', 'EUR', 'XXX'", "XXX" } }) {
			api.component(project, job("OLAP.convertCurrency('olap', 'Rates', " + wrong[0] + ", 10d)"));
			String log = api.fail(project, "jobs", "J");
			assertTrue(log.contains(wrong[1]), wrong[0] + ": " + log);
		}
	}

	@Test
	void theProjectsSettings() throws Exception {
		api.project("Settings");
		assertEquals(List.of("Settings", "null", "null"), said("Settings", "say(PROJECT.getName()); say(PROJECT.getContactOnError()); say(PROJECT.getContactPerson())"));
		QuarkusTransaction.requiringNew().run(() -> manager.createQuery("update Project set contactOnError = ' a@example.invalid ', contactPerson = 'Größe' where name = 'Settings'").executeUpdate());
		assertEquals(List.of("a@example.invalid", "Größe"), said("Settings", "say(PROJECT.getContactOnError()); say(PROJECT.getContactPerson())"));
	}

	/** colibri's own database, read only. */
	@Test
	void theOwnDatabase() throws Exception {
		String project = "Model";
		api.project(project);
		api.component(project, "<connection name=\"model\" type=\"ColibriModel\" />");
		api.component(project, "<extract name=\"Projects\" type=\"Relational\"><connection nameref=\"model\" /><query>select name from project where name = 'Model'</query></extract>");
		assertEquals(List.of("Model"), api.rows(project, "extracts", "Projects"));
		api.component(project, "<load name=\"Write\" type=\"RelationalSQL\"><connection nameref=\"model\" /><query>update project set description = 'written' where name = 'Model'</query></load>");
		String log = api.fail(project, "loads", "Write");
		assertTrue(log.contains("read-only"), log);
		assertEquals("", api.get("/api/etl/projects/Model").path("description").asText("").replace("null", ""));
	}

	/** The drill-through table of a cube load, emptied and dropped by a script. */
	@Test
	void drillthroughFromScripts() throws Exception {
		String project = "Drills";
		cube(project, "DrillsTest");
		api.component(project, "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Sales\"><drillthrough ids=\"true\" schemaname=\"DrillsTest\" tablename=\"Sales\" /></cube></load>");
		api.run(project, "loads", "Sales");
		api.component(project, "<connection name=\"drill\" type=\"ColibriDrill\" />");
		api.component(project, "<extract name=\"Rows\" type=\"Relational\"><connection nameref=\"drill\" /><query>select count(*) from \"DrillsTest\".\"Sales\"</query></extract>");
		assertEquals(5, drillRows(project));
		said(project, "DRILL.clearDrillthroughData('DrillsTest', 'Sales')");
		assertEquals(0, drillRows(project));
		api.component(project, job("DRILL.clearDrillthroughData('DrillsTest', 'Nope')"));
		assertTrue(api.fail(project, "jobs", "J").contains("Nope"));
		// a store that passes requests on, then both removed
		said(project, "DRILL.createDistributedStore('DrillsTest.Sales_All', 'Month', 'Label')");
		assertTrue(stores().contains("DrillsTest.Sales_All"), stores());
		said(project, "DRILL.removeDrillthrough('DrillsTest.Sales_All'); DRILL.removeDrillthrough('DrillsTest.Sales')");
		assertFalse(stores().contains("DrillsTest.Sales"), stores());
		assertTrue(api.fail(project, "extracts", "Rows").contains("does not exist")); // the table went with it
	}

	private String stores() throws Exception {
		return api.get("/api/etl/datastores").toString();
	}

	private long drillRows(String project) throws Exception {
		return Long.parseLong(api.rows(project, "extracts", "Rows").get(0));
	}
}
