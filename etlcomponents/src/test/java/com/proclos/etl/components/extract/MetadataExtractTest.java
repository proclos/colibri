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

import static com.proclos.etl.components.TestProject.file;
import static com.proclos.etl.components.TestProject.h2;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** The extract Metadata: the files of a directory, the tables, columns and keys of a database. */
class MetadataExtractTest {

	private static String metadata(String connection, String selector, String... filters) {
		StringBuilder xml = new StringBuilder("<extract name=\"X\" type=\"Metadata\"><connection nameref=\"" + connection + "\"/><query><selector>" + selector + "</selector>");
		for (int i = 0; i < filters.length; i += 2) {
			xml.append(i == 0 ? "<filters>" : "").append("<filter name=\"" + filters[i] + "\" value=\"" + filters[i + 1] + "\"/>").append(i + 2 == filters.length ? "</filters>" : "");
		}
		return xml.append("</query></extract>").toString();
	}

	private static String directory(String path, String options) {
		return "<connection name=\"D\" type=\"Directory\"><location>FileSystem</location><database>" + path + "</database>" + options + "</connection>";
	}

	/** The named columns of the rows, sorted: a directory and a database list in an order of their own. */
	private static List<String> columns(TestProject project, String... names) throws Exception {
		List<String> rows = project.rows("extracts.X");
		List<String> header = Arrays.asList(rows.get(0).split("\\|", -1));
		List<String> result = new ArrayList<>();
		for (String row : rows.subList(1, rows.size())) {
			String[] values = row.split("\\|", -1);
			result.add(String.join("|", Arrays.stream(names).map(n -> values[header.indexOf(n)]).toList()));
		}
		return result.stream().sorted().toList();
	}

	@Test
	void filesOfADirectory() throws Exception {
		for (String f : List.of("a.csv", "b.txt", "sub/c.csv", "ü ö.csv")) {
			file("metadata/dir/" + f, "1");
		}
		String all = directory("metadata/dir", "");
		assertEquals(List.of("a.csv|false", "b.txt|false", "ü ö.csv|false"), columns(new TestProject("meta-files", all, metadata("D", "files")), "Filename", "isDirectory"));
		assertEquals(List.of("sub|true"), columns(new TestProject("meta-dirs", all, metadata("D", "directories")), "Filename", "isDirectory"));
		assertEquals(List.of("a.csv", "b.txt", "sub", "ü ö.csv"), columns(new TestProject("meta-both", all, metadata("D", "filesAndDirectories")), "Filename"));
		String csv = "<pattern>.*\\.csv</pattern>";
		assertEquals(List.of("a.csv", "ü ö.csv"), columns(new TestProject("meta-pattern", directory("metadata/dir", csv), metadata("D", "files")), "Filename"));
		assertEquals(List.of("a.csv", "c.csv", "ü ö.csv"),
				columns(new TestProject("meta-recursive", directory("metadata/dir", csv + "<recursive>true</recursive>"), metadata("D", "files")), "Filename"));
	}

	@Test
	void whatCannotBeListedFails() throws Exception {
		assertTrue(new TestProject("meta-nodir", directory("metadata/none", ""), metadata("D", "files")).fails("extracts.X").contains("Directory does not exist"));
		assertTrue(new TestProject("meta-selector", directory("metadata", ""), metadata("D", "nope")).fails("extracts.X").contains("Given selector nope is not valid"));
		assertTrue(new TestProject("meta-filter", directory("metadata", ""), metadata("D", "files", "x", "y")).fails("extracts.X").contains("Filter criteria x not possible"));
		// a connection that lists nothing
		assertTrue(new TestProject("meta-json", "<connection name=\"J\" type=\"JsonFile\"><location>FileSystem</location><database>" + file("metadata/x.json", "{}") + "</database></connection>",
				metadata("J", "files")).fails("extracts.X").contains("Given selector files is not valid"));
	}

	/** H2 delivers the rows only while the connection is open. */
	@Test
	void tablesOfADatabase() throws Exception {
		String h2 = h2("H", "metadata");
		new TestProject("meta-load", h2, table("S", "id|name", "1|Ä"), "<load name=\"L\" type=\"Relational\"><connection nameref=\"H\"/><source nameref=\"S\"/><mode>create</mode><table name=\"Tä\"/></load>")
				.run("loads.L");
		assertEquals(List.of("Tä"), columns(new TestProject("meta-table", h2, metadata("H", "table", "schemaPattern", "PUBLIC", "tableTypes", "*")), "TABLE_NAME"));
		assertEquals(List.of("id", "name"), columns(new TestProject("meta-column", h2, metadata("H", "column", "tablePattern", "Tä")), "COLUMN_NAME"));
		assertTrue(columns(new TestProject("meta-schema", h2, metadata("H", "schema")), "TABLE_SCHEM").contains("PUBLIC"));
		assertEquals(List.of(), columns(new TestProject("meta-key", h2, metadata("H", "primaryKey", "tablePattern", "Tä")), "COLUMN_NAME"));
	}
}
