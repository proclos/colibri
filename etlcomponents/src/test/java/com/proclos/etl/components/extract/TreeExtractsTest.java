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

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** Trees written into the project: Tree (nested) and ConstantTree (rows of level and element). */
class TreeExtractsTest {

	private static final String TREE = "<extract name=\"X\" type=\"Tree\"><constants><constant name=\"G\"><constant name=\"S\"><attribute name=\"U\"> a &amp; b </attribute></constant><constant name=\"C\" weight=\"-1\"/></constant>"
			+ "<constant name=\"N\" type=\"string\"><attribute name=\"Num\" type=\"numeric\">1.5</attribute></constant></constants></extract>";

	private static String rows(String format) {
		return "<transform name=\"R\" type=\"FieldTransform\"><sources><source nameref=\"X\" format=\"" + format + "\"/></sources></transform>";
	}

	@Test
	void nestedConstants() throws Exception {
		new TestProject("tree-pcwa", TREE, rows("pcwa")).assertRows("transforms.R", ":parent|:child|:weight|U|Num", "|G|1.0||0", "G|S|1.0|a & b|0", "G|C|-1.0||0", "|N|1.0||1.5");
		new TestProject("tree-lewta", TREE, rows("lewta")).assertRows("transforms.R", ":level|:element|:weight|:nodetype|U|Num", "1|G|1|C||", "2|S|1|N|a & b|", "2|C|-1|N||", "1|N|1|S||1.5");
		new TestProject("tree-fh", TREE, rows("fh")).assertRows("transforms.R", "level1|level2", "G|S", "G|C", "N|");
	}

	@Test
	void aTreeThatIsNoTree() throws Exception {
		assertTrue(new TestProject("tree-weight", TREE.replace("-1", "0,5")).fails("extracts.X").contains("'0,5' is not a valid value"));
		TestProject p = new TestProject("tree-cycle",
				"<extract name=\"X\" type=\"Tree\"><constants><constant name=\"A\"><constant name=\"B\"><constant name=\"A\"/></constant></constant></constants></extract>");
		p.assertRows("extracts.X", ":parent|:child|:weight", "|A|1.0", "A|B|1.0");
		assertTrue(p.warnings("extracts.X").get(0).contains("circular reference"));
	}

	private static String constantTree(String... rows) {
		StringBuilder xml = new StringBuilder("<extract name=\"X\" type=\"ConstantTree\"><data><header><value>:level</value><value>:element</value><value>:weight</value><value>:nodetype</value><value>Name</value></header>");
		for (String row : rows) {
			xml.append("<row><value>" + String.join("</value><value>", row.split("\\|", -1)) + "</value></row>");
		}
		return xml.append("</data></extract>").toString();
	}

	@Test
	void constantRows() throws Exception {
		new TestProject("consttree", constantTree("1|All|1||alle", "2|A||N|ä", "2|B|-1|S", "3|b1", "2|C|0.5||c")).assertRows("extracts.X", ":parent|:child|:weight|Name", "|All|1.0|alle", "All|A|1.0|ä",
				"All|B|-1.0|", "B|b1|1.0|", "All|C|0.5|c");
		new TestProject("consttree-none", constantTree()).assertRows("extracts.X", ":parent|:child|:weight|Name");
		assertTrue(new TestProject("consttree-type", constantTree("1|All|1|numeric|")).fails("extracts.X").contains("not a valid element type"));
	}
}
