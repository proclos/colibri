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

/** Trees from levels (TreeFH), from level numbers (TreeLE) and from other trees (TreeJoin), read as parent, child, weight, attributes. */
class TreesTest {

	private static final String COLUMNS = ":parent|:child|:weight";
	private static final String ORGANISATION = table("S", "dep|div|name|w", "D1|A|Eins|1", "D1|B|Eins|-1", "D2|C|Zwei|0.5", "|E|Ohne|1", "D2||Zwei|1", "D3|D3|Selbst|1");

	private static String levels(String attributes) {
		return "<transform name=\"T\" type=\"TreeFH\"><sources><source nameref=\"S\"/></sources><target" + attributes
				+ "><attributes><attribute name=\"Name\"/></attributes><levels><level><input constant=\"All\"/></level><level><input nameref=\"dep\"/><attributes><attribute name=\"Name\"><input nameref=\"name\"/></attribute></attributes></level>"
				+ "<level><weight nameref=\"w\"/><input nameref=\"div\"/></level></levels></target></transform>";
	}

	private static String tree(String type, String name, String source, String target) {
		return "<transform name=\"" + name + "\" type=\"" + type + "\"><sources><source nameref=\"" + source + "\"/></sources><target>" + target + "</target></transform>";
	}

	/** The transform Rows: the tree as rows. */
	private static String rows(String tree) {
		return "<transform name=\"Rows\" type=\"FieldTransform\"><sources><source nameref=\"" + tree + "\" format=\"pcwa\"/></sources></transform>";
	}

	private static String join(String... sources) {
		StringBuilder xml = new StringBuilder("<transform name=\"T\" type=\"TreeJoin\"><sources>");
		for (String source : sources) {
			xml.append("<source nameref=\"" + source + "/>");
		}
		return xml.append("</sources></transform>").toString();
	}

	private static TestProject joined(String name, String... sources) throws Exception {
		String target = "<parent><input nameref=\"p\"/></parent><child><input nameref=\"c\"/></child>";
		return new TestProject("trees-join-" + name, table("S1", "p|c", "|A", "A|a1", "A|a2"), table("S2", "p|c", "|B", "B|a1", "B|b1"), tree("TreePC", "T1", "S1", target), tree("TreePC", "T2", "S2", target),
				join(sources), rows("T"));
	}

	@Test
	void levelsWithEmptyOnes() throws Exception {
		TestProject p = new TestProject("trees-fh", ORGANISATION, levels(" skipEmpty=\"false\""), rows("T"));
		// below an empty level nothing is taken; an element isn't put below itself
		p.assertRows("transforms.Rows", COLUMNS + "|Name", "|All|1.0|", "All|D1|1.0|Eins", "D1|A|1.0|", "D1|B|-1.0|", "All|D2|1.0|Zwei", "D2|C|0.5|", "All|D3|1.0|Selbst");
		assertTrue(p.warnings("transforms.Rows").get(0).contains("value E of level3 has empty parent"));
		p = new TestProject("trees-fh-skip", ORGANISATION, levels(""), rows("T")); // the default: the empty level is skipped
		p.assertRows("transforms.Rows", COLUMNS + "|Name", "|All|1.0|", "All|D1|1.0|Eins", "D1|A|1.0|", "D1|B|-1.0|", "All|D2|1.0|Zwei", "D2|C|0.5|", "All|E|1.0|", "All|D3|1.0|Selbst");
	}

	@Test
	void aDefaultElementIsAdded() throws Exception {
		new TestProject("trees-fh-default", table("S", "dep|div|name|w", "D1|A|Eins|1"), levels(" default=\"Other\" parent=\"All\""), rows("T")).assertRows("transforms.Rows", COLUMNS + "|Name", "|All|1.0|",
				"All|D1|1.0|Eins", "D1|A|1.0|", "All|Other|1.0|");
	}

	/** An element with several parents: all, the first or the last of them. */
	@Test
	void consolidationMode() throws Exception {
		String source = table("S", "dep|div|name|w", "D1|A|Eins|1", "D2|A|Zwei|1");
		String[] expected = { "D1|A|1.0|\nD2|A|1.0|", "D1|A|1.0|", "D2|A|1.0|" };
		String[] modes = { "multiple", "first", "last" };
		for (int i = 0; i < modes.length; i++) {
			TestProject p = new TestProject("trees-fh-" + modes[i], source, levels("").replace("<target", "<consolidationMode>" + modes[i] + "</consolidationMode><target"), rows("T"));
			String links = String.join("\n", p.rows("transforms.Rows").stream().filter(r -> r.contains("|A|")).toList());
			org.junit.jupiter.api.Assertions.assertEquals(expected[i], links, modes[i]);
		}
	}

	@Test
	void levelNumbers() throws Exception {
		String source = table("S", "l|e|w|n", "1|All|1|alles", "2|A|1|a", "3|a1|2|ä1", "3|a2||a2", "x|bad|1|x", "2|B|-1|b", "1|Top|1|top", "2|a1|1|ä1", "4|deep|1|d");
		String target = "<level><input nameref=\"l\"/></level><element><input nameref=\"e\"/></element><weight><input nameref=\"w\"/></weight><attributes><attribute name=\"Name\"><input nameref=\"n\"/></attribute></attributes>";
		TestProject p = new TestProject("trees-le", source, tree("TreeLE", "T", "S", target), rows("T"));
		p.assertRows("transforms.Rows", COLUMNS + "|Name", "|All|1.0|alles", "All|A|1.0|a", "A|a1|2.0|ä1", "Top|a1|1.0|ä1", "a1|deep|1.0|d", "A|a2|1.0|a2", "All|B|-1.0|b", "|Top|1.0|top");
		assertTrue(p.warnings("transforms.Rows").get(0).contains("Invalid level x. The element bad is ignored."));
		p = new TestProject("trees-le-base", table("S", "l|e", "2|A", "1|B"), tree("TreeLE", "T", "S", target.substring(0, target.indexOf("<weight>"))), rows("T"));
		assertTrue(p.fails("transforms.Rows").contains("less than the base level"));
	}

	@Test
	void treesAreJoined() throws Exception {
		joined("top", "T1\"", "T2\"").assertRows("transforms.Rows", COLUMNS, "|A|1.0", "A|a1|1.0", "B|a1|1.0", "A|a2|1.0", "|B|1.0", "B|b1|1.0");
		joined("new", "T1\" root=\"All\"", "T2\" root=\"All\" weight=\"-1\"").assertRows("transforms.Rows", COLUMNS, "|All|1.0", "All|A|1.0", "A|a1|1.0", "B|a1|1.0", "A|a2|1.0", "All|B|-1.0", "B|b1|1.0");
		joined("below", "T1\"", "T2\" root=\"A\" weight=\"0.5\"").assertRows("transforms.Rows", COLUMNS, "|A|1.0", "A|a1|1.0", "B|a1|1.0", "A|a2|1.0", "A|B|0.5", "B|b1|1.0");
	}

	/** A link that would put an element below itself is left out with a warning. */
	@Test
	void aTreeIsNotPutBelowItself() throws Exception {
		String[] tree = { COLUMNS, "|A|1.0", "A|a1|1.0", "A|a2|1.0" };
		TestProject p = joined("self", "T1\" root=\"A\"");
		p.assertRows("transforms.Rows", tree);
		assertTrue(p.warnings("transforms.Rows").get(0).contains("cannot be consolidated under itself"));
		p = joined("cycle", "T1\"", "T1\" root=\"a1\"");
		p.assertRows("transforms.Rows", tree);
		assertTrue(p.warnings("transforms.Rows").get(0).contains("circular reference"));
	}
}
