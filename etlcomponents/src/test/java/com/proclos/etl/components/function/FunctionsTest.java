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
package com.proclos.etl.components.function;

import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The functions stored projects use, each with its options, in a FieldTransform. A function that fails for a row leaves it empty and warns. */
class FunctionsTest {

	private static final String TEXT = table("S", "k|v", "1|A-B-C", "2|Müller", "3|", "4|a b", "5|--x");

	/** @param inputs columns separated by ";"; one that starts with "<" is taken as it is */
	private static String function(String name, String type, String inputs, String parameters) {
		StringBuilder xml = new StringBuilder("<function name=\"" + name + "\" type=\"" + type + "\"><inputs>");
		for (String input : inputs.isEmpty() ? new String[0] : inputs.split(";")) {
			xml.append(input.startsWith("<") ? input : "<input nameref=\"" + input + "\"/>");
		}
		return xml.append("</inputs><parameters>" + parameters + "</parameters></function>").toString();
	}

	/** A transform T of the source S: all its columns, then the functions. */
	private static String transform(String... functions) {
		return "<transform name=\"T\" type=\"FieldTransform\"><sources><source nameref=\"S\"/></sources><functions>" + String.join("", functions) + "</functions></transform>";
	}

	private static TestProject project(String name, String source, String... functions) throws Exception {
		return new TestProject("functions-" + name, source, transform(functions));
	}

	@Test
	void subString() throws Exception {
		TestProject p = project("substring", TEXT, function("left", "SubString", "v", "<begin>2</begin><end>3</end>"),
				function("right", "SubString", "v", "<begin>1</begin><end>2</end><fromSide>right</fromSide>"),
				function("without", "SubString", "v", "<begin>2</begin><end>3</end><negation>true</negation>"), function("all", "SubString", "v", ""));
		p.assertRows("transforms.T", "k|v|left|right|without|all", "1|A-B-C|-B|-C|A-C|A-B-C", "2|Müller|ül|er|Mler|Müller", "3|||||", "4|a b|b|b|a|a b", "5|--x|-x|-x|-|--x");
		assertTrue(project("substring-order", TEXT, function("f", "SubString", "v", "<begin>3</begin><end>2</end>")).fails("transforms.T").contains("begin has to be less"));
	}

	@Test
	void split() throws Exception {
		TestProject p = project("split", TEXT, function("second", "Split", "v", "<separator>-</separator><occurence>2</occurence><default>none</default>"),
				function("first", "Split", "v", "<separator>-</separator><occurence>1</occurence>"),
				function("word", "Split", "v", "<separator>#space</separator><occurence>2</occurence>"));
		p.assertRows("transforms.T", "k|v|second|first|word", "1|A-B-C|B|A|", "2|Müller|none|Müller|", "3||none||", "4|a b|none|a b|b", "5|--x|none|x|");
	}

	@Test
	void replace() throws Exception {
		TestProject p = project("replace", TEXT, function("literal", "Replace", "v", "<regexp>[-ü]</regexp><replacement>$1\\</replacement>"),
				function("empty", "Replace", "v", "<regexp>^$</regexp><replacement>-</replacement>"), function("removed", "Replace", "v", "<regexp>-</regexp>"),
				function("space", "Replace", "v", "<regexp>-</regexp><replacement>#space</replacement>"));
		p.assertRows("transforms.T", "k|v|literal|empty|removed|space", "1|A-B-C|A$1\\B$1\\C|A-B-C|ABC|A B C", "2|Müller|M$1\\ller|Müller|Müller|Müller", "3|||-||",
				"4|a b|a b|a b|a b|a b", "5|--x|$1\\$1\\x|--x|x|x");
		assertTrue(project("replace-invalid", TEXT, function("f", "Replace", "v", "<regexp>[</regexp>")).fails("transforms.T").contains("Unclosed"));
	}

	@Test
	void map() throws Exception {
		TestProject p = project("map", TEXT, function("name", "Map", "k", "<map>1=Open,2 = a=b ,3=</map><delimiter>,</delimiter>"),
				function("default", "Map", "k", "<map>1=Open;2=Zu, ja</map><delimiter>;</delimiter><default>Unknown</default>"),
				function("space", "Map", "v", "<map>=empty,Müller=#space</map><delimiter>,</delimiter><default>x</default>"));
		p.assertRows("transforms.T", "k|v|name|default|space", "1|A-B-C|Open|Open|x", "2|Müller|a=b|Zu, ja| ", "3|||Unknown|empty", "4|a b|4|Unknown|x", "5|--x|5|Unknown|x");
	}

