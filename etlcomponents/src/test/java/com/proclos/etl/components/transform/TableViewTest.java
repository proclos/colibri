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

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The transform TableView: its filter, its order and its range, alone and together. */
class TableViewTest {

	private static final String ROWS = table("S", "k|n", "b|2", "A|10", "c|1", "|7", "ä|-3", "b|4");

	private static String view(String content) {
		return "<transform name=\"T\" type=\"TableView\"><sources><source nameref=\"S\"/></sources>" + content + "</transform>";
	}

	private static String filter(String type, String... inputs) {
		return "<filter type=\"" + type + "\">" + String.join("", inputs) + "</filter>";
	}

	private static String input(String name, String... conditions) {
		StringBuilder xml = new StringBuilder("<input nameref=\"" + name + "\">");
		for (String c : conditions) {
			String[] parts = c.split(" ", 4); // type operator ignoreCase value
			xml.append("<condition type=\"" + parts[0] + "\" operator=\"" + parts[1] + "\" ignoreCase=\"" + parts[2] + "\"" + (parts.length > 3 ? " value=\"" + parts[3] + "\"" : "") + "/>");
		}
		return xml + "</input>";
	}

	private static void rows(String name, String content, String... expected) throws Exception {
		String[] all = new String[expected.length + 1];
		all[0] = "k|n";
		System.arraycopy(expected, 0, all, 1, expected.length);
		new TestProject("view-" + name, ROWS, view(content)).assertRows("transforms.T", all);
	}

	@Test
	void filters() throws Exception {
		rows("equal", filter("and", input("k", "accept equal true B")), "b|2", "b|4");
		rows("case", filter("and", input("k", "accept equal false B")));
		rows("deny", filter("and", input("k", "deny equal true b")), "A|10", "c|1", "|7", "ä|-3");
		rows("both", filter("and", input("k", "accept like true [a-c]", "deny equal true c")), "b|2", "A|10", "b|4");
		rows("and", filter("and", input("k", "accept equal true b"), input("n", "accept inRange true [3,]")), "b|4");
		rows("or", filter("or", input("k", "accept equal true c"), input("n", "accept inRange true (2,7]")), "c|1", "|7", "b|4");
		rows("empty", filter("and", input("k", "accept isEmpty true")), "|7");
		rows("not-empty", filter("and", input("k", "deny isEmpty true")), "b|2", "A|10", "c|1", "ä|-3", "b|4");
		rows("contains", filter("and", input("n", "accept contains true 1")), "A|10", "c|1");
		rows("negative", filter("and", input("n", "accept inRange true [,1]")), "c|1", "ä|-3");
	}

	@Test
	void ranges() throws Exception {
		rows("start", "<start>3</start>", "c|1", "|7", "ä|-3", "b|4");
		rows("end", "<end>2</end>", "b|2", "A|10");
		rows("range", "<start>2</start><end>4</end>", "A|10", "c|1", "|7");
		rows("beyond", "<start>5</start><end>99</end>", "ä|-3", "b|4");
		rows("after", "<start>7</start>");
		rows("filtered", filter("and", input("k", "deny isEmpty true")) + "<start>3</start><end>4</end>", "c|1", "ä|-3"); // counted after the filter
		assertTrue(new TestProject("view-wrong", ROWS, view("<start>4</start><end>2</end>")).fails("transforms.T").contains("end line"));
	}

	@Test
	void order() throws Exception {
		String byBoth = "<sorter><input nameref=\"k\" order=\"desc\"/><input nameref=\"n\"/></sorter>";
		String filter = filter("and", input("k", "accept like true ^[a-c]$"));
		rows("sorted", filter + byBoth, "c|1", "b|2", "b|4", "A|10");
		rows("sorted-range", filter + byBoth + "<start>2</start><end>3</end>", "b|2", "b|4");
		rows("sorted-start", filter + byBoth + "<start>3</start>", "b|4", "A|10");
		rows("sorted-text", "<sorter><input nameref=\"n\" order=\"asc\"/></sorter><end>3</end>", "ä|-3", "c|1", "A|10"); // as text: 10 before 2
		rows("sorted-none", "<sorter><input nameref=\"k\" order=\"none\"/></sorter>", "b|2", "A|10", "c|1", "|7", "ä|-3", "b|4");
		rows("sorted-first", filter + "<sorter><input nameref=\"k\" order=\"none\"/><input nameref=\"n\" order=\"desc\"/></sorter>", "b|4", "b|2", "A|10", "c|1");
	}

	@Test
	void whatIsWrongIsSaid() throws Exception {
		assertTrue(new TestProject("view-nothing", ROWS, view("")).fails("transforms.T").contains("is expected"));
		String reason = new TestProject("view-column", ROWS, view(filter("and", input("x", "accept equal true b")))).fails("transforms.T");
		assertTrue(reason.contains("x"), reason);
		reason = new TestProject("view-sorter", ROWS, view("<sorter><input nameref=\"x\"/></sorter>")).fails("transforms.T");
		assertTrue(reason.contains("x"), reason);
		reason = new TestProject("view-range", ROWS, view(filter("and", input("n", "accept inRange true [a,b]")))).fails("transforms.T");
		assertTrue(reason.contains("[a,b]"), reason);
		assertEquals(0, new TestProject("view-ok", ROWS, view("<end>1</end>")).warnings("transforms.T").size());
	}
}
