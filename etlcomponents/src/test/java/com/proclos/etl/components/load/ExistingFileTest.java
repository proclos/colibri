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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.FileSystemHandler;
import com.proclos.etl.core.file.IFileLocationProvider;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/** The loads File, Json and Xml add to a file that is there: it is created only when it is missing, not when it can't be reached or read. */
class ExistingFileTest {

	/** A remote location with one file; while it is unreachable it can't be read, but written again (a short interruption). */
	private static class Remote extends FileSystemHandler {
		private String content;
		private boolean unreachable;

		private void connect() throws ComponentRuntimeException {
			if (unreachable) {
				throw new ComponentRuntimeException("no connection");
			}
		}

		@Override
		public String convertFilename(SSLModes sslMode, String filename) {
			return filename;
		}

		@Override
		public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			connect();
			return content != null;
		}

		@Override
		public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			if (!exists(filename, sslMode, user, password)) {
				throw new ComponentRuntimeException("not found");
			}
		}

		@Override
		public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
			test(filename, false, sslMode, user, password);
			return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
		}

		@Override
		public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) {
			return new ByteArrayOutputStream() {
				@Override
				public void close() {
					content = toString(StandardCharsets.UTF_8);
				}
			};
		}
	}

	private static final String COLUMNS = "<root>/catalog</root><columns><column xpath=\"item\" attribute=\"id\"><input nameref=\"id\"/></column></columns>";

	private final Remote remote = new Remote();
	private final IFileLocationProvider former = FileLocationManager.getProvider(FileLocation.S3);

	@BeforeEach
	void setLocation() {
		FileLocationManager.setProvider(FileLocation.S3, user -> remote);
	}

	@AfterEach
	void resetLocation() {
		FileLocationManager.setProvider(FileLocation.S3, former);
	}

	private static TestProject project(String name, String type, String mode, String options) throws Exception {
		return new TestProject("existing-" + name, TestProject.table("Rows", "id", "new"),
				"<connection name=\"File\" type=\"" + type + "File\"><location>S3</location><database>out@bucket</database><encoding>UTF-8</encoding></connection>",
				"<load name=\"Load\" type=\"" + type + "\"><connection nameref=\"File\"/><source nameref=\"Rows\"/><mode>" + mode + "</mode>" + options + "</load>");
	}

	/** Creates the file, adds to it, and leaves it as it is while it can't be reached. */
	private void check(TestProject p) throws Exception {
		int before = remote.content == null ? 0 : count(remote.content);
		p.run("loads.Load");
		assertEquals(before + 1, count(remote.content), remote.content);
		p.run("loads.Load");
		assertEquals(before + 2, count(remote.content), remote.content);
		String content = remote.content;
		remote.unreachable = true;
		assertTrue(p.fails("loads.Load").contains("no connection"));
		assertEquals(content, remote.content);
	}

	private static int count(String content) {
		return content.split("new", -1).length - 1;
	}

	private static TestProject file(String name, String mode, String options, String... rows) throws Exception {
		return new TestProject("existing-file-" + name, TestProject.table("Rows", rows),
				"<connection name=\"File\" type=\"File\"><location>S3</location><database>out@bucket</database><header>true</header><delimiter>;</delimiter><encoding>UTF-8</encoding></connection>",
				"<load name=\"Load\" type=\"File\"><connection nameref=\"File\"/><source nameref=\"Rows\"/><mode>" + mode + "</mode>" + options + "</load>");
	}

	/** The file's lines without quotes: the load writes every value in quotes. */
	private String lines() {
		return remote.content.strip().replace("\r", "").replace("\"", "");
	}

	private void assertLines(String... expected) {
		assertEquals(String.join("\n", expected), lines());
	}

	@Test
	void fileAdd() throws Exception {
		TestProject p = file("add", "add", "", "id|name", "1|new");
		p.run("loads.Load");
		assertLines("id;name", "1;new");
		check(p);
		assertLines("id;name", "1;new", "1;new", "1;new");
	}

	@Test
	void fileInsertAndUpdate() throws Exception {
		for (String mode : new String[] { "insert", "update" }) {
			remote.content = "id;name\n8;a\n9;b\n";
			TestProject p = file(mode, mode, "<skip>1</skip>", "id|name", "1|new");
			p.run("loads.Load");
			assertTrue(remote.content.startsWith("id;name"), remote.content);
			assertTrue(lines().contains("1;new"), remote.content);
			assertEquals("insert".equals(mode), remote.content.contains("9;b"), remote.content);
			String content = remote.content;
			remote.unreachable = true;
			assertTrue(p.fails("loads.Load").contains("no connection"), mode);
			assertEquals(content, remote.content, mode);
			remote.unreachable = false;
		}
	}

	/** The source fails after the file was opened: the former content is put back. */
	@Test
	void fileAddWithAFailingSource() throws Exception {
		remote.content = "id;name\n8;a\n";
		TestProject p = new TestProject("existing-file-failing", TestProject.h2("db", "existing-file-failing"),
				"<extract name=\"Rows\" type=\"Relational\"><connection nameref=\"db\"/><query>select * from missing</query></extract>",
				"<connection name=\"File\" type=\"File\"><location>S3</location><database>out@bucket</database><header>true</header><delimiter>;</delimiter><encoding>UTF-8</encoding></connection>",
				"<load name=\"Load\" type=\"File\"><connection nameref=\"File\"/><source nameref=\"Rows\"/><mode>add</mode></load>");
		p.fails("loads.Load");
		assertLines("id;name", "8;a");
	}

	/** Create replaces the file in any case and doesn't ask for it, so a login that may only write is enough. */
	@Test
	void fileCreateDoesNotAskForTheFile() throws Exception {
		remote.unreachable = true;
		file("create", "create", "<ignoreEmpty>true</ignoreEmpty>", "id|name", "1|new").run("loads.Load");
		assertLines("id;name", "1;new");
	}

	@Test
	void json() throws Exception {
		check(project("json", "Json", "add", ""));
	}

	@Test
	void xmlRows() throws Exception {
		check(project("xml-rows", "Xml", "add", ""));
	}

	@Test
	void xmlColumns() throws Exception {
		check(project("xml-columns", "Xml", "add", COLUMNS));
	}

	@Test
	void anInvalidXmlDocumentIsNotReplaced() throws Exception {
		for (String mode : new String[] { "add", "insert", "update", "delete" }) {
			remote.content = "<catalog><item id=\"old\"/>";
			TestProject p = project("invalid-" + mode, "Xml", mode, COLUMNS);
			assertTrue(p.fails("loads.Load").contains("could not be parsed"), mode);
			assertEquals("<catalog><item id=\"old\"/>", remote.content, mode);
		}
	}

	@Test
	void deletingFromAMissingXmlDocumentFails() throws Exception {
		assertTrue(project("missing-delete", "Xml", "delete", COLUMNS).fails("loads.Load").contains("Can not delete"));
	}
}
