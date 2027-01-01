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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/** What the extracts Cube and Dimension select, the aggregates only PostgreSQL knows, and previews of filtered rows. */
@Tag("application")
@QuarkusTest
@WithTestResource(TestInstallation.class)
class ApplicationExtractsTest {

	private static final String PROJECT = "Selections";

	@TestHTTPResource("/")
	URL root;
	private Api api;

	@BeforeEach
	void api() {
		api = new Api(root);
	}

	/** Cube Sales: Product (All: Food (Apple, Pear), Drinks (Tea)) x Month (Year: Jan, Feb). */
	private void cube() throws Exception {
		api.project(PROJECT);
		api.component(PROJECT, "<connection name=\"olap\" type=\"Olap\"><database>SelectionsTest</database></connection>");
		api.component(PROJECT, Api.table("Product", "element|parent|color", "All||", "Food|All|", "Drinks|All|", "Apple|Food|red", "Pear|Food|green", "Tea|Drinks|green"));
		api.component(PROJECT, Api.table("Month", "element|parent|color", "Year||", "Jan|Year|", "Feb|Year|"));
		for (String d : List.of("Product", "Month")) {
			api.component(PROJECT, "<transform name=\"" + d + "Tree\" type=\"TreePC\"><sources><source nameref=\"" + d + "\" /></sources><target><parent><input nameref=\"parent\" /></parent>"
					+ "<child><input nameref=\"element\" /></child><attributes><attribute name=\"Color\"><input nameref=\"color\" /></attribute></attributes></target></transform>");
			api.component(PROJECT, "<load name=\"" + d + "\" type=\"Dimension\"><connection nameref=\"olap\" /><source nameref=\"" + d + "Tree\" /><dimension name=\"" + d
					+ "\"><elements mode=\"update\" /><consolidations mode=\"update\" /><attributes mode=\"update\" /></dimension></load>");
			api.run(PROJECT, "loads", d);
		}
		api.component(PROJECT, Api.table("Facts", "Product|Month|Value", "Apple|Jan|1", "Apple|Feb|2", "Pear|Jan|4", "Tea|Feb|8.5"));
		api.component(PROJECT, "<load name=\"Sales\" type=\"Cube\"><connection nameref=\"olap\" /><source nameref=\"Facts\" /><mode>create</mode><cube name=\"Sales\"><drillthrough ids=\"true\" schemaname=\"SelectionsTest\" tablename=\"Sales\" /></cube></load>");
		api.run(PROJECT, "loads", "Sales");
	}

	private static String dimension(String name, String... conditions) {
		StringBuilder xml = new StringBuilder("<dimension name=\"" + name + "\"><conditions>");
		for (String c : conditions) {
			String[] p = c.split(" ", 4); // type operator mode value[@attribute]
			String[] value = p[3].split("@");
			xml.append("<condition type=\"" + p[0] + "\" operator=\"" + p[1] + "\" mode=\"" + p[2] + "\" value=\"" + value[0] + "\"" + (value.length > 1 ? " attribute=\"" + value[1] + "\"" : "") + " />");
		}
		return xml + "</conditions></dimension>";
	}

	private List<String> cells(String query, String... dimensions) throws Exception {
		api.component(PROJECT, "<extract name=\"C\" type=\"Cube\"><connection nameref=\"olap\" /><query " + query + "><cube name=\"Sales\" valuename=\"Value\" />"
				+ (dimensions.length == 0 ? "" : "<dimensions>" + String.join("", dimensions) + "</dimensions>") + "</query></extract>");
		return api.rows(PROJECT, "extracts", "C").stream().sorted().toList();
	}

	private List<String> elements(String... conditions) throws Exception {
		api.component(PROJECT, "<extract name=\"D\" type=\"Dimension\"><connection nameref=\"olap\" /><query>" + dimension("Product", conditions) + "</query></extract>");
		api.component(PROJECT, "<transform name=\"N\" type=\"TableView\"><sources><source nameref=\"D\" format=\"ncw\" /></sources><end>1000</end></transform>");
		return api.rows(PROJECT, "transforms", "N").stream().map(r -> r.split("\\|", -1)).flatMap(r -> List.of(r).stream()).filter(v -> v.matches("All|Food|Drinks|Apple|Pear|Tea")).distinct().sorted().toList();
	}

