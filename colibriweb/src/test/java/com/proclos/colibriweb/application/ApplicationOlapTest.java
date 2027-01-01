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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.tags.StarterFavorites;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/** Dimension and cube loads in their modes and the sample projects, against a fluxolap server, read back as KJUB and ETL read them. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationOlapTest {

	private static final String PROJECT = "Cubes";

	@TestHTTPResource("/")
	URL root;

	@Inject
	EntityManager manager;

	@jakarta.inject.Inject
	com.proclos.colibriweb.system.ColibriStoreManager stores;

	private Api api;

	@BeforeEach
	void api() {
		api = new Api(root);
	}

	private static String tree(String name) {
		return "<transform name=\"" + name + "Tree\" type=\"TreePC\"><sources><source nameref=\"" + name + "\" /></sources><target><parent><input nameref=\"parent\" /></parent>"
				+ "<child><input nameref=\"element\" /></child><weight><input nameref=\"weight\" /></weight><attributes><attribute name=\"Name\" type=\"string\"><input nameref=\"label\" /></attribute></attributes></target></transform>";
	}

	private void dimension(String name, String mode) throws Exception {
		api.component(PROJECT, "<load name=\"" + name + "\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"" + name + "Tree\" /><dimension name=\"" + name
				+ "\"><elements mode=\"" + mode + "\" /><consolidations mode=\"" + mode + "\" /><attributes mode=\"" + mode + "\" /></dimension></load>");
		api.run(PROJECT, "loads", name);
	}

	private List<String> load(String mode, String... rows) throws Exception {
		String[] all = Stream.concat(Stream.of("Product|Month|Value"), Stream.of(rows)).toArray(String[]::new);
		api.component(PROJECT, Api.table("Facts", all));
		api.component(PROJECT, "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>" + mode + "</mode><cube name=\"Sales\" /></load>");
		api.run(PROJECT, "loads", "Sales");
		return api.rows(PROJECT, "extracts", "Cells").stream().sorted().toList();
	}

	@Test
	void dimensionsAndCubesInEveryMode() throws Exception {
		api.project(PROJECT);
		api.component(PROJECT, "<connection name=\"olap\" type=\"Olap\"><database>CubesTest</database></connection>");
		api.component(PROJECT, Api.table("Product", "element|parent|weight|label", "All||1|Everything", "P1|All|1|First", "P2|All|1|Zweites Stück", "Returns|All|-1|Returned"));
		api.component(PROJECT, Api.table("Month", "element|parent|weight|label", "Year||1|2026", "Jan|Year|1|January", "Feb|Year|1|February"));
		api.component(PROJECT, tree("Product"));
		api.component(PROJECT, tree("Month"));
		dimension("Product", "update");
		dimension("Month", "update");
		api.component(PROJECT, "<extract name=\"Cells\" type=\"Cube\"><connection nameref=\"olap\" /><query defaultMode=\"onlyBases\"><cube name=\"Sales\" valuename=\"Value\" /></query></extract>");
		api.component(PROJECT, "<extract name=\"Total\" type=\"Cube\"><connection nameref=\"olap\" /><query defaultMode=\"onlyRoots\"><cube name=\"Sales\" valuename=\"Value\" /></query></extract>");

		// rows of one cell are summed
		assertEquals(List.of("P1|Feb|5.0", "P1|Jan|10.0", "Returns|Jan|2.0"), load("create", "P1|Jan|4", "P1|Jan|6", "P1|Feb|5", "Returns|Jan|2"));
		assertEquals(List.of("All|Year|13.0"), api.rows(PROJECT, "extracts", "Total")); // the weight -1 counts
		assertEquals(List.of("P1|Feb|5.0", "P1|Jan|11.0", "P2|Jan|1.0", "Returns|Jan|2.0"), load("add", "P1|Jan|1", "P2|Jan|1"));
		assertEquals(List.of("P1|Feb|5.0", "P1|Jan|7.0", "P2|Jan|1.0", "Returns|Jan|2.0"), load("insert", "P1|Jan|7"));
		assertEquals(List.of("P1|Feb|5.0", "P2|Jan|1.0", "Returns|Jan|2.0"), load("delete", "P1|Jan|0"));
		assertEquals(List.of("P2|Feb|3.0"), load("update", "P2|Feb|3"));
		theCubeIsListedAndCompacted();

		// the dimension: add keeps what the source no longer has, update removes it
		api.component(PROJECT, Api.table("Product", "element|parent|weight|label", "All||1|Everything", "P2|All|1|Second", "P3|All|1|Third"));
		dimension("Product", "add");
		assertEquals(List.of("All", "P1", "P2", "P3", "Returns"), elements());
		dimension("Product", "update");
		assertEquals(List.of("All", "P2", "P3"), elements());
		assertEquals(List.of("P2|Feb|3.0"), api.rows(PROJECT, "extracts", "Cells"));
	}

	/** The API lists the database's cubes with what compact would fold, and compact changes no value. */
	private void theCubeIsListedAndCompacted() throws Exception {
		JsonNode sales = sales();
		assertEquals("normal", sales.path("type").asText());
		assertEquals("[\"Product\",\"Month\"]", sales.path("dimensions").toString());
		assertEquals(1, sales.path("cells").asLong());
		api.send("POST", "/api/olap/databases/CubesTest/cubes/Sales/compact", "application/json", null);
		sales = sales();
		assertEquals(0, sales.path("uncompactedCells").asLong(), sales.toString());
		assertEquals(1, sales.path("compactedCells").asLong(), sales.toString());
		assertEquals(List.of("P2|Feb|3.0"), api.rows(PROJECT, "extracts", "Cells"));
		assertEquals(404, api.status("GET", "/api/olap/databases/Nope/cubes", "application/json", null));
	}

	private JsonNode sales() throws Exception {
		JsonNode answer = api.get("/api/olap/databases/CubesTest/cubes");
		assertTrue(answer.path("loaded").asBoolean(), answer.toString());
		for (JsonNode cube : answer.path("cubes")) {
			if (cube.path("name").asText().equals("Sales")) {
				return cube;
			}
		}
		throw new AssertionError("No cube Sales in " + answer);
	}

	/** A dimension is a time dimension only with a calendar: from the load's sources, or stored when a load only adds to it. */
	@Test
	void aTimeDimensionHasACalendar() throws Exception {
		String project = "Calendars";
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>CalendarTest</database></connection>");
		api.component(project, "<extract name=\"Cal\" type=\"Calendar\"><levels><root><pattern>'All'</pattern></root><years><start>2025</start><end>2026</end><pattern>yyyy</pattern></years></levels></extract>");
		api.component(project, Api.table("List", "parent|element|weight|label", "|All|1|Everything", "All|2025|1|Last", "All|2026|1|This"));
		api.component(project, "<transform name=\"Tree\" type=\"TreePC\"><sources><source nameref=\"List\" /></sources><target><parent><input nameref=\"parent\" /></parent>"
				+ "<child><input nameref=\"element\" /></child><weight><input nameref=\"weight\" /></weight><attributes><attribute name=\"Label\"><input nameref=\"label\" /></attribute></attributes></target></transform>");
		String load = "<load name=\"Year\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"%s\" /><dimension name=\"Year\" type=\"time\">%s</dimension></load>";
		String attributes = "<elements mode=\"inactive\" /><consolidations mode=\"inactive\" /><attributes mode=\"update\" />";
		assertEquals(List.of("TIME", 0), yearType(project, load.formatted("Cal", "")));
		assertEquals(List.of("TIME", 0), yearType(project, load.formatted("Tree", attributes)), "adding attributes keeps the calendar");
		assertEquals(List.of("NORMAL", 1), yearType(project, load.formatted("Tree", "")), "rebuilt without a calendar");
		assertEquals(List.of("NORMAL", 1), yearType(project, load.formatted("Tree", attributes)), "the former calendar is gone");
		assertEquals(List.of("TIME", 0), yearType(project, load.formatted("Cal", "")));
	}

	/** The type of the dimension Year after the load, and the load's warnings. */
	private List<Object> yearType(String project, String load) throws Exception {
		api.component(project, load);
		int warnings = api.run(project, "loads", "Year").path("warnings").asInt();
		return List.of(olapType(project, "Year"), warnings);
	}

	private String olapType(String project, String dimension) throws Exception {
		for (JsonNode database : api.get("/api/etl/projects/" + project + "/olap")) {
			for (JsonNode d : database.path("dimensions")) {
				if (dimension.equals(d.path("name").asText())) {
					return d.path("type").isTextual() ? d.path("type").asText() : "NORMAL";
				}
			}
		}
		throw new AssertionError("no dimension " + dimension + " in " + project);
	}

	@Test
	void aCubeIsComparedWithItsSource() throws Exception {
		String project = "Reconciled";
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>ReconciledTest</database></connection>");
		for (String[] d : new String[][] { { "Item", "A", "B" }, { "Month", "Jan", "Feb" } }) {
			api.component(project, Api.table(d[0] + "s", "type|element", "N|" + d[1], "N|" + d[2]));
			api.component(project, "<transform name=\"" + d[0] + "Tree\" type=\"TreeNC\"><sources><source nameref=\"" + d[0] + "s\" /></sources><target>"
					+ "<type><input nameref=\"type\" /></type><element><input nameref=\"element\" /></element></target></transform>");
			api.component(project, "<load name=\"" + d[0] + "\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"" + d[0] + "Tree\" /><dimension name=\"" + d[0]
					+ "\"><elements mode=\"update\" /><consolidations mode=\"update\" /><attributes mode=\"inactive\" /></dimension></load>");
			api.run(project, "loads", d[0]);
		}
		api.component(project, Api.table("Facts", "Product|Month|Value", "A|Jan|4", "A|Jan|6", "B|Jan|1", "B|Feb|2.5"));
		// a column with another name than its dimension
		api.component(project, "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Sales\">"
				+ "<dimensions><dimension name=\"Item\" input=\"Product\" /><dimension name=\"Month\" input=\"Month\" /></dimensions></cube></load>");
		String path = "/api/etl/projects/" + project + "/loads/Sales/reconcile";
		byte[] byItem = "{\"by\": \"Item\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		assertEquals(409, api.status("POST", path, "application/json", byItem)); // no cube yet
		api.run(project, "loads", "Sales");

		JsonNode same = api.post(path, java.util.Map.of());
		assertTrue(same.path("agrees").asBoolean() && same.path("complete").asBoolean(), same.toString());
		assertEquals(13.5, same.path("source").path("total").asDouble());
		assertEquals(13.5, same.path("cells").path("total").asDouble());
		assertEquals(4, same.path("source").path("rows").asInt());
		assertEquals(3, same.path("cells").path("rows").asInt());
		assertEquals(2, api.post(path, java.util.Map.of("by", "item")).path("agreeing").asInt());

		// the source changes after the load: A differs, B is only in the cube now
		api.component(project, Api.table("Facts", "Product|Month|Value", "A|Jan|11"));
		JsonNode differs = api.post(path, java.util.Map.of("by", "Item"));
		assertFalse(differs.path("agrees").asBoolean(), differs.toString());
		assertEquals("A", differs.path("groups").path(0).path("elements").path("Item").asText());
		assertEquals(-1, differs.path("groups").path(0).path("difference").asDouble());
		assertEquals(1, differs.path("onlyInCube").asInt());
		assertEquals(3.5, differs.path("onlyInCubeTotal").asDouble());
		JsonNode counts = api.post(path, java.util.Map.of("by", "Item", "groups", 0));
		assertEquals(0, counts.path("groups").size());
		assertTrue(counts.path("truncated").asBoolean());
		assertFalse(api.post(path, java.util.Map.of("maxRows", 1)).path("complete").asBoolean());
		assertEquals(400, api.status("POST", path, "application/json", "{\"by\": \"Nowhere\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertEquals(400, api.status("POST", path.replace("Sales", "Item"), "application/json", byItem)); // a dimension load
		// variables are put into the source as text: not for a user who may only view
		Api viewer = new Api(root, "etluser");
		assertEquals(403, viewer.status("POST", path, "application/json", "{\"variables\": {\"x\": \"1\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertEquals(200, viewer.status("POST", path, "application/json", byItem));
		assertEquals(403, viewer.as("stranger").status("POST", path, "application/json", byItem)); // in none of the project's groups
	}

	@Test
	void slicesTypesAndPositions() throws Exception {
		String project = "Slices";
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>SlicesTest</database></connection>");
		// the type of C changes: it stays
		String dimension = "<load name=\"Item\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"ItemTree\" /><dimension name=\"Item\"><elements mode=\"%s\" /><consolidations mode=\"update\" /><attributes mode=\"inactive\" /></dimension></load>";
		api.component(project, Api.table("Items", "type|element", "N|A", "N|D", "N|old", "N|C"));
		api.component(project, """
				<transform name="ItemTree" type="TreeNC"><sources><source nameref="Items" /></sources><target><type><input nameref="type" /></type><element><input nameref="element" /></element></target></transform>""");
		api.component(project, "<extract name=\"Elements\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Item\" /></query></extract>");
		api.component(project, dimension.formatted("create"));
		api.run(project, "loads", "Item");
		api.component(project, Api.table("Items", "type|element", "N|A", "N|B", "S|C", "N|D", "N|E", "N|F"));
		api.component(project, dimension.formatted("update"));
		api.run(project, "loads", "Item");
		assertEquals("A,B,C,D,E,F", String.join(",", api.rows(project, "extracts", "Elements").stream().map(r -> r.split("\\|")[1]).sorted().toList()));
		// inserted at its place in the source, also after the first 10,000 elements, which are written in bulks
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>slices-test</database><mode>Embedded</mode></connection>");
		String many = "<extract name=\"Items\" type=\"Relational\"><connection nameref=\"db\" /><query>select 'N' as \"type\", 'E' || (100000 + x) as \"element\" from system_range(1, 10050) where x &lt;&gt; %d</query></extract>";
		api.component(project, many.formatted(10020));
		api.component(project, dimension.formatted("create"));
		api.run(project, "loads", "Item");
		api.component(project, many.formatted(0));
		api.component(project, dimension.formatted("insert"));
		api.run(project, "loads", "Item");
		api.component(project, "<extract name=\"Elements\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Item\"><conditions><condition operator=\"like\" value=\"E1100(19|20|21)\" mode=\"onlyNodes\" /></conditions></dimension></query></extract>");
		assertEquals(List.of("E110019", "E110020", "E110021"), api.rows(project, "extracts", "Elements").stream().map(r -> r.split("\\|")[1]).toList());
		api.component(project, Api.table("Items", "type|element", "N|A", "N|D"));
		api.component(project, dimension.formatted("create"));
		api.run(project, "loads", "Item");

		// a slice: a source without the cube's second dimension clears all its elements; what it doesn't know is skipped
		api.component(project, Api.table("Kinds", "type|element", "N|x", "N|y"));
		api.component(project, """
				<transform name="KindTree" type="TreeNC"><sources><source nameref="Kinds" /></sources><target><type><input nameref="type" /></type><element><input nameref="element" /></element></target></transform>""");
		api.component(project, "<load name=\"Kind\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"KindTree\" /><dimension name=\"Kind\" /></load>");
		api.run(project, "loads", "Kind");
		api.component(project, Api.table("Facts", "Item|Kind|Value", "A|x|1", "A|y|2", "D|x|3", "D|y|4"));
		String cube = "<load name=\"Cells\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"%s\" /><mode>%s</mode><cube name=\"Cells\"%s /></load>";
		api.component(project, cube.formatted("Facts", "create", " failSave=\"true\""));
		api.run(project, "loads", "Cells");
		api.component(project, Api.table("Slice", "Item|Value", "unknown|0", "A|0"));
		api.component(project, cube.formatted("Slice", "delete", ""));
		api.run(project, "loads", "Cells");
		api.component(project, "<extract name=\"Left\" type=\"Cube\"><connection nameref=\"olap\" /><query defaultMode=\"onlyBases\"><cube name=\"Cells\" valuename=\"Value\" /></query></extract>");
		assertEquals(List.of("D|x|3.0", "D|y|4.0"), api.rows(project, "extracts", "Left").stream().sorted().toList());

		// a filter that matches all elements of a dimension is still a filter; conditions need no type and operator
		api.component(project, """
				<extract name="Paths" type="CubeSlice"><connection nameref="olap" /><query><cube name="Cells" valuename="Value" />
				<dimensions><dimension name="Item"><conditions><condition value="A" /></conditions></dimension>
				<dimension name="Kind"><conditions><condition value="x|y" /></conditions></dimension></dimensions></query></extract>""");
		assertEquals(List.of("A|x|0", "A|y|0"), api.rows(project, "extracts", "Paths").stream().sorted().toList());

		// fail-safe: a load whose source fails leaves the cube as it was
		api.component(project, "<extract name=\"Broken\" type=\"Relational\"><connection nameref=\"db\" /><query>select 'A' as \"Item\", 'x' as \"Kind\", 10 / (3 - x) as \"Value\" from system_range(1, 5)</query></extract>");
		api.component(project, cube.formatted("Broken", "create", " failSave=\"true\""));
		api.fail(project, "loads", "Cells");
		assertEquals(List.of("D|x|3.0", "D|y|4.0"), api.rows(project, "extracts", "Left").stream().sorted().toList());
		api.component(project, cube.formatted("Broken", "create", ""));
		api.fail(project, "loads", "Cells");

		// so do the rows for its drill-through, also when the source fails after some rows
		api.component(project, "<connection name=\"db\" type=\"H2\"><database>slices-test;LAZY_QUERY_EXECUTION=1</database><mode>Embedded</mode></connection>");
		cube = cube.replace("%s />", " failSave=\"true\"><drillthrough ids=\"false\" /></cube>");
		api.component(project, cube.formatted("Facts", "create"));
		api.run(project, "loads", "Cells");
		for (int i = 0; i < 100 && api.get("/api/etl/datastores?project=" + project).isEmpty(); i++) {
			Thread.sleep(100); // a new store gets its project after the run has ended
		}
		List<String> stored = drillthrough(project);
		stores.persist((com.proclos.colibriweb.entity.etl.StoreInfo) stores.get("SlicesTest.Cells")); // as the next load does while it runs
		assertEquals(1, api.get("/api/etl/datastores?project=" + project).size()); // still the project's
		assertEquals(5, stored.size(), stored.toString()); // the columns' names and 4 rows
		api.component(project, cube.formatted("Broken", "create"));
		api.fail(project, "loads", "Cells");
		assertEquals(stored, drillthrough(project));
	}

	/** Also a table that the load reached through a connection of the project: that is gone with the project. */
	@Test
	void aDeletedProjectLeavesNoDrillthroughTable() throws Exception {
		String project = "Leaving";
		withDrillthroughTable(project);
		assertEquals(List.of("Cells"), drillthroughTables(project));
		api.send("DELETE", "/api/etl/projects/" + project, "application/json", null);
		assertEquals(404, api.status("GET", "/api/etl/projects/" + project, "application/json", null));
		assertEquals(List.of(), drillthroughTables(project));

		api.project(project); // the engine has nothing left of the former one
		assertEquals(0, api.get("/api/etl/projects/" + project + "/components").path("total").asInt(-1));
	}

	/** The project lists delete inactive projects only, and after a restart the engine doesn't know those. */
	@Test
	void norDoesOneTheEngineDoesNotKnow() throws Exception {
		String name = "LeavingInactive";
		withDrillthroughTable(name);
		assertEquals(List.of("Cells"), drillthroughTables(name));
		Locator locator = new Locator().add(name);
		ConfigManager.getInstance().removeElement(locator);
		assertNull(ConfigManager.getInstance().get(locator));
		QuarkusTransaction.requiringNew().run(() -> { // as the project lists do
			Project project = manager.createQuery("from Project where name = :name", Project.class).setParameter("name", name).getSingleResult();
			project.setActive(false);
			manager.flush();
			new SyncUtil(manager, null).preRemoveProjectWithComponents(project);
			manager.remove(manager.find(Project.class, project.getId()));
		});
		ConfigManager.getInstance().removeElement(locator);
		assertEquals(List.of(), drillthroughTables(name));
		assertEquals(404, api.status("GET", "/api/etl/projects/" + name, "application/json", null));
	}

	/** A project whose cube has such a table, and another one that sees the table. */
	private void withDrillthroughTable(String project) throws Exception {
		String observer = "Observer" + project;
		api.project(observer);
		api.component(observer, "<connection name=\"drill\" type=\"ColibriDrill\" />");
		api.component(observer, "<extract name=\"Tables\" type=\"Relational\"><connection nameref=\"drill\" /><query>select tablename from pg_tables where schemaname = '" + project + "'</query></extract>");
		api.project(project);
		api.component(project, "<connection name=\"olap\" type=\"Olap\"><database>" + project + "Test</database></connection>");
		api.component(project, "<connection name=\"drill\" type=\"ColibriDrill\" />");
		api.component(project, Api.table("Kinds", "type|element", "N|x", "N|y"));
		api.component(project, """
				<transform name="KindTree" type="TreeNC"><sources><source nameref="Kinds" /></sources><target><type><input nameref="type" /></type><element><input nameref="element" /></element></target></transform>""");
		api.component(project, "<load name=\"Kind\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"KindTree\" /><dimension name=\"Kind\" /></load>");
		api.run(project, "loads", "Kind");
		api.component(project, Api.table("Facts", "Kind|Value", "x|1", "y|2"));
		api.component(project, "<load name=\"Cells\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Cells\"><drillthrough connection=\"drill\" ids=\"true\" /></cube></load>");
		api.run(project, "loads", "Cells");
		for (int i = 0; i < 100 && api.get("/api/etl/datastores?project=" + project).isEmpty(); i++) {
			Thread.sleep(100); // a new store gets its project after the run has ended
		}
		assertEquals(1, api.get("/api/etl/datastores?project=" + project).size());
	}

	private List<String> drillthroughTables(String project) throws Exception {
		return api.rows("Observer" + project, "extracts", "Tables");
	}

	private List<String> drillthrough(String project) throws Exception {
		JsonNode stores = api.get("/api/etl/datastores?project=" + project);
		assertEquals(1, stores.size(), stores.toString());
		byte[] csv = api.send("POST", "/api/etl/datastores/" + stores.path(0).path("id").asLong() + "/drillthrough", "application/json", "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		return new String(csv, java.nio.charset.StandardCharsets.UTF_8).lines().sorted().toList();
	}

	private List<String> elements() throws Exception {
		api.component(PROJECT, "<extract name=\"Products\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Product\" /></query></extract>");
		return api.rows(PROJECT, "extracts", "Products").stream().flatMap(r -> Stream.of(r.split("\\|"))).filter(v -> v.matches("All|P\\d|Returns")).distinct().sorted().toList();
	}

	@Test
	void theSamplesLoad() throws Exception {
		api.sample("climate", "Climate");
		// the answers of resource/samples/climate/questions.md
		assertEquals(12289, Math.round(cell("Climate", "Emissions", Map.of("Country", List.of("China"), "Year", List.of("2024"), "Source", List.of("All sources")))));
		assertEquals(15805, Math.round(cell("Climate", "Emissions", Map.of("Country", List.of("World"), "Year", List.of("2024"), "Source", List.of("Coal")))));
		api.sample("hummingsun", "Hummingsun");
		assertEquals("TIME", olapType("Hummingsun", "Time"));
		assertEquals("NORMAL", olapType("Climate", "Year"));
		api.component("Hummingsun", "<extract name=\"TimeElements\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Time\" /></query></extract>");
		assertEquals(api.rows("Hummingsun", "extracts", "TimeTree").stream().map(r -> r.split("\\|", -1)[1]).sorted().toList(),
				api.rows("Hummingsun", "extracts", "TimeElements").stream().flatMap(r -> Stream.of(r.split("\\|"))).filter(v -> v.matches("All years|20\\d\\d( Q\\d|-\\d\\d)?")).distinct().sorted().toList());
		api.send("DELETE", "/api/etl/projects/Hummingsun/extracts/TimeElements", "application/json", null);
		for (String project : List.of("Climate", "Hummingsun")) {
			JsonNode check = api.get("/api/etl/projects/" + project + "/jobs/default/check");
			assertTrue(check.path("ok").asBoolean(), check.toString());
		}
		JsonNode views = api.get("/api/olap/views?limit=100").path("items");
		assertTrue(views.size() > 5, "the samples' Views: " + views.size());
		for (JsonNode view : views) {
			JsonNode answer = api.post("/api/olap/data/views/" + view.path("id").asLong(), Map.of("maxRows", 5));
			assertTrue(answer.path("rows").size() > 0, () -> "View " + view.path("name").asText() + " is empty");
		}
		// the project file holds the Views, dashboard and rights too: restored over the project, it gives the same file again
		String first = Api.unzip(api.send("GET", "/api/etl/projects/Hummingsun/backup", "application/json", null));
		api.send("PUT", "/api/etl/projects/Hummingsun/backup", "application/octet-stream", Api.zip(first));
		assertEquals(withoutIds(first), withoutIds(Api.unzip(api.send("GET", "/api/etl/projects/Hummingsun/backup", "application/json", null))));
		assertEquals(views.size(), api.get("/api/olap/views?limit=100").path("items").size());
		// a user's first web login gives the samples' objects tagged "start" as favourites, a second one nothing (the test
		// installation has no web login: what UserSessionProvider.syncUser calls, on a user as checkDBInit makes admin)
		int[] given = QuarkusTransaction.requiringNew().call(() -> {
			ColibriUser newcomer = new ColibriUser();
			newcomer.setUsername("newcomer");
			manager.persist(newcomer);
			return new int[] { StarterFavorites.giveOnce(manager, newcomer), StarterFavorites.giveOnce(manager, newcomer) };
		});
		assertEquals(10, given[0]);
		assertEquals(0, given[1]);
		List<String> favourites = new ArrayList<>();
		for (JsonNode user : api.get("/api/etl/user-data")) {
			if ("newcomer".equals(user.path("username").asText())) {
				user.path("favourites").forEach(f -> favourites.add(f.path("kind").asText() + " " + (f.path("project").isTextual() ? f.path("project").asText() : "") + "/" + f.path("name").asText()));
			}
		}
		Collections.sort(favourites);
		assertEquals(List.of("Dashboard Climate/Climate at a glance", "Dashboard Hummingsun/Hummingsun at a glance", "Job Climate/default", "Job Hummingsun/default",
				"Project /Climate", "Project /Hummingsun", "View Climate/Emissions by continent", "View Climate/Warming by decade", "View Hummingsun/Product mix",
				"View Hummingsun/Revenue against budget"), favourites);
		// one favourite added and removed again, the user's others stay; adding one twice keeps one
		Map<String, Object> mix = Map.of("kind", "View", "project", "Hummingsun", "name", "Revenue against budget", "componentType", 101);
		api.send("DELETE", "/api/etl/user-data/newcomer/favourites?kind=View&project=Hummingsun&name=Revenue%20against%20budget", "application/json", null);
		assertEquals(9, api.get("/api/etl/user-data/newcomer").path("favourites").size());
		assertEquals("Revenue against budget", api.post("/api/etl/user-data/newcomer/favourites", mix).path("name").asText());
		api.post("/api/etl/user-data/newcomer/favourites", mix);
		assertEquals(10, api.get("/api/etl/user-data/newcomer").path("favourites").size());
	}

	private double cell(String project, String cube, Map<String, List<String>> area) throws IOException, InterruptedException {
		for (JsonNode c : api.get("/api/olap/connections?limit=500").path("items")) {
			if (project.equals(c.path("projectName").asText())) {
				JsonNode cells = api.post("/api/olap/data/cells", Map.of("connectionId", c.path("id").asLong(), "cube", cube, "area", area)).path("cells");
				assertEquals(1, cells.size(), cells.toString());
				return cells.get(0).path("value").asDouble();
			}
		}
		throw new AssertionError("no OLAP connection of project " + project + ": " + api.get("/api/olap/connections?limit=500"));
	}

	/** Without the generated ids of filter conditions and charts. */
	private static String withoutIds(String project) {
		return project.replaceAll("(<(accept|deny|chart) [^>]*?)\\bid=\"\\d+\"", "$1");
	}
}
