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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** Transforms with a tree as source: TreeView, TreeNodes and TreeXSLT; and FieldList, the columns of a source. */
class TreeTransformsTest {

	private static final String[] ROWS = { "p|c|Name|n", "All|EU|Europa|3", "EU|AT|Österreich & Co|2", "EU|DE|<Deutschland>|1", "All|US|USA|4" };
	private static final String TREE = "<transform name=\"Tree\" type=\"TreePC\"><sources><source nameref=\"S\"/></sources><target><parent><input nameref=\"p\"/></parent><child><input nameref=\"c\"/></child>"
			+ "<attributes><attribute name=\"Name\"><input nameref=\"Name\"/></attribute><attribute name=\"n\"><input nameref=\"n\"/></attribute></attributes></target></transform>";

	private static String transform(String type, String xml) {
		return "<transform name=\"T\" type=\"" + type + "\"><sources><source nameref=\"Tree\"/></sources>" + xml + "</transform>";
	}

	private static String query(String... conditions) {
		return "<query><conditions>" + String.join("", conditions) + "</conditions></query>";
	}

	private static TestProject project(String xml) throws Exception {
		return new TestProject("tree-transforms-" + System.nanoTime(), table("S", ROWS), TREE, xml,
				"<transform name=\"Rows\" type=\"FieldTransform\"><sources><source nameref=\"T\" format=\"pcwa\"/></sources></transform>");
	}

	@Test
	void treeView() throws Exception {
		String head = ":parent|:child|:weight|Name|n";
		String europe = query("<condition type=\"accept\" operator=\"equal\" value=\"EU\" mode=\"nodesToBases\"/>");
		project(transform("TreeView", "")).assertRows("transforms.Rows", head, "|All|1.0||", "All|EU|1.0|Europa|3", "EU|AT|1.0|Österreich & Co|2", "EU|DE|1.0|<Deutschland>|1", "All|US|1.0|USA|4");
		project(transform("TreeView", europe)).assertRows("transforms.Rows", head, "|EU|1.0|Europa|3", "EU|AT|1.0|Österreich & Co|2", "EU|DE|1.0|<Deutschland>|1");
		project(transform("TreeView", europe + "<sorter><input name=\":element\" order=\"desc\"/></sorter>")).assertRows("transforms.Rows", head, "|EU|1.0|Europa|3", "EU|DE|1.0|<Deutschland>|1",
				"EU|AT|1.0|Österreich & Co|2");
		project(transform("TreeView", "<sorter><input name=\"Name\" order=\"desc\"/></sorter>")).assertRows("transforms.Rows", head, "|All|1.0||", "All|US|1.0|USA|4", "All|EU|1.0|Europa|3",
				"EU|AT|1.0|Österreich & Co|2", "EU|DE|1.0|<Deutschland>|1");
		project(transform("TreeView", query("<condition type=\"accept\" operator=\"equal\" value=\"nope\"/>"))).assertRows("transforms.Rows", head);
	}

	@Test
	void treeNodes() throws Exception {
		String upper = "<functions><function name=\"Upper\" type=\"UpperLower\"><inputs><input nameref=\"Name\"/></inputs><parameters><case>upper</case></parameters></function></functions>";
		project(transform("TreeNodes", "")).assertRows("transforms.Rows", ":parent|:child|:weight|Name|n", "|All|1.0||", "All|EU|1.0|Europa|3", "EU|AT|1.0|Österreich & Co|2", "EU|DE|1.0|<Deutschland>|1",
				"All|US|1.0|USA|4");
		project(transform("TreeNodes", upper)).assertRows("transforms.Rows", ":parent|:child|:weight|Name|n|Upper", "|All|1.0|||", "All|EU|1.0|Europa|3|EUROPA", "EU|AT|1.0|Österreich & Co|2|ÖSTERREICH & CO",
				"EU|DE|1.0|<Deutschland>|1|<DEUTSCHLAND>", "All|US|1.0|USA|4|USA");
		String target = "<target><attributes><attribute name=\"Name\"><input nameref=\"Upper\"/></attribute></attributes></target>";
		project(transform("TreeNodes", upper + target)).assertRows("transforms.Rows", ":parent|:child|:weight|Name", "|All|1.0|", "All|EU|1.0|EUROPA", "EU|AT|1.0|ÖSTERREICH & CO", "EU|DE|1.0|<DEUTSCHLAND>", "All|US|1.0|USA");
		// the query chooses the elements worked on, the rest of the tree stays
		project(transform("TreeNodes", query("<condition type=\"accept\" operator=\"equal\" value=\"EU\" mode=\"nodesToBases\"/>") + upper)).assertRows("transforms.Rows", ":parent|:child|:weight|Name|n|Upper", "|All|1.0|||",
				"All|EU|1.0|Europa|3|EUROPA", "EU|AT|1.0|Österreich & Co|2|ÖSTERREICH & CO", "EU|DE|1.0|<Deutschland>|1|<DEUTSCHLAND>", "All|US|1.0|USA|4|");
	}

