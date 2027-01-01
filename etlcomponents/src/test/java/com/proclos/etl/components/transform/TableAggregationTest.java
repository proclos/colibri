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

package com.proclos.etl.components.transform;

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The transform TableAggregation; what only PostgreSQL knows (group_concat, last, first) is in ApplicationAggregationTest. */
class TableAggregationTest {

	private static final String ROWS = table("S", "k|t|n", "b|x|1.5", "a|y|10", "b|z|2", "a|y|-4", "|w|3", "b|x|");

	private static String aggregation(String functions, String coordinates, String measures) {
		return "<transform name=\"T\" type=\"TableAggregation\"><sources><source nameref=\"S\"/></sources>" + functions + "<target>" + (coordinates.isEmpty() ? "" : "<coordinates>" + coordinates + "</coordinates>")
				+ (measures.isEmpty() ? "" : "<measures>" + measures + "</measures>") + "</target></transform>";
	}

	private static String coordinate(String name, String order) {
		return "<coordinate name=\"" + name + "\"" + (order.isEmpty() ? "" : " order=\"" + order + "\"") + "><input nameref=\"" + name + "\"/></coordinate>";
	}

	private static String measure(String name, String input, String options) {
		return "<measure name=\"" + name + "\" " + options + "><input nameref=\"" + input + "\"/></measure>";
	}

	@Test
	void everyAggregate() throws Exception {
		String measures = measure("sum", "n", "aggregate=\"sum\"") + measure("default", "n", "") + measure("min", "n", "aggregate=\"min\"") + measure("max", "n", "aggregate=\"max\"")
				+ measure("avg", "n", "aggregate=\"avg\"") + measure("count", "n", "aggregate=\"count\"") + measure("text", "t", "aggregate=\"max\" type=\"text\"") + measure("rows", "t", "aggregate=\"count\" type=\"text\"");
		TestProject p = new TestProject("agg-all", ROWS, aggregation("", coordinate("k", "ASC"), measures));
		List<String> rows = p.rows("transforms.T");
		assertEquals("k|sum|default|min|max|avg|count|text|rows", rows.get(0));
		assertEquals(List.of("a|6|6|-4|10|3|2|y|2", "b|3.5|3.5|0|2|1.16666666666666666666666667|3|z|3"), rows.stream().filter(r -> r.matches("[ab]\\|.*")).toList());
		assertEquals(4, rows.size(), rows.toString()); // the rows without k are a group, too
		// an empty text counts as 0 (above), no value at all doesn't count
		String nulls = "<extract name=\"S\" type=\"Relational\"><connection nameref=\"db\"/><query>select * from (values ('b', 'x', 1.5), ('b', 'z', 2), ('b', 'x', null)) as t(\"k\", \"t\", \"n\")</query></extract>";
		new TestProject("agg-nulls", TestProject.h2("db", "agg-nulls"), nulls, aggregation("", coordinate("k", "ASC"), measures)).assertRows("transforms.T", rows.get(0), "b|3.5|3.5|1.5|2|1.75|2|z|3");
	}

	@Test
	void groupsAndOrder() throws Exception {
		new TestProject("agg-distinct", ROWS, aggregation("", coordinate("k", "DESC") + coordinate("t", "ASC"), "")).assertRows("transforms.T", "k|t", "b|x", "b|z", "a|y", "|w");
		new TestProject("agg-total", ROWS, aggregation("", "<coordinate name=\"all\"><input constant=\"Alle\"/></coordinate>", measure("n", "n", "aggregate=\"sum\""))).assertRows("transforms.T", "all|n", "Alle|12.5");
		new TestProject("agg-empty", table("S", "k|t|n"), aggregation("", coordinate("k", "ASC"), measure("n", "n", "aggregate=\"sum\""))).assertRows("transforms.T", "k|n");
	}

	/** The filter and the functions come before the grouping. */
	@Test
	void functionsAndFilter() throws Exception {
		String functions = "<functions><function name=\"f\" type=\"Groovy\"><inputs><input nameref=\"n\" type=\"Double\"/></inputs><parameters><script>n == null ? 0 : n * 2</script><type>Double</type></parameters></function></functions>";
		String filter = "<filter type=\"and\"><input nameref=\"t\"><condition type=\"deny\" operator=\"equal\" value=\"z\"/></input></filter>";
		String xml = aggregation(functions, coordinate("k", "ASC"), measure("double", "f", "aggregate=\"sum\"")).replace("</target>", "</target>" + filter);
		List<String> rows = new TestProject("agg-functions", ROWS, xml).rows("transforms.T");
		assertEquals(List.of("a|12", "b|3"), rows.stream().filter(r -> r.matches("[ab]\\|.*")).toList());
	}

	/** Decimal amounts are added up exactly, as text and as numbers. */
	@Test
	void manyDecimals() throws Exception {
		String[] rows = new String[3001];
		rows[0] = "k|n";
		for (int i = 1; i < rows.length; i++) {
			rows[i] = (i % 3) + "|0.1";
		}
		new TestProject("agg-decimals", table("S", rows), aggregation("", coordinate("k", "ASC"), measure("n", "n", "aggregate=\"sum\""))).assertRows("transforms.T", "k|n", "0|100", "1|100", "2|100");
	}

	@Test
	void aTextThatIsNoNumber() throws Exception {
		TestProject p = new TestProject("agg-text", table("S", "k|n", "a|1", "a|x", "b|2"), aggregation("", coordinate("k", "ASC"), measure("n", "n", "aggregate=\"sum\"")));
		assertTrue(!p.warnings("transforms.T").isEmpty());
		p.assertRows("transforms.T", "k|n", "a|1", "b|2");
	}
}
