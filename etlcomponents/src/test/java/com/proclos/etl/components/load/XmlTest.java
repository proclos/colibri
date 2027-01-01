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

/** XML documents as rows: the connection XmlFile, the extract and the load Xml. */
class XmlTest {

	private static final String CATALOG = "<c:catalog xmlns:c=\"urn:c\" xmlns=\"urn:d\"><c:item id=\"1\"><name>Tür &amp; Tor</name><name>zweiter</name></c:item><c:item id=\"2\"><price>1.5</price></c:item><c:item id=\"3\"><name/></c:item></c:catalog>";
	private static final String XSD = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:include schemaLocation=\"types.xsd\"/><xs:element name=\"catalog\"><xs:complexType><xs:sequence><xs:element name=\"item\" type=\"item\" minOccurs=\"0\" maxOccurs=\"unbounded\"/></xs:sequence></xs:complexType></xs:element></xs:schema>";
	private static final String TYPES = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><!-- " + "ü".repeat(20000)
			+ " --><xs:complexType name=\"item\"><xs:sequence><xs:element name=\"name\" type=\"xs:string\"/><xs:element name=\"price\" type=\"xs:decimal\" minOccurs=\"0\"/></xs:sequence><xs:attribute name=\"id\" type=\"xs:int\" use=\"required\"/></xs:complexType></xs:schema>";

	private static String connection(String name, String path, String options) {
		return "<connection name=\"" + name + "\" type=\"XmlFile\"><location>FileSystem</location><database>" + path + "</database>" + options + "</connection>";
	}

	private static String extract(String level, String options, String... fields) {
		return "<extract name=\"E\" type=\"Xml\"><connection nameref=\"In\"/><query><level>" + level + "</level><fields><field>" + String.join("</field><field>", fields) + "</field></fields></query>" + options + "</extract>";
	}

	private static TestProject reads(String document, String options, String extract) throws Exception {
		String name = "xml-" + System.nanoTime();
		return new TestProject(name, connection("In", file("xml/" + name + ".xml", document), options), extract);
	}

	@Test
	void extracts() throws Exception {
		reads(CATALOG, "", extract("/catalog/item", "", "@id", "name", "price")).assertRows("extracts.E", "@id|name|price", "1|Tür & Tor|", "2||1.5", "3||");
		reads(CATALOG, "", extract("/catalog/item[@id &gt; 1]", "", "@id", "count(name)", "../item[1]/@id")).assertRows("extracts.E", "@id|count(name)|../item[1]/@id", "2|0|1", "3|1|1");
		reads(CATALOG, "", extract("/x:catalog/x:item", "<namespaces><namespace name=\"x\">urn:c</namespace><namespace name=\"y\">urn:d</namespace></namespaces>", "@id", "y:name")).assertRows("extracts.E", "@id|y:name", "1|Tür & Tor",
				"2|", "3|");
		reads(CATALOG, "", extract("/nothing", "", "@id")).assertRows("extracts.E", "@id");
		reads("\n garbage " + CATALOG, "", extract("/catalog/item", "", "@id", "name")).assertRows("extracts.E", "@id|name", "1|Tür & Tor", "2|", "3|");
		assertTrue(reads(CATALOG, "", extract("/catalog/item[", "", "@id")).fails("extracts.E").length() > 10);
	}

	@Test
	void stylesheet() throws Exception {
		String xslt = file("xml/filter.xslt", "<xsl:stylesheet version=\"1.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"><xsl:template match=\"/\"><all><xsl:for-each select=\"//*[@id]\"><row n=\"ü{@id}\"/></xsl:for-each></all></xsl:template></xsl:stylesheet>");
		reads(CATALOG, "<xslt>" + xslt + "</xslt>", extract("/all/row", "", "@n")).assertRows("extracts.E", "@n", "ü1", "ü2", "ü3");
	}

	@Test
	void validation() throws Exception {
		file("xml/types.xsd", TYPES);
		String xsd = "<xsd>" + file("xml/catalog.xsd", XSD) + "</xsd>";
		String good = "<catalog><item id=\"1\"><name>A</name></item></catalog>";
		String bad = "<catalog><item id=\"x\"><name>A</name></item></catalog>";
		String extract = extract("/catalog/item", "", "@id", "name");
		assertEquals(0, reads(good, xsd + "<validation>error</validation>", extract).warnings("extracts.E").size());
		assertEquals(0, reads(bad, xsd, extract).warnings("extracts.E").size());
		assertEquals(0, reads(bad, xsd + "<validation>info</validation>", extract).warnings("extracts.E").size());
		assertTrue(reads(bad, xsd + "<validation>warning</validation>", extract).warnings("extracts.E").getFirst().contains("XSD Validation error"));
		assertTrue(reads(bad, xsd + "<validation>error</validation>", extract).fails("extracts.E").contains("XSD Validation error"));
		assertTrue(reads(good, "<xsd>xml/missing.xsd</xsd><validation>error</validation>", extract).fails("extracts.E").contains("missing.xsd"));
	}

	private static String load(String mode, String options) {
		return "<load name=\"L\" type=\"Xml\"><connection nameref=\"Out\"/><source nameref=\"S\"/>" + (mode == null ? "" : "<mode>" + mode + "</mode>") + options + "</load>";
	}

	private static String column(String attributes, String input) {
		return "<column " + attributes + "><input " + input + "/></column>";
	}

	private static String body(String path) throws Exception {
		return read(path).replaceFirst("<\\?xml[^>]*\\?>", "").replaceAll(">\\s+<", "><").strip();
	}