	@Test
	void numberFormat() throws Exception {
		String numbers = table("S", "n", "1234567.891", "-1234.5", "abc", "", "12-", "1.234,56", "0.125", "1,234.56");
		String point = "<decimalSeparator>.</decimalSeparator>";
		TestProject p = project("numberformat", numbers,
				function("german", "NumberFormat", "n", "<pattern>#,##0.00</pattern><decimalSeparator>,</decimalSeparator><groupingSeparator>.</groupingSeparator>"),
				function("none", "NumberFormat", "n", ""), function("default", "NumberFormat", "n", "<pattern>0.00</pattern><default>n/a</default>" + point),
				function("left", "NumberFormat", "n", "<pattern>0.0</pattern><moveSign>left</moveSign>" + point),
				function("right", "NumberFormat", "n", "<pattern>0.0</pattern><moveSign>right</moveSign>" + point),
				function("exponent", "NumberFormat", "n", "<pattern>0.00E0</pattern><exponentialFormat>E+0</exponentialFormat>" + point));
		// a value half way between two is rounded to the even one
		p.assertRows("transforms.T", "n|german|none|default|left|right|exponent", "1234567.891|1.234.567,89|1234567.891|1234567.89|1234567.9|1234567.9|1.23E+6",
				"-1234.5|-1.234,50|-1234.5|-1234.50|-1234.5|1234.5-|-1.23E+3", "abc|abc|abc|n/a|abc|abc|abc", "||||||", "12-|12-|12-|n/a|-12.0|12-|12-",
				"1.234,56|1.234,56|1234.56|1234.56|1234.6|1234.6|1.23E+3", "0.125|0,12|0.125|0.12|0.1|0.1|1.25E-1",
				"1,234.56|1,234.56|1,234.56|n/a|1,234.56|1,234.56|1,234.56");
		assertTrue(project("numberformat-invalid", numbers, function("f", "NumberFormat", "n", "<pattern>0.0.0</pattern>")).fails("transforms.T").contains("pattern"));
	}

	@Test
	void aggregation() throws Exception {
		String numbers = table("S", "a|b|c", "1|2|3", "0.5|1,5|-4", "1|3|", "abc|1|1", "1.234,5|1|1", "1,234.5|1|1", "||");
		String[] modes = { "sum", "min", "max", "avg", "count" };
		String[] functions = new String[modes.length];
		for (int i = 0; i < modes.length; i++) {
			functions[i] = function(modes[i], "Aggregation", "a;b;c", "<aggregate>" + modes[i] + "</aggregate>");
		}
		TestProject p = project("aggregation", numbers, functions);
		// one value that is no number leaves no result; an empty one adds nothing to a sum
		p.assertRows("transforms.T", "a|b|c|sum|min|max|avg|count", "1|2|3|6|1|3|2|3", "0.5|1,5|-4|-2|-4|1.5|-0.6666666666666666|3", "1|3||4||||3", "abc|1|1|||||3", "1.234,5|1|1|1236.5|1|1234.5|412.1666666666667|3", "1,234.5|1|1|||||3",
				"|||0||||3");
		assertEquals(3 + 4 + 4 + 3, p.warnings("transforms.T").size());
	}

	@Test
	void rowNumber() throws Exception {
		TestProject p = project("rownumber", table("S", "g|h", "x|1", "x|1", "x|2", "y|2", "y|2", "x|2"), function("n", "RowNumber", "", ""),
				function("from10", "RowNumber", "", "<start>10</start>"), function("group", "RowNumber", "g", ""), function("group2", "RowNumber", "g;h", "<start>0</start>"));
		p.assertRows("transforms.T", "g|h|n|from10|group|group2", "x|1|1|10|1|0", "x|1|2|11|2|1", "x|2|3|12|3|0", "y|2|4|13|1|0", "y|2|5|14|2|1", "x|2|6|15|1|0");
	}

	/** Rows are worked on in parallel, in blocks; the numbers stay in order, also those a script makes from the row's values. */
	@Test
	void manyRows() throws Exception {
		TestProject p = new TestProject("functions-many", "<extract name=\"S\" type=\"Count\"><start>1</start><end>5000</end><alias>i</alias></extract>",
				transform(function("n", "RowNumber", "", ""), function("s", "Groovy", "<input nameref=\"i\" type=\"Integer\"/>", "<script>i * 2</script><type>Integer</type>")),
				transform(function("s", "Groovy", "<input nameref=\"i\" type=\"Integer\"/>", "<script>i * 2</script><type>Integer</type>")).replace("\"T\"", "\"P\""));
		List<String> serial = p.rows("transforms.T");
		List<String> parallel = p.rows("transforms.P");
		assertEquals(5001, serial.size());
		assertEquals(5001, parallel.size());
		for (int i = 1; i <= 5000; i++) {
			assertEquals(i + "|" + i + "|" + 2 * i, serial.get(i));
			assertEquals(i + "|" + 2 * i, parallel.get(i));
		}
	}

