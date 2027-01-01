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

import static com.proclos.etl.components.TestProject.file;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The extract Json: the entries of an array as rows, arrays inside them by a subquery. */
class JsonExtractTest {

	private static final String ORDERS = "{\"o\":[{\"id\":1,\"n\":\"Ä \\\"x\\\"\",\"v\":1.50,\"big\":12345678901234567890,\"items\":[{\"p\":\"a\",\"q\":1},{\"p\":\"b\",\"q\":2}],\"d\":{\"items\":[{\"p\":\"da\"}]},\"t\":[\"x\",\"y\"]},"
			+ "{\"id\":2,\"n\":null,\"items\":[],\"t\":[\"z\",null]},{\"id\":3,\"b\":true,\"items\":[{\"p\":\"c\"}],\"t\":[]},{\"id\":4}],\"e\":[],\"s\":5}";

	private static String query(String level, String subquery, String... fields) {
		return "<level>" + level + "</level><fields><properties><field>" + String.join("</field><field>", fields) + "</field></properties>"
				+ (subquery == null ? "" : "<subquery>" + subquery + "</subquery>") + "</fields>";
	}

	private static TestProject json(String name, String query) throws Exception {
		return new TestProject("json-" + name, "<connection name=\"J\" type=\"JsonFile\"><location>FileSystem</location><database>" + file("json/orders.json", ORDERS) + "</database></connection>",
				"<extract name=\"X\" type=\"Json\"><connection nameref=\"J\"/><query>" + query + "</query></extract>");
	}

	@Test
	void entriesBecomeRows() throws Exception {
		json("plain", query("$.o[*]", null, "$.id", "$.n", "$.v", "$.big", "$.b")).assertRows("extracts.X", "$_id|$_n|$_v|$_big|$_b", "1|Ä \"x\"|1.5|12345678901234567890|", "2||||", "3||||true", "4||||");
		json("array", query("$.o", null, "$.id")).assertRows("extracts.X", "$_id", "1", "2", "3", "4"); // the array itself is as good as its entries
		json("empty", query("$.e[*]", null, "$.id")).assertRows("extracts.X", "$_id");
	}

	/** The subquery's level as a JSONPath or as names; an entry without the array keeps its row, without values of the row before. */
	@Test
	void subquery() throws Exception {
		String[] levels = { "items", "$.items", "$.items[*]" };
		for (int i = 0; i < levels.length; i++) {
			json("sub-" + i, query("$.o[*]", query(levels[i], null, "$.p", "$.q"), "$.id")).assertRows("extracts.X", "$_id|$_p|$_q", "1|a|1", "1|b|2", "3|c|", "4||");
		}
		// not the array of the same name outside the missing object
		json("sub-nested", query("$.o[*]", query("d.items", null, "$.p"), "$.id")).assertRows("extracts.X", "$_id|$_p", "1|da", "2|", "3|", "4|");
	}

	/** A single field that finds an array: its values become rows, of every entry. */
	@Test
	void aSingleArrayFieldIsSpread() throws Exception {
		json("spread", query("$.o[*]", null, "$.t")).assertRows("extracts.X", "$_t", "x", "y", "z", "", "");
	}

	@Test
	void whatCannotBeReadFails() throws Exception {
		assertTrue(json("level", query("$.nope[*]", null, "$.id")).fails("extracts.X").contains("$.nope[*]"));
		assertTrue(json("scalar", query("$.s", null, "$.id")).fails("extracts.X").contains("No single values allowed"));
		assertTrue(json("path", query("$.o[*]", null, "$.id", "$.[bad")).fails("extracts.X").contains("Field $.[bad is not a valid JSONPath"));
	}
}
