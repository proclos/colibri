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

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.etl.components.TestProject;

/** Databases in a file, Sqlite and Hsqldb, and those of GenericDB: written, read, added to and changed through the relational components. */
class FileDatabasesTest {

	private static final String TYPES = "select 1 as \"id\", 'Tür ''A'' ü' as \"t\", cast(3000000000 as bigint) as \"l\", cast(1.25 as double) as \"d\", cast(12.345 as decimal(10,3)) as \"n\", date '2026-12-30' as \"day\", timestamp '2026-12-30 10:11:12' as \"ts\", true as \"b\""
			+ " union all select 2, null, null, null, null, null, null, null order by 1";

	private static String load(String name, String source, String mode, String options) {
		return "<load name=\"" + name + "\" type=\"Relational\"><connection nameref=\"Out\"/><source nameref=\"" + source + "\"/><mode>" + mode + "</mode>" + options + "</load>";
	}

	private static String query(String name, String sql) {
		return "<extract name=\"" + name + "\" type=\"Relational\"><connection nameref=\"Out\"/><query>" + sql + "</query></extract>";
	}

	private static TestProject generic(String name, String url, String driver) throws Exception {
		return project("generic-" + name, "<connection name=\"Out\" type=\"GenericDB\"><url>" + url + "</url><driver>" + driver + "</driver><user>sa</user></connection>");
	}

	private static TestProject file(String type, String options) throws Exception {
		String name = "file-db-" + type.toLowerCase();
		return project(name, "<connection name=\"Out\" type=\"" + type + "\"><database>" + name + (type.equals("Sqlite") ? ".db" : "/data") + "</database>" + options + "</connection>");
	}

	private static TestProject project(String name, String connection) throws Exception {
		return new TestProject(name, TestProject.h2("db", name), connection,
				"<extract name=\"S\" type=\"Relational\"><connection nameref=\"db\"/><query>" + TYPES + "</query></extract>", TestProject.table("Change", "id|t", "2|zwei", "3|drei"), load("Create", "S", "create", "<table name=\"T\"/>"),
				load("Add", "Change", "add", "<table name=\"T\"/>"), load("Update", "Change", "update", "<table name=\"T\"><primary><input nameref=\"id\"/></primary></table>"),
				load("Simple", "Change", "create", "<table name=\"Simple\"/>"), query("All", "select * from \"T\" order by \"id\""), query("Two", "select \"id\", \"t\" from \"T\" order by \"id\", \"t\""), query("Simples", "select * from \"Simple\" order by \"id\""),
				"<load name=\"Sql\" type=\"RelationalSQL\"><connection nameref=\"Out\"/><query>delete from \"T\" where \"id\" &gt; 1</query></load>",
				query("Wrong", "select nope from \"T\""));
	}

	private static void check(TestProject p, String... types) throws Exception {
		p.run("loads.Create");
		p.assertRows("extracts.All", types);
		p.run("loads.Create"); // replaces the table
		p.assertRows("extracts.All", types);
		p.run("loads.Add");
		p.assertRows("extracts.Two", "id|t", "1|Tür 'A' ü", "2|", "2|zwei", "3|drei");
		p.run("loads.Sql");
		p.assertRows("extracts.Two", "id|t", "1|Tür 'A' ü");
		p.run("loads.Simple");
		p.assertRows("extracts.Simples", "id|t", "2|zwei", "3|drei");
		assertTrue(p.fails("extracts.Wrong").toLowerCase().contains("nope"));
	}

	@Test
	void sqlite() throws Exception {
		check(file("Sqlite", "<parameters><parameter name=\"busy_timeout\">2000</parameter><parameter name=\"foreign_keys\">true</parameter></parameters>"), "id|t|l|d|n|day|ts|b", "1|Tür 'A' ü|3000000000|1.25|12.345|2026-12-30|2026-12-30 10:11:12.0|true", "2|||||||");
	}

	@Test
	void hsqldb() throws Exception {
		check(file("Hsqldb", "<user>sa</user><mode>Embedded</mode>"), "id|t|l|d|n|day|ts|b", "1|Tür 'A' ü|3000000000|1.25|12.345|2026-12-30|2026-12-30 10:11:12.0|true", "2|||||||");
	}

	/** GenericDB with the drivers of known types writes in their dialects. */
	@Test
	void genericDb() throws Exception {
		String[] rows = { "id|t|l|d|n|day|ts|b", "1|Tür 'A' ü|3000000000|1.25|12.345|2026-12-30|2026-12-30 10:11:12.0|true", "2|||||||" };
		check(generic("h2", "jdbc:h2:mem:generic;DB_CLOSE_DELAY=-1", "org.h2.Driver"), rows);
		check(generic("hsqldb", "jdbc:hsqldb:mem:generic", "org.hsqldb.jdbc.JDBCDriver"), rows);
	}
}