	private static String xslt(String normalizer, String templates) {
		return transform("TreeXSLT", "<normalizer>" + normalizer + "</normalizer><xslt><![CDATA[<xsl:stylesheet version=\"1.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">"
				+ "<xsl:template match=\"@*|node()\"><xsl:copy><xsl:apply-templates select=\"@*|node()\"/></xsl:copy></xsl:template>" + templates + "</xsl:stylesheet>]]></xslt>");
	}

	/** The texts stay as they are, whatever XML makes of their characters. */
	@Test
	void treeXslt() throws Exception {
		String names = "<xmlelement>:element</xmlelement><xmlcontent>Name</xmlcontent><etlelement>:element</etlelement>";
		project(xslt(names, "")).assertRows("transforms.Rows", ":parent|:child|:weight|n|Name", "|All|1.0||", "All|EU|1.0|3|Europa", "EU|AT|1.0|2|Österreich & Co", "EU|DE|1.0|1|<Deutschland>", "All|US|1.0|4|USA");
		project(xslt(names, "<xsl:template match=\"EU\"/>")).assertRows("transforms.Rows", ":parent|:child|:weight|n|Name", "|All|1.0||", "All|US|1.0|4|USA");
		project(xslt(names, "<xsl:template match=\"US\"><States n=\"{@n}\">a &amp;amp; b</States></xsl:template><xsl:template match=\"EU\"/>")).assertRows("transforms.Rows", ":parent|:child|:weight|n|Name", "|All|1.0||",
				"All|States|1.0|4|a &amp; b");
		String prefixed = "<extract name=\"Tree\" type=\"XmlTree\"><connection nameref=\"In\"/></extract>";
		String in = "<connection name=\"In\" type=\"XmlFile\"><location>FileSystem</location><database>" + TestProject.file("treexslt.xml", "<a xmlns:c=\"urn:c\"><c:b>1</c:b><b>2</b></a>") + "</database></connection>";
		new TestProject("tree-xslt-prefix", in, prefixed, xslt("<xmlelement>_OrigName</xmlelement><xmlcontent>_OrigContent</xmlcontent><etlelement>:content</etlelement>", "<xsl:template match=\"c:b\" xmlns:c=\"urn:c\"/><xsl:template match=\"a\"><a>root<xsl:apply-templates select=\"*\"/></a></xsl:template>"),
				"<transform name=\"Rows\" type=\"FieldTransform\"><sources><source nameref=\"T\" format=\"pcw\"/></sources></transform>").assertRows("transforms.Rows", ":parent|:child|:weight", "|root|1.0", "root|2|1.0");
		assertTrue(project(xslt(names, "<xsl:template match=")).fails("transforms.T").length() > 10);
	}

	@Test
	void fieldList() throws Exception {
		String list = "<transform name=\"T\" type=\"FieldList\"><sources><source nameref=\"S\"/></sources>%s</transform>";
		project(list.formatted("")).assertRows("transforms.T", "Column", "p", "c", "Name", "n");
		project(list.formatted("<alias>Spalte</alias>")).assertRows("transforms.T", "Spalte", "p", "c", "Name", "n");
		new TestProject("field-list-empty", table("S", "a|b"), list.formatted("")).assertRows("transforms.T", "Column", "a", "b");
	}
}
