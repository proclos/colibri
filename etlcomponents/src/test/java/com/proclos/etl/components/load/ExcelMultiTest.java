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

import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The load ExcelMulti: a workbook with a sheet per source. */
class ExcelMultiTest {

	private static final String TREE = "<transform name=\"Tree\" type=\"TreePC\"><sources><source nameref=\"Pairs\"/></sources><target><parent><input nameref=\"parent\"/></parent>"
			+ "<child><input nameref=\"child\"/></child></target></transform>";

	private static String connection(String path) throws java.io.IOException {
		TestProject.file("excelmulti/folder.txt", ""); // a load doesn't create the folder
		return "<connection name=\"Out\" type=\"ExcelFile\"><location>FileSystem</location><database>" + path + "</database></connection>";
	}

	private static String load(String sources, String options) {
		return "<load name=\"L\" type=\"ExcelMulti\"><connection nameref=\"Out\"/><sources>" + sources + "</sources>" + options + "</load>";
	}

	private static String sheet(String extract, String sheet, boolean header) {
		return "<extract name=\"" + extract + "\" type=\"Excel\"><connection nameref=\"Out\"/><query>" + sheet + "</query><header>" + header + "</header></extract>";
	}

	@Test
	void aSheetPerSource() throws Exception {
		String path = "excelmulti/report.xlsx";
		TestProject p = new TestProject("multi", connection(path), table("Sales", "Month|Größe", "Jan|ü \"1\"", "Feb|"), table("Orders", "No", "7"), table("Nothing", "a|b"),
				load("<source nameref=\"Sales\" alias=\"Verkäufe\"/><source nameref=\"Orders\"/><source nameref=\"Nothing\"/>", "<header>true</header><autoSizeCells>true</autoSizeCells>"),
				sheet("First", "Verkäufe", true), sheet("Second", "Orders", true), sheet("Third", "Nothing", true));
		for (int run = 0; run < 2; run++) { // the second run writes the workbook anew
			assertEquals(List.of(), p.warnings("loads.L"));
			p.assertRows("extracts.First", "Month|Größe", "Jan|ü \"1\"", "Feb|");
			p.assertRows("extracts.Second", "No", "7.0");
			p.assertRows("extracts.Third", "a|b");
		}
	}

	@Test
	void withoutHeaderAndWithNamesExcelRefuses() throws Exception {
		TestProject p = new TestProject("multi-names", connection("excelmulti/names.xlsx"), table("A", "x", "1"), table("B", "x", "2"),
				load("<source nameref=\"A\" alias=\"a/b\"/><source nameref=\"A\" alias=\"Same\"/><source nameref=\"B\" alias=\"Same\"/>", ""), sheet("Second", "Same", false),
				sheet("Third", "Same (2)", false));
		assertEquals(1, p.warnings("loads.L").size());
		p.assertRows("extracts.Second", p.rows("extracts.Second").get(0), "1.0");
		p.assertRows("extracts.Third", p.rows("extracts.Third").get(0), "2.0");
	}

	@Test
	void aTreeInItsFormat() throws Exception {
		TestProject p = new TestProject("multi-tree", connection("excelmulti/tree.xlsx"), table("Pairs", "parent|child", "|All", "All|A"), TREE,
				load("<source nameref=\"Tree\" format=\"pc\"/>", "<header>true</header>"), sheet("Sheet", "Tree", true));
		p.run("loads.L");
		assertEquals(List.of("|All", "All|A"), p.rows("extracts.Sheet").stream().skip(1).map(r -> r.replaceFirst("^(\\w*\\|\\w*).*", "$1")).toList());
	}

	/** A source that breaks off leaves the former workbook. */
	@Test
	void aFailureKeepsTheFormerFile() throws Exception {
		String path = "excelmulti/kept.xlsx";
		String broken = "<extract name=\"Broken\" type=\"Relational\"><connection nameref=\"db\"/><query>select 10 / (3 - x) as v from system_range(1, 5)</query></extract>";
		TestProject p = new TestProject("multi-kept", connection(path), TestProject.h2("db", "multi-kept"), table("A", "x", "1"), broken,
				load("<source nameref=\"A\"/>", ""), load("<source nameref=\"A\"/><source nameref=\"Broken\"/>", "").replace("\"L\"", "\"Bad\""));
		p.run("loads.L");
		byte[] before = java.nio.file.Files.readAllBytes(java.nio.file.Path.of("etl-tests", path));
		assertTrue(p.fails("loads.Bad").contains("Division by zero"));
		assertArrayEquals(before, java.nio.file.Files.readAllBytes(java.nio.file.Path.of("etl-tests", path)));
		TestProject csv = new TestProject("multi-csv", "<connection name=\"Out\" type=\"File\"><location>FileSystem</location><database>" + TestProject.file("excelmulti/x.csv", "a")
				+ "</database><header>true</header><delimiter>;</delimiter></connection>", table("A", "x", "1"), load("<source nameref=\"A\"/>", ""));
		String reason = csv.fails("loads.L");
		assertTrue(reason.contains("Excel connection is needed"), reason);
		assertEquals("a", new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("etl-tests", "excelmulti/x.csv")), StandardCharsets.UTF_8));
	}
}
