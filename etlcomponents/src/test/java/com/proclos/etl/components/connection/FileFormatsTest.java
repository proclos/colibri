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

package com.proclos.etl.components.connection;

import static com.proclos.etl.components.TestProject.file;
import static com.proclos.etl.components.TestProject.table;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** Files as the connections File and ExcelFile read them: delimiters, quotes, encodings, ranges, SQL on a file; sheets, formats and passwords of a workbook. */
class FileFormatsTest {

	private static String csv(String path, String options) {
		return "<connection name=\"F\" type=\"File\"><location>FileSystem</location><database>" + path + "</database>" + options + "</connection>";
	}

	private static String extract(String query) {
		return "<extract name=\"X\" type=\"File\"><connection nameref=\"F\"/>" + (query.isEmpty() ? "" : "<query>" + query + "</query>") + "</extract>";
	}

	private static void read(String name, String content, String options, String query, String... expected) throws Exception {
		new TestProject("csv-" + name, csv(file("formats/" + name + ".csv", content), options), extract(query)).assertRows("extracts.X", expected);
	}

	private static final String SEMICOLON = "<delimiter>;</delimiter>";

	@Test
	void delimitersAndQuotes() throws Exception {
		read("quotes", "a;b\n\"x;1\";\"say \"\"hi\"\"\"\n\"two\nlines\";\n", SEMICOLON, "", "a|b", "x;1|say \"hi\"", "two\nlines|");
		read("tab", "a\tb\n1\t2\n", "<delimiter>\\t</delimiter>", "", "a|b", "1|2");
		read("unicode", "a|b\n1|2\n", "<delimiter>\\u007c</delimiter>", "", "a|b", "1|2");
		read("single", "a;b\n'x;1';\"y\n", SEMICOLON + "<quote>'</quote>", "", "a|b", "x;1|\"y");
		read("none", "a;b\n\"x\";5\" pipe\n", SEMICOLON + "<quote>#none</quote>", "", "a|b", "\"x\"|5\" pipe");
		read("crlf", "\uFEFFa;b\r\n1;2\r\n3;4", SEMICOLON, "", "a|b", "1|2", "3|4"); // with a byte order mark, without a last line end
	}

	@Test
	void encodings() throws Exception {
		for (String encoding : List.of("latin1", "windows-1252", "UTF-8", "UTF-16LE")) {
			String path = file("formats/" + encoding + ".csv", "");
			Files.write(Path.of("etl-tests", path), "Größe;b\nMüller;ß\n".getBytes(Charset.forName(encoding)));
			String options = SEMICOLON + "<encoding>" + encoding + "</encoding>";
			new TestProject("csv-encoding-" + encoding, csv(path, options), extract("")).assertRows("extracts.X", "Größe|b", "Müller|ß");
		}
	}

	@Test
	void rowsOfUnequalLength() throws Exception {
		read("short", "a;b;c\n1\n1;2;3;4\n", SEMICOLON, "", "a|b|c", "1||", "1|2|3");
		read("names", "a;A;;b\n1;2;3;4\n", SEMICOLON, "", "a|column2|column3|b", "1|2|3|4");
		read("noheader", "1;2\n3;4\n", SEMICOLON + "<header>false</header>", "", "column1|column2", "1|2", "3|4");
		read("columns", "1;2;3\n4;5;6\n", SEMICOLON + "<header>false</header><columns>2</columns>", "", "column1|column2", "1|2", "4|5");
	}

	@Test
	void partsOfAFile() throws Exception {
		String content = "comment\na\n1\n2\n3\n4\n";
		read("skip", content, SEMICOLON + "<skip>1</skip>", "", "a", "1", "2", "3", "4");
		read("start", content, SEMICOLON + "<skip>1</skip><start>3</start>", "", "a", "3", "4");
		read("end", content, SEMICOLON + "<skip>1</skip><end>2</end>", "", "a", "1", "2");
		read("range", content, SEMICOLON + "<skip>1</skip><start>2</start><end>3</end>", "", "a", "2", "3");
		read("range-query", content, SEMICOLON + "<skip>1</skip><start>2</start><end>3</end>", "select \"a\" from \"F\" order by \"a\" desc", "a", "3", "2");
	}