	@Test
	void cellsAndElements() throws Exception {
		cube();
		assertEquals(List.of("Apple|Feb|2.0", "Apple|Jan|1.0", "Pear|Jan|4.0", "Tea|Feb|8.5"), cells(""));
		assertEquals(List.of("All|Year|15.5"), cells("defaultMode=\"onlyRoots\""));
		assertEquals(List.of("Apple|Feb|2.0", "Apple|Jan|1.0", "Pear|Jan|4.0"), cells("", dimension("Product", "accept equal onlyBases Food")));
		assertEquals(List.of("Food|Year|7.0"), cells("defaultMode=\"onlyRoots\"", dimension("Product", "accept equal onlyNodes Food")));
		assertEquals(List.of("Apple|Year|3.0", "Food|Year|7.0", "Pear|Year|4.0"), cells("defaultMode=\"onlyRoots\"", dimension("Product", "accept equal nodesToBases Food")));
		assertEquals(List.of("Apple|Year|3.0", "Drinks|Year|8.5", "Tea|Year|8.5"), cells("defaultMode=\"onlyRoots\"", dimension("Product", "accept like onlyNodes ^(Apple|Tea|Drinks)$")));
		assertEquals(List.of("Apple|Year|3.0", "Tea|Year|8.5"), cells("defaultMode=\"onlyRoots\"", dimension("Product", "accept equal onlyBases All", "deny equal onlyNodes Pear")));
		assertEquals(List.of("Pear|Year|4.0", "Tea|Year|8.5"), cells("defaultMode=\"onlyRoots\"", dimension("Product", "accept equal onlyNodes green@Color")));
		assertEquals(List.of(), cells("", dimension("Product", "accept equal onlyNodes Nothing")));
		assertEquals(4, cells("celltype=\"only_numeric\"").size());
		// the rows behind the cells: by element name
		String drill = "drillthrough=\"true\" mapDrillthroughIds=\"true\"";
		assertEquals(4, cells(drill).size());
		List<String> food = cells(drill, dimension("Product", "accept equal onlyBases Food"), dimension("Month", "accept equal onlyNodes Jan"));
		assertEquals(2, food.size(), food.toString());
		assertTrue(food.get(0).contains("Apple|Jan"), food.toString());
		assertEquals(List.of(), cells(drill, dimension("Product", "accept equal onlyNodes Nothing")));

		assertEquals(List.of("All", "Apple", "Drinks", "Food", "Pear", "Tea"), elements("accept equal rootToBases All"));
		assertEquals(List.of("Apple", "Pear"), elements("accept equal onlyBases Food"));
		assertEquals(List.of("Food"), elements("accept equal onlyNodes Food"));
		assertEquals(List.of("Apple", "Food", "Pear"), elements("accept equal nodesToBases Food"));
		assertEquals(List.of("All", "Drinks", "Tea"), elements("accept equal rootToBases Drinks"));
		assertEquals(List.of("Pear", "Tea"), elements("accept equal onlyNodes green@Color"));
		assertEquals(List.of("Apple", "Tea"), elements("accept equal onlyBases All", "deny equal onlyNodes Pear"));
		assertEquals(List.of("All"), elements("accept equal onlyRoots All"));
		// what isn't there
		api.file("selections/out.csv", "before");
		for (String[] wrong : new String[][] { { "name=\"Sales\"", "name=\"Nope\"", "Nope" }, { "nameref=\"olap\"", "nameref=\"db\"", "OLAP connection is needed" } }) {
			api.component(PROJECT, "<connection name=\"db\" type=\"H2\"><database>selections-test</database><mode>Embedded</mode></connection>");
			api.component(PROJECT, "<connection name=\"out\" type=\"File\"><location>FileSystem</location><database>selections/out.csv</database><header>true</header><delimiter>;</delimiter></connection>");
			String xml = "<extract name=\"W\" type=\"Cube\"><connection nameref=\"olap\" /><query><cube name=\"Sales\" /></query></extract>".replace(wrong[0], wrong[1]);
			api.component(PROJECT, xml);
			api.component(PROJECT, "<load name=\"L\" type=\"File\"><connection nameref=\"out\" /><source nameref=\"W\" /><mode>create</mode></load>");
			String log = api.fail(PROJECT, "loads", "L");
			assertTrue(log.contains(wrong[2]), log);
		}
	}

