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

/** TableNormalization (columns to rows) and TableDenormalization (rows to columns). */
class PivotTest {

	private static final String LONG = table("Long", "c|m|v|t", "x|Units|1|a", "x|Sales|2.5|b", "y|Units|3|c", "x|Units|10|d", "z|Other|9|e", "y|Sales||f");
	private static final String WIDE = table("Wide", "k|a|b|t", "x|1|0|p,q,r", "y|3||", "x|5|2.5|s", "z||0|,");

	private static String transform(String type, String name, String source, String coordinate, String measures, String options) {
		return "<transform name=\"" + name + "\" type=\"" + type + "\"><sources><source nameref=\"" + source + "\"/></sources><target><coordinates><coordinate name=\"" + coordinate + "\"><input nameref=\""
				+ coordinate + "\"/></coordinate></coordinates>" + measures + "</target>" + options + "</transform>";
	}

	private static String toColumns(String name, String source, String units, String sales) {
		return transform("TableDenormalization", name, source, "c", "<measures denormalize=\"m\"><measure name=\"Units\"" + units + "><input nameref=\"v\"/></measure><measure name=\"Sales\"" + sales
				+ "><input nameref=\"v\"/></measure></measures>", "");
	}

	private static String toRows(String name, String attributes, String measures, String options) {
		return transform("TableNormalization", name, "Wide", "k", "<measures normalize=\"m\"" + attributes + ">" + measures + "</measures>", options);
	}

	private static String measure(String name, String input, String attributes) {
		return "<measure name=\"" + name + "\"" + attributes + "><input " + input + "/></measure>";
	}

	@Test
	void rowsBecomeColumns() throws Exception {
		TestProject p = new TestProject("pivot-columns", LONG, toColumns("Sum", "Long", "", ""), toColumns("Other", "Long", " aggregate=\"max\"", " aggregate=\"count\""),
				toColumns("Each", "Long", " aggregate=\"none\"", " aggregate=\"none\""), table("None", "c|m|v"), toColumns("Empty", "None", "", ""));
		p.assertRows("transforms.Sum", "c|Units|Sales", "x|11|2.5", "y|3|0", "z|0|0");
		p.assertRows("transforms.Other", "c|Units|Sales", "x|10|3", "y|3|2", "z|0|1"); // count counts the source's rows
		p.assertRows("transforms.Each", "c|Units|Sales", "x|1|0", "x|0|2.5", "y|3|0", "x|10|0", "z|0|0", "y|0|");
		p.assertRows("transforms.Empty", "c|Units|Sales");
	}

	@Test
	void aValueThatIsNoNumberIsLeftOut() throws Exception {
		TestProject p = new TestProject("pivot-text", table("Long", "c|m|v", "x|Units|abc", "x|Units|1,5", "x|Units|1.5"), toColumns("Sum", "Long", "", ""),
				toColumns("Column", "Long", "", "").replace("denormalize=\"m\"", "denormalize=\"nope\""));
		p.assertRows("transforms.Sum", "c|Units|Sales", "x|3|0");
		assertTrue(p.warnings("transforms.Sum").get(0).contains("Failed to convert value abc"));
		assertTrue(p.fails("transforms.Column").contains("nope"));
	}

	/** More rows than one batch of the engine's own tables. */
	@Test
	void manyRowsBecomeColumns() throws Exception {
		String source = "<extract name=\"N\" type=\"Count\"><start>0</start><end>2999</end></extract><!-- -->";
		String fields = "<transform name=\"Long\" type=\"FieldTransform\"><sources><source nameref=\"N\"/></sources><functions>"
				+ "<function name=\"c\" type=\"Groovy\"><inputs><input nameref=\"Numbers\" type=\"Integer\"/></inputs><parameters><script>Numbers.intdiv(2)</script></parameters></function>"
				+ "<function name=\"m\" type=\"Groovy\"><inputs><input nameref=\"Numbers\" type=\"Integer\"/></inputs><parameters><script>Numbers % 2 == 0 ? 'Units' : 'Sales'</script></parameters></function>"
				+ "<function name=\"v\" type=\"Groovy\"><inputs><input nameref=\"Numbers\" type=\"Integer\"/></inputs><parameters><script>Numbers</script></parameters></function></functions></transform>";
		List<String> rows = new TestProject("pivot-many", source.replace("<!-- -->", ""), fields, toColumns("Sum", "Long", "", "")).rows("transforms.Sum");
		assertEquals(1501, rows.size());
		for (String row : rows.subList(1, rows.size())) {
			int c = Integer.parseInt(row.substring(0, row.indexOf('|')));
			assertEquals(c + "|" + 2 * c + "|" + (2 * c + 1), row); // 20, not 2E+1
		}
	}

	@Test
	void columnsBecomeRows() throws Exception {
		String measures = measure("A", "nameref=\"a\"", "") + measure("B", "nameref=\"b\"", "") + measure("Rows", "constant=\"1\"", "");
		TestProject p = new TestProject("pivot-rows", WIDE, toRows("All", "", measures, ""), toRows("Filled", " valuename=\"v\"", measures, "<ignoreEmpty>true</ignoreEmpty>"),
				toRows("Sum", " aggregate=\"sum\" valuename=\"v\"", measures, ""));
		p.assertRows("transforms.All", "k|m|#Value", "x|A|1", "x|B|0", "x|Rows|1", "y|A|3", "y|B|0", "y|Rows|1", "x|A|5", "x|B|2.5", "x|Rows|1", "z|A|0", "z|B|0", "z|Rows|1");
		p.assertRows("transforms.Filled", "k|m|v", "x|A|1", "x|Rows|1", "y|A|3", "y|Rows|1", "x|A|5", "x|B|2.5", "x|Rows|1", "z|Rows|1");
		p.assertRows("transforms.Sum", "k|m|v", "x|A|6", "x|B|2.5", "x|Rows|2", "y|A|3", "y|B|0", "y|Rows|1", "z|A|0", "z|B|0", "z|Rows|1");
	}

	@Test
	void aMeasureIsSplit() throws Exception {
		String parts = measure("T", "nameref=\"t\"", " type=\"text\" delimiter=\",\"");
		TestProject p = new TestProject("pivot-split", WIDE, toRows("All", "", parts + measure("A", "nameref=\"a\"", ""), ""), toRows("Filled", "", parts, "<ignoreEmpty>true</ignoreEmpty>"));
		p.assertRows("transforms.All", "k|m|#Value", "x|T|p", "x|T|q", "x|T|r", "x|A|1", "y|T|", "y|A|3", "x|T|s", "x|A|5", "z|T|", "z|A|0");
		p.assertRows("transforms.Filled", "k|m|#Value", "x|T|p", "x|T|q", "x|T|r", "x|T|s");
		// a delimiter of several characters, also ones that mean something in a regular expression; empty parts between
		p = new TestProject("pivot-delimiter", table("Wide", "k|t", "x|a..b", "y|a.b....c"), toRows("All", "", parts.replace("\",\"", "\"..\""), ""),
				toRows("Filled", "", parts.replace("\",\"", "\"..\""), "<ignoreEmpty>true</ignoreEmpty>"));
		p.assertRows("transforms.All", "k|m|#Value", "x|T|a", "x|T|b", "y|T|a.b", "y|T|", "y|T|c");
		p.assertRows("transforms.Filled", "k|m|#Value", "x|T|a", "x|T|b", "y|T|a.b", "y|T|c");
	}
}