	@Test
	void sqlOnAFile() throws Exception {
		read("sql", "Customer;Amount\nx;1.5\ny;2\nx;3\n", SEMICOLON, "select \"Customer\", sum(cast(\"Amount\" as decimal(10,2))) as \"Sum\" from \"F\" group by \"Customer\" order by 1", "Customer|Sum", "x|4.50", "y|2.00");
		read("sql-names", "F;b\nx;1\n", SEMICOLON, "select t.\"F\", t.\"b\" from \"F\" t", "F|b", "x|1"); // a column named like the connection
	}

	@Test
	void whatIsWrongIsSaid() throws Exception {
		assertTrue(new TestProject("csv-missing", csv("formats/nowhere.csv", SEMICOLON), extract("")).fails("extracts.X").contains("nowhere.csv"));
		assertTrue(new TestProject("csv-missing-sql", csv("formats/nowhere.csv", SEMICOLON), extract("select * from \"F\"")).fails("extracts.X").contains("nowhere.csv"));
		assertTrue(new TestProject("csv-empty", csv(file("formats/empty.csv", ""), SEMICOLON), extract("")).fails("extracts.X").contains("File is empty"));
		assertTrue(new TestProject("csv-wrong-sql", csv(file("formats/wrong.csv", "a\n1\n"), SEMICOLON), extract("select \"b\" from \"F\"")).fails("extracts.X").contains("b"));
	}

	/** A database's columns are named by position; a file connection isn't accepted here. */
	@Test
	void relational() throws Exception {
		String db = TestProject.h2("db", "formats");
		String query = "<extract name=\"X\" type=\"Relational\"><connection nameref=\"%s\"/><query>%s</query>%s</extract>";
		String aliases = "<alias_map><alias name=\"first\">1</alias><alias name=\"third\" default=\"0\">3</alias></alias_map>";
		String values = "select * from (values (1, 'x', null), (2, 'ü', 3.50)) as t(\"a\", \"b\", \"c\")";
		new TestProject("rel-alias", db, query.formatted("db", values, aliases)).assertRows("extracts.X", "first|b|third", "1|x|0", "2|ü|3.50");
		new TestProject("rel-disk", db, query.formatted("db", values, aliases + "<cache>disk</cache>")).assertRows("extracts.X", "first|b|third", "1|x|0.00", "2|ü|3.50");
		new TestProject("rel-memory", db, query.formatted("db", values, aliases + "<cache>memory</cache>")).assertRows("extracts.X", "first|b|third", "1|x|0.00", "2|ü|3.50");
		new TestProject("rel-none", db, query.formatted("db", values + " where 1 = 0", "")).assertRows("extracts.X", "a|b|c");
		new TestProject("rel-variable", db, "<variable name=\"v\"><default>7</default></variable>", query.formatted("db", "select ${v} as \"a\"", "")).assertRows("extracts.X", "a", "7");
		String reason = new TestProject("rel-error", db, query.formatted("db", "select nope from nowhere", "")).fails("extracts.X");
		assertTrue(reason.toLowerCase().contains("nowhere"), reason);
		reason = new TestProject("rel-file", csv(file("formats/rel.csv", "a\n"), SEMICOLON), query.formatted("F", "select 1", "")).fails("extracts.X");
		assertTrue(reason.contains("File connections can only be used"), reason);
	}

	private static String excel(String path, String options) {
		return "<connection name=\"E\" type=\"ExcelFile\"><location>FileSystem</location><database>" + path + "</database>" + options + "</connection>";
	}

	private static String sheet(String name) {
		return "<extract name=\"X\" type=\"Excel\"><connection nameref=\"E\"/><query>" + name + "</query><header>true</header></extract>";
	}