	@Test
	void aggregatesOfPostgres() throws Exception {
		String project = "Aggregates";
		api.project(project);
		api.component(project, Api.table("S", "k|t|n", "a|x|1", "a|z|2", "a|x|3", "b||4", "b|ü|5"));
		StringBuilder measures = new StringBuilder();
		for (String[] m : new String[][] { { "list", "t", "group_concat", "text" }, { "last", "t", "last", "text" }, { "first", "n", "first", "numeric" }, { "sum", "n", "sum", "numeric" }, { "max", "t", "max", "text" } }) {
			measures.append("<measure name=\"" + m[0] + "\" aggregate=\"" + m[2] + "\" type=\"" + m[3] + "\"><input nameref=\"" + m[1] + "\" /></measure>");
		}
		api.component(project, "<transform name=\"T\" type=\"TableAggregation\"><sources><source nameref=\"S\" /></sources><target><coordinates><coordinate name=\"k\" order=\"ASC\"><input nameref=\"k\" /></coordinate></coordinates><measures>" + measures
				+ "</measures></target></transform>");
		assertEquals(List.of("a|x,z|x|1|6|z", "b|,ü|ü|4|9|ü"), api.rows(project, "transforms", "T"));
	}

	private List<String> preview(String project, String name, int lines) throws Exception {
		List<String> rows = new ArrayList<>();
		for (JsonNode row : api.post("/api/etl/projects/" + project + "/transforms/" + name + "/data", Map.of("format", "json", "lines", lines)).path("rows")) {
			rows.add(row.path(0).asText());
		}
		return rows;
	}

	/** A preview reads on until enough rows match the filter; it sorts and groups only these. */
	@Test
	void previewsOfFilteredRows() throws Exception {
		String project = "Previews";
		api.project(project);
		String[] rows = new String[101];
		rows[0] = "n";
		for (int i = 1; i <= 100; i++) {
			rows[i] = String.valueOf(100 + i);
		}
		api.component(project, Api.table("S", rows));
		String view = "<transform name=\"%s\" type=\"TableView\"><sources><source nameref=\"S\" /></sources><filter type=\"and\"><input nameref=\"n\"><condition type=\"accept\" operator=\"like\" value=\"5$\" /></input></filter>%s</transform>";
		api.component(project, view.formatted("Plain", ""));
		api.component(project, view.formatted("Sorted", "<sorter><input nameref=\"n\" order=\"desc\" /></sorter>"));
		api.component(project, view.formatted("Range", "<start>2</start><end>4</end>"));
		assertEquals(List.of("105", "115", "125"), preview(project, "Plain", 3));
		assertEquals(List.of("135", "125", "115"), preview(project, "Sorted", 3)); // one row more is read, to tell whether there are more
		assertEquals(List.of("115", "125", "135"), preview(project, "Range", 50));
		assertEquals(List.of("115", "125"), preview(project, "Range", 2));
		String filter = "<filter type=\"and\"><input nameref=\"n\"><condition type=\"accept\" operator=\"like\" value=\"5$\" /></input></filter>";
		api.component(project, "<transform name=\"Fields\" type=\"FieldTransform\"><sources><source nameref=\"S\" /></sources>" + filter + "</transform>");
		assertEquals(List.of("105", "115", "125"), preview(project, "Fields", 3));
		assertEquals(10, preview(project, "Fields", 0).size());
		api.component(project, "<transform name=\"Sum\" type=\"TableAggregation\"><sources><source nameref=\"S\" /></sources><target><measures><measure name=\"n\" aggregate=\"sum\"><input nameref=\"n\" /></measure></measures></target>" + filter + "</transform>");
		assertEquals(List.of("480"), preview(project, "Sum", 3));
		assertEquals(List.of("1500"), preview(project, "Sum", 0));
		assertEquals(List.of("195", "185", "175"), preview(project, "Sorted", 0).subList(0, 3)); // 0: everything
	}
}
