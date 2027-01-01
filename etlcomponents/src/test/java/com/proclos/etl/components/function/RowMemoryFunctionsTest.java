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

import static com.proclos.etl.components.TestProject.table;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.BeforeEach;

import com.proclos.etl.components.TestProject;

/** Hash, Selector and the functions that look at the rows before: LastNonEmpty and Previous. */
class RowMemoryFunctionsTest {

	private String name;

	@BeforeEach
	void name(TestInfo info) {
		name = "memory-" + info.getTestMethod().orElseThrow().getName();
	}

	private TestProject project(String type, String inputs, String parameters, String... rows) throws Exception {
		return new TestProject(name + (parameters + inputs).hashCode(), table("In", rows), "<transform name=\"T\" type=\"FieldTransform\"><sources><source nameref=\"In\"/></sources><target><coordinates>"
				+ "<coordinate name=\"id\"><input nameref=\"id\"/></coordinate><coordinate name=\"r\"><input nameref=\"f\"/></coordinate></coordinates></target><functions><function name=\"f\" type=\"" + type
				+ "\"><inputs>" + inputs + "</inputs>" + (parameters.isEmpty() ? "" : "<parameters>" + parameters + "</parameters>") + "</function></functions></transform>");
	}

	private static final String V = "<input nameref=\"v\"/>";

	@Test
	void hash() throws Exception {
		// echo -n 'Anna|N|' | md5sum
		project("Hash", "<input nameref=\"v\"/><input constant=\"N\"/>", "", "id|v", "1|Anna", "2|anna", "3|Größe", "4|").assertRows("transforms.T", "id|r", "1|F6713217ABC1B4EF034AE3C6633A36B9", "2|7466FE121D494827C3413A34A8E16579", "3|36D41E57BE5BB9E577439E521896DB3E", "4|24EB46E832268B3A8C101A6EC5C9084A");
	}

	@Test
	void previous() throws Exception {
		String[] rows = { "id|v", "1|10", "2|10", "3|20", "4|10", "5|", "6|30" };
		project("Previous", V, "", rows).assertRows("transforms.T", "id|r", "1|", "2|10", "3|10", "4|20", "5|10", "6|");
		project("Previous", V, "<offset>2</offset><default>-</default>", rows).assertRows("transforms.T", "id|r", "1|-", "2|-", "3|10", "4|10", "5|20", "6|10");
	}

	@Test
	void previousWithAWrongOffset() throws Exception {
		org.junit.jupiter.api.Assertions.assertTrue(project("Previous", V, "<offset>0</offset>", "id|v", "1|1").fails("transforms.T").contains("offset"));
	}

	@Test
	void lastNonEmpty() throws Exception {
		String[] rows = { "id|v", "1|", "2|a", "3|", "4|", "5|b", "6|", "7|a", "8|-", "9|" };
		project("LastNonEmpty", V, "<default>none</default>", rows).assertRows("transforms.T", "id|r", "1|none", "2|a", "3|a", "4|a", "5|b", "6|b", "7|a", "8|-", "9|-");
		project("LastNonEmpty", V, "<emptyValue>-</emptyValue>", rows).assertRows("transforms.T", "id|r", "1|", "2|a", "3|", "4|", "5|b", "6|", "7|a", "8|a", "9|");
	}

	@Test
	void selector() throws Exception {
		String[] rows = { "id|v|w", "1|a|b", "2||d" };
		String inputs = V + "<input nameref=\"w\"/>";
		project("Selector", inputs, "<id>2</id>", rows).assertRows("transforms.T", "id|r", "1|b", "2|d");
		project("Selector", inputs, "<id>2</id><name>v</name>", rows).assertRows("transforms.T", "id|r", "1|a", "2|");
		for (String wrong : new String[] { "", "<id>0</id>", "<id>3</id>", "<id>x</id>", "<name>nope</name>" }) {
			project("Selector", inputs, wrong, rows).fails("transforms.T");
		}
	}
}