	private static final String SHEETS = "<extract name=\"M\" type=\"Metadata\"><connection nameref=\"E\"/><query><selector>worksheet</selector></query></extract>";

	private static Path workbook(Workbook workbook, String path) throws Exception {
		file(path, "");
		for (String name : List.of("First", "Zweites Blatt")) {
			var sheet = workbook.createSheet(name);
			sheet.createRow(0).createCell(0).setCellValue("k");
			sheet.createRow(1).createCell(0).setCellValue("ü " + name);
		}
		Path target = Path.of("etl-tests", path);
		try (OutputStream out = new FileOutputStream(target.toFile()); workbook) {
			workbook.write(out);
		}
		return target;
	}

	@Test
	void sheetsOfAWorkbook() throws Exception {
		Path path = workbook(new XSSFWorkbook(), "formats/book.xlsx");
		byte[] before = Files.readAllBytes(path);
		for (String memory : List.of("true", "false")) {
			TestProject p = new TestProject("excel-" + memory, excel("formats/book.xlsx", "<memoryOptimised>" + memory + "</memoryOptimised>"), sheet("Zweites Blatt"), SHEETS);
			p.assertRows("extracts.X", "k", "ü Zweites Blatt");
			p.assertRows("extracts.M", "SheetName", "First", "Zweites Blatt");
			assertTrue(new TestProject("excel-nosheet-" + memory, excel("formats/book.xlsx", "<memoryOptimised>" + memory + "</memoryOptimised>"), sheet("Nope")).fails("extracts.X").contains("Nope"));
		}
		assertArrayEquals(before, Files.readAllBytes(path)); // reading doesn't write it
		assertTrue(new TestProject("excel-missing", excel("formats/nobook.xlsx", ""), sheet("First")).fails("extracts.X").contains("nobook.xlsx"));
	}

	@Test
	void theOldFormat() throws Exception {
		workbook(new HSSFWorkbook(), "formats/book.xls");
		new TestProject("excel-old", excel("formats/book.xls", "<memoryOptimised>false</memoryOptimised>"), sheet("First")).assertRows("extracts.X", "k", "ü First");
	}

	@Test
	void aPassword() throws Exception {
		Path plain = workbook(new XSSFWorkbook(), "formats/plain.xlsx");
		Path secret = Path.of("etl-tests", file("formats/secret.xlsx", ""));
		try (POIFSFileSystem fs = new POIFSFileSystem()) {
			Encryptor encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
			encryptor.confirmPassword("geheim");
			try (OPCPackage content = OPCPackage.open(plain.toFile()); OutputStream out = encryptor.getDataStream(fs)) {
				content.save(out);
			}
			try (OutputStream out = new FileOutputStream(secret.toFile())) {
				fs.writeFilesystem(out);
			}
		}
		for (String memory : List.of("true", "false")) {
			String options = "<password encrypted=\"false\">%s</password><memoryOptimised>" + memory + "</memoryOptimised>";
			new TestProject("excel-secret-" + memory, excel("formats/secret.xlsx", options.formatted("geheim")), sheet("First")).assertRows("extracts.X", "k", "ü First");
			String reason = new TestProject("excel-wrong-" + memory, excel("formats/secret.xlsx", options.formatted("falsch")), sheet("First")).fails("extracts.X");
			assertTrue(reason.toLowerCase().contains("password"), reason);
		}
	}

	/** A file as it is: another connection's content, byte for byte. */
	@Test
	void aBinaryFile() throws Exception {
		TestProject p = new TestProject("binary", "<connection name=\"B\" type=\"BinaryFile\"><location>FileSystem</location><database>" + file("formats/b.bin", "x") + "</database></connection>",
				"<extract name=\"M\" type=\"Metadata\"><connection nameref=\"B\"/><query><selector>files</selector></query></extract>", table("S", "a", "1"));
		assertTrue(p.fails("extracts.M").contains("Given selector files is not valid"));
		assertEquals("x", new String(Files.readAllBytes(Path.of("etl-tests", "formats/b.bin")), StandardCharsets.UTF_8));
	}
}
