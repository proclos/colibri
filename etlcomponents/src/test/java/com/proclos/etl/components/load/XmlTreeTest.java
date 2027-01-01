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

package com.proclos.etl.components.load;

import static com.proclos.etl.components.TestProject.file;
import static com.proclos.etl.components.TestProject.read;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** XML documents as trees: the extract and the load XmlTree. */
class XmlTreeTest {

	private static final String CATALOG = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<catalog lang=\"de\">\n  <item id=\"1\">Tür &amp; Tor</item>\n  <item id=\"2\"><![CDATA[a < b]]> &amp;amp;\n    <part id=\"3\">x\ny</part>\n  </item>\n  <item id=\"4\"/>\n</catalog>";
	private static final String ROWS = "<transform name=\"Rows\" type=\"FieldTransform\"><sources><source nameref=\"Tree\" format=\"pcwa\"/></sources></transform>";

	private static String connection(String name, String path) {
		return "<connection name=\"" + name + "\" type=\"XmlFile\"><location>FileSystem</location><database>" + path + "</database></connection>";
	}

	private static String extract(String normalizer) {
		return "<extract name=\"Tree\" type=\"XmlTree\"><connection nameref=\"In\"/>" + normalizer + "</extract>";
	}

	private static TestProject reads(String document, String normalizer) throws Exception {
		String name = "xml-tree-" + System.nanoTime();
		return new TestProject(name, connection("In", file("xmltree/" + name + ".xml", document)), extract(normalizer), ROWS);
	}

	@Test
	void anyDocument() throws Exception {
		String head = ":parent|:child|:weight|";
		reads(CATALOG, "").assertRows("transforms.Rows", head + "lang|_OrigName|id|_OrigContent", "|catalogL0N1|1.0|de|catalog||", "catalogL0N1|itemL1N1|1.0||item|1|Tür & Tor", "catalogL0N1|itemL1N2|1.0||item|2|a < b &amp;",
				"itemL1N2|partL2N1|1.0||part|3|x\ny", "catalogL0N1|itemL1N3|1.0||item|4|");
		reads(CATALOG, "<normalizer><xmlelement>tag</xmlelement><xmlcontent>text</xmlcontent><etlelement>id</etlelement></normalizer>").assertRows("transforms.Rows", head + "lang|tag|id|text", "|catalogL0N1|1.0|de|catalog||",
				"catalogL0N1|1|1.0||item|1|Tür & Tor", "catalogL0N1|2|1.0||item|2|a < b &amp;", "2|3|1.0||part|3|x\ny", "catalogL0N1|4|1.0||item|4|");
		reads("<a><b>B1</b><c>C1</c></a>", "<normalizer><etlelement>:element</etlelement></normalizer>").assertRows("transforms.Rows", head + "_OrigName|_OrigContent", "|a|1.0|a|", "a|b|1.0|b|B1", "a|c|1.0|c|C1");
		reads("<a>A<b>B1</b></a>", "<normalizer><etlelement>:content</etlelement></normalizer>").assertRows("transforms.Rows", head + "_OrigName|_OrigContent", "|A|1.0|a|A", "A|B1|1.0|b|B1");
		assertTrue(reads("<a><b></a>", "").fails("extracts.Tree").contains("could not be parsed"));
	}

	private static String load(String mode, String options) {
		return "<load name=\"L\" type=\"XmlTree\"><connection nameref=\"Out\"/><source nameref=\"Tree\"/>" + (mode == null ? "" : "<mode>" + mode + "</mode>") + options + "</load>";
	}

	private static String body(String path) throws Exception {
		return read(path).replaceFirst("<\\?xml[^>]*\\?>", "").replaceAll(">\\s+<", "><").strip();
	}

	/** Read and written again, a document is the same. */
	@Test
	void roundTrip() throws Exception {
		TestProject p = new TestProject("xml-tree-round", connection("In", file("xmltree/round.xml", CATALOG.replace("</catalog>", "<c:item xmlns:c=\"urn:c\" id=\"5\">ns</c:item></catalog>"))), connection("Out", "xmltree/round-out.xml"), extract(""), load(null, ""),
				"<extract name=\"Again\" type=\"XmlTree\"><connection nameref=\"Out\"/></extract>", "<transform name=\"RowsAgain\" type=\"FieldTransform\"><sources><source nameref=\"Again\" format=\"pcwa\"/></sources></transform>", ROWS);
		p.run("loads.L");
		assertTrue(read("xmltree/round-out.xml").contains("<c:item xmlns:c=\"urn:c\" id=\"5\">ns</c:item>"), read("xmltree/round-out.xml"));
		assertEquals(p.rows("transforms.Rows"), p.rows("transforms.RowsAgain"));
	}

	@Test
	void treesWithoutXmlNames() throws Exception {
		String tree = "<transform name=\"Tree\" type=\"TreePC\"><sources><source nameref=\"S\"/></sources><target><parent><input nameref=\"p\"/></parent><child><input nameref=\"c\"/></child></target></transform>";
		String own = "<denormalizer><xmlelement>:element</xmlelement><etlelement>key</etlelement></denormalizer>";
		TestProject p = new TestProject("xml-tree-names", table("S", "p|c", "All|A", "A|B"), tree, connection("Out", "xmltree/names.xml"), load("create", own));
		p.run("loads.L");
		assertEquals("<All key=\"All\"><A key=\"A\"><B key=\"B\"/></A></All>", body("xmltree/names.xml"));
		assertTrue(new TestProject("xml-tree-empty", table("S", "p|c"), tree, connection("Out", "xmltree/empty.xml"), load("create", own)).fails("loads.L").contains("no elements"));
		assertTrue(new TestProject("xml-tree-create-root", table("S", "p|c", "All|A"), tree, connection("Out", "xmltree/root.xml"), load("create", "<root>/All</root>" + own)).fails("loads.L").contains("Root node"));
	}

	@Test
	void modes() throws Exception {
		String former = "<all><old id=\"0\">o</old><b id=\"1\">former</b></all>";
		String source = "<all><b id=\"1\">new</b><c id=\"2\">c</c></all>";
		String[][] expected = { { "add", "<all><old id=\"0\">o</old><b id=\"1\">former</b><b id=\"1\">new</b><c id=\"2\">c</c></all>" },
				{ "insert", "<all><old id=\"0\">o</old><b id=\"1\">new</b><c id=\"2\">c</c></all>" }, { "update", "<all><b id=\"1\">new</b><c id=\"2\">c</c></all>" }, { "delete", "<all><old id=\"0\">o</old></all>" } };
		for (String[] e : expected) {
			String path = file("xmltree/mode-" + e[0] + ".xml", former);
			new TestProject("xml-tree-mode-" + e[0], connection("In", file("xmltree/mode-in.xml", source)), connection("Out", path), extract(""), load(e[0], "<root>/all</root>")).run("loads.L");
			assertEquals(e[1], body(path), e[0]);
		}
	}
}