	@Test
	void lookup() throws Exception {
		String list = table("L", "id|sub|name|num", "1|a|Eins|1.5", "1|b|Uno|2", "2|a|Zwei|3", "3|a||4");
		TestProject p = new TestProject("functions-lookup", TEXT, list,
				transform(function("name", "Lookup", "k", "<source>L</source><from>id</from><to>name</to>"),
						function("default", "Lookup", "k", "<source>L</source><from>id</from><to>name</to><default>?</default>"),
						function("two", "Lookup", "k;<input constant=\"a\"/>", "<source>L</source><from>id,sub</from><to>num</to><default>#space</default>")),
				"<transform name=\"Tree\" type=\"TreePC\"><sources><source nameref=\"PC\"/></sources><target><parent><input nameref=\"p\"/></parent><child><input nameref=\"c\"/></child></target></transform>",
				table("PC", "p|c", "|1", "1|2", "1|4"),
				transform(function("parent", "Lookup", "k", "<source>Tree</source><from>:child</from><to>:parent</to><treeformat>pcwa</treeformat><default>-</default>")).replace("\"T\"", "\"Parents\""));
		// the last of several rows with a key counts; an empty value that was found is no missing one
		p.assertRows("transforms.T", "k|v|name|default|two", "1|A-B-C|Uno|Uno|1.5", "2|Müller|Zwei|Zwei|3", "3||||4", "4|a b||?| ", "5|--x||?| ");
		p.assertRows("transforms.Parents", "k|v|parent", "1|A-B-C|", "2|Müller|1", "3||-", "4|a b|1", "5|--x|-");
		project("lookup-empty", TEXT, function("f", "Lookup", "k", "<source>S</source><from>v</from><to>k</to><default>?</default>")).assertRows("transforms.T", "k|v|f",
				"1|A-B-C|?", "2|Müller|?", "3||?", "4|a b|?", "5|--x|?");
	}

	/** A list that can't be read is a failure, not a list in which nothing is found. */
	@Test
	void lookupInABrokenSource() throws Exception {
		String late = "<extract name=\"L\" type=\"Relational\"><connection nameref=\"db\"/><query>select x as \"id\", 10 / (3 - x) as \"v\" from system_range(1, 5)</query></extract>";
		TestProject p = new TestProject("functions-lookup-broken", TEXT, h2("db", "functions-lookup"), late, transform(function("f", "Lookup", "k", "<source>L</source><from>id</from><to>v</to>")));
		assertTrue(p.fails("transforms.T").contains("Division by zero"));
		p = new TestProject("functions-lookup-column", TEXT, table("L", "id|v", "1|x"), transform(function("f", "Lookup", "k", "<source>L</source><from>id</from><to>nope</to>")));
		assertTrue(p.fails("transforms.T").contains("Column nope not found"));
	}

	@Test
	void groovy() throws Exception {
		TestProject p = project("groovy", table("S", "Revenue|Cost|k", "10|4|1", "0|4|1", "|1|2", "abc|1|2"),
				function("margin", "Groovy", "<input nameref=\"Revenue\" type=\"Double\"/>;<input nameref=\"Cost\" type=\"Double\"/>",
						"<script>Revenue == 0 ? 0 : (Revenue - Cost) / Revenue</script><type>Double</type>"),
				function("text", "Groovy", "<input nameref=\"Revenue\" alias=\"r\"/>;k", "<script>r + '/' + _input2 + 'ü'</script>"), function("nothing", "Groovy", "k", "<script>null</script>"),
				function("long", "Groovy", "<input nameref=\"Cost\" type=\"Long\"/>", "<script>Cost * 10000000000</script><type>Long</type>"),
				function("bool", "Groovy", "<input nameref=\"Cost\" type=\"Integer\"/>", "<script>Cost &gt; 1</script><type>Boolean</type>"));
		// an empty number is 0; a text that is no number leaves no result and warns
		p.assertRows("transforms.T", "Revenue|Cost|k|margin|text|nothing|long|bool", "10|4|1|0.6|10/1ü||40000000000|true", "0|4|1|0|0/1ü||40000000000|true", "|1|2|0|/2ü||10000000000|false",
				"abc|1|2||abc/2ü||10000000000|false");
		assertTrue(p.warnings("transforms.T").get(0).contains("Failed to convert value abc"));
	}

	@Test
	void aScriptThatFails() throws Exception {
		TestProject p = project("groovy-row", TEXT, function("f", "Groovy", "k", "<script>if (k == '2') throw new RuntimeException('no two'); k</script>"));
		p.assertRows("transforms.T", "k|v|f", "1|A-B-C|1", "2|Müller|", "3||3", "4|a b|4", "5|--x|5");
		assertTrue(p.warnings("transforms.T").get(0).contains("no two"));
		assertTrue(project("groovy-syntax", TEXT, function("f", "Groovy", "k", "<script>k +* 1</script>")).fails("transforms.T").contains("Unexpected input"));
	}

	/** The result for the same inputs is taken again, unless buffered is false. */
	@Test
	void buffered() throws Exception {
		String random = "<script>Math.random()</script>";
		List<String> rows = project("groovy-buffered", table("S", "k", "1", "1"), function("same", "Groovy", "k", random), function("new", "Groovy", "k", random + "<buffered>false</buffered>")).rows("transforms.T");
		String[] first = rows.get(1).split("\\|");
		String[] second = rows.get(2).split("\\|");
		assertEquals(first[1], second[1]);
		assertNotEquals(first[2], second[2]);
	}
}
