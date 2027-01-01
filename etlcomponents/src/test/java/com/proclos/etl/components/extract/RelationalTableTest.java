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
package com.proclos.etl.components.extract;

import static com.proclos.etl.components.TestProject.h2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** RelationalTable: the options become the statement. */
class RelationalTableTest {

	private static int number = 0;

	private static TestProject project(String options) throws Exception {
		String name = "relational-table-" + ++number;
		TestProject p = new TestProject(name, h2("db", name), "<load name=\"Create\" type=\"RelationalSQL\"><connection nameref=\"db\"/><query>create schema \"s\"; create table \"s\".\"o\"(\"id\" int, \"city\" varchar(20), \"v\" int);"
				+ " insert into \"s\".\"o\" values (1,'Wien',10),(2,'Wien',20),(3,'Graz',5),(4,'O''Neil',7),(5,null,1),(6,'Wien',10),(7,'100%',3)</query></load>",
				"<extract name=\"E\" type=\"RelationalTable\"><connection nameref=\"db\"/><table name=\"o\" schema=\"s\"/>" + options + "</extract>");
		p.run("loads.Create");
		return p;
	}

	private static String ids(String filters) throws Exception {
		List<String> rows = project("<columns><column name=\"id\"/></columns>" + filters + "<sorters><sorter name=\"id\"/></sorters>").rows("extracts.E");
		return String.join(",", rows.subList(1, rows.size()));
	}

	private static String filter(String name, String operator, String value) {
		return "<filter name=\"" + name + "\"><condition operator=\"" + operator + "\"" + (value == null ? "" : " value=\"" + value + "\"") + "/></filter>";
	}

	@Test
	void allColumnsAndDistinctOnes() throws Exception {
		assertEquals(8, project("").rows("extracts.E").size());
		assertEquals("id|city|v", project("").rows("extracts.E").get(0));
		TestProject p = new TestProject("relational-table-distinct", h2("db", "relational-table-" + number), "<extract name=\"E\" type=\"RelationalTable\"><connection nameref=\"db\"/><table name=\"o\" schema=\"s\" distinct=\"true\"/>"
				+ "<columns><column name=\"city\"/><column name=\"v\"/></columns><sorters><sorter name=\"v\" order=\"desc\"/><sorter name=\"city\" order=\"none\"/></sorters></extract>");
		p.assertRows("extracts.E", "city|v", "Wien|20", "Wien|10", "O'Neil|7", "Graz|5", "100%|3", "|1");
	}

	@Test
	void everyOperator() throws Exception {
		for (String[] c : new String[][] { { "city", "Equals", "O'Neil", "4" }, { "city", "Not equals", "Wien", "3,4,7" }, { "v", "Less than", "5", "5,7" }, { "v", "Less or equal", "5", "3,5,7" },
				{ "v", "Greater than", "10", "2" }, { "v", "Greater or equal", "10", "1,2,6" }, { "city", "Like", "W%", "1,2,6" }, { "id", "IN", "1,3", "1,3" }, { "id", "Not IN", "1,2,3", "4,5,6,7" },
				{ "city", "Is Null", null, "5" }, { "city", "Is Not Null", null, "1,2,3,4,6,7" }, { "city", "Equals", "null", "5" }, { "city", "Not equals", "null", "1,2,3,4,6,7" }, { "city", "Equals", "100%", "7" } }) {
			assertEquals(c[3], ids("<filters>" + filter(c[0], c[1], c[2]) + "</filters>"), c[1] + " " + c[2]);
		}
	}

	@Test
	void theLogicOfTheFilters() throws Exception {
		String three = "<filters>" + filter("city", "Equals", "Wien") + filter("v", "Equals", "10") + filter("id", "Equals", "3") + "</filters>";
		assertEquals("", ids(three));
		assertEquals("1,3,6", ids(three + "<filterslogic>(1 and 2) or 3</filterslogic>"));
		assertEquals("2,3", ids(three + "<filterslogic>3 OR (1 AND NOT 2)</filterslogic>"));
		StringBuilder twelve = new StringBuilder("<filters>");
		for (int i = 1; i <= 12; i++) {
			twelve.append(filter("id", "Equals", String.valueOf(i)));
		}
		assertEquals("1,2,7", ids(twelve + "</filters><filterslogic>12 OR 1 OR 11 OR 7 OR 2</filterslogic>"));
		for (String wrong : List.of("0", "1 OR 4", "1 XOR 2", "OR")) {
			String reason = project(three + "<filterslogic>" + wrong + "</filterslogic>").fails("extracts.E");
			assertTrue(reason.toLowerCase().contains("logic"), wrong + ": " + reason);
		}
	}

	@Test
	void groupsAndTheirFilters() throws Exception {
		TestProject p = project("<columns><column name=\"city\"/></columns><measures><measure name=\"v\" aggregate=\"sum\"/><measure name=\"v\" aggregate=\"count_distinct\"/></measures>"
				+ "<filters>" + filter("city", "Is Not Null", null) + "</filters><havingFilters><filter name=\"v\" aggregate=\"sum\"><condition operator=\"Greater than\" value=\"4\"/></filter></havingFilters>"
				+ "<sorters><sorter name=\"city\"/></sorters>");
		assertEquals(List.of("Graz|5|1", "O'Neil|7|1", "Wien|40|2"), p.rows("extracts.E").subList(1, 4));
		assertEquals("56", project("<measures><measure name=\"v\" aggregate=\"sum\"/></measures>").rows("extracts.E").get(1));
	}

	@Test
	void aSuffixAndNoOrder() throws Exception {
		assertEquals(4, project("<sorters><sorter name=\"id\" order=\"none\"/></sorters><query>limit 3</query>").rows("extracts.E").size());
	}
}