	private static final String[] ROWS = { "id|name", "1|Tür & Tor", "2|", "3|<b>", "4|<b>" };

	private static String writes(String name, String options, String load, String... rows) throws Exception {
		new TestProject("xml-load-" + name, table("S", rows), connection("Out", "xml/out-" + name + ".xml", options), load).run("loads.L");
		return body("xml/out-" + name + ".xml");
	}

	@Test
	void withoutColumns() throws Exception {
		assertEquals("<data><header><value>id</value><value>name</value></header><row><value>1</value><value>Tür &amp; Tor</value></row><row><value>2</value><value/></row></data>",
				writes("tabular", "", load("create", ""), "id|name", "1|Tür & Tor", "2|").replaceAll(" (name|column)=\"[^\"]*\"", "").replace("<value></value>", "<value/>"));
	}

	@Test
	void columns() throws Exception {
		String columns = "<columns>" + column("xpath=\"item\" attribute=\"id\"", "nameref=\"id\"") + column("xpath=\"item/name\"", "nameref=\"name\"") + column("xpath=\"item/@src\"", "constant=\"s\"") + "</columns>";
		assertEquals("<catalog><item id=\"1\" src=\"s\"><name>Tür &amp; Tor</name></item><item id=\"2\" src=\"s\"><name/></item><item id=\"3\" src=\"s\"><name>&lt;b&gt;</name></item><item id=\"4\" src=\"s\"><name>&lt;b&gt;</name></item></catalog>",
				writes("columns", "", load("create", "<root>/catalog</root>" + columns), ROWS));
		assertEquals("<shop><catalog><item id=\"1\" src=\"s\"><name>a</name></item></catalog></shop>", writes("deep", "", load("create", "<root>/shop/catalog</root>" + columns), "id|name", "1|a"));
		assertEquals("<catalog xmlns=\"urn:c\"><item id=\"1\" src=\"s\"><name>a</name></item></catalog>", writes("namespace", "", load("create", "<root>/catalog</root><defaultNamespace>urn:c</defaultNamespace>" + columns), "id|name", "1|a"));
	}

	/** Without alwaysGenerate, equal elements following each other are one. */
	@Test
	void repeatedAndEmptyValues() throws Exception {
		String columns = "<root>/shop/all</root><columns>" + column("xpath=\"item\" attribute=\"k\"", "nameref=\"k\"") + column("xpath=\"item/v\"", "nameref=\"v\"") + "</columns>";
		String[] rows = { "k|v", "1|a", "1|b", "1|b", "2|" };
		assertEquals("<shop><all><item k=\"1\"><v>a</v><v>b</v></item><item k=\"2\"><v/></item></all></shop>", writes("merged", "", load("create", columns), rows));
		assertEquals("<shop><all><item k=\"1\"><v>a</v></item><item k=\"1\"><v>b</v></item><item k=\"1\"><v>b</v></item><item k=\"2\"><v/></item></all></shop>",
				writes("always", "", load("create", columns + "<alwaysGenerate>true</alwaysGenerate>"), rows));
		assertEquals("<shop><all><item k=\"1\"><v>a</v><v>b</v></item><item k=\"2\"/></all></shop>", writes("skip", "", load("create", columns + "<skipNull>true</skipNull>"), rows));
	}

	@Test
	void modes() throws Exception {
		String columns = "<root>/all</root><columns>" + column("xpath=\"b\" attribute=\"id\"", "nameref=\"id\"") + "</columns>";
		String former = "<all><b id=\"1\">former</b><old/></all>";
		String[][] expected = { { "add", "<all><b id=\"1\">former</b><old/><b id=\"1\"/><b id=\"2\"/></all>" }, { "insert", "<all><old/><b id=\"1\"/><b id=\"2\"/></all>" }, { "update", "<all><b id=\"1\"/><b id=\"2\"/></all>" },
				{ "delete", "<all><old/></all>" }, { "create", "<all><b id=\"1\"/><b id=\"2\"/></all>" } };
		for (String[] e : expected) {
			file("xml/out-mode-" + e[0] + ".xml", former);
			assertEquals(e[1], writes("mode-" + e[0], "", load(e[0], columns), "id", "1", "2"), e[0]);
		}
	}

	/** With a schema: the columns by path or by type and name. */
	@Test
	void withSchema() throws Exception {
		file("xml/types.xsd", TYPES);
		String xsd = "<xsd>" + file("xml/catalog.xsd", XSD) + "</xsd><validation>error</validation>";
		String paths = "<root>/catalog</root><columns>" + column("xpath=\"item\" attribute=\"id\"", "nameref=\"id\"") + column("xpath=\"item/name\"", "nameref=\"name\"") + column("xpath=\"item/price\"", "nameref=\"price\"") + "</columns>";
		String[] rows = { "id|name|price", "1|Tür & Tor|1.5", "2|b|", "2|b|" };
		String first = "<catalog><item id=\"1\"><name>Tür &amp; Tor</name><price>1.5</price></item><item id=\"2\"><name>b</name></item>";
		assertEquals(first + "</catalog>", writes("schema", xsd, load("create", paths + "<skipNull>true</skipNull>"), rows));
		assertEquals(first + "<item id=\"2\"><name>b</name></item></catalog>", writes("schema-always", xsd, load("create", paths + "<skipNull>true</skipNull><alwaysGenerate>true</alwaysGenerate>"), rows));
	}
}
