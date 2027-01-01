/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.components.TestProject;

/** The columns of a TableLoop's runs: the same result for runs one after the other, in parallel and as a stream. */
class LoopColumnsTest {

	private static final String PARALLEL = "<parallel>2</parallel>";
	private static final String STREAMING = PARALLEL + "<streaming>true</streaming>";
	private static int projects = 0;

	/** The rows of three runs, sorted after the header. */
	private static void check(List<String> modes, String query, String header, String... rows) throws Exception {
		for (String mode : modes) {
			String name = "LoopColumns" + projects++;
			TestProject p = new TestProject(name, "<variable name='v'><default>A</default></variable>", TestProject.table("Runs", "v", "A", "B", "C"),
					TestProject.h2("db", name),
					"<load name='Create' type='RelationalSQL'><connection nameref='db'/><query>create table tA(a varchar(5), b varchar(5)); create table tB(b varchar(5), c varchar(5)); create table tC(b varchar(5), a varchar(5)); insert into tA values('a1','b1'); insert into tB values('b2','c2'); insert into tC values('b3','a3')</query></load>",
					"<extract name='Run' type='Relational'><connection nameref='db'/><query>" + query + "</query></extract>",
					"<transform name='Loop' type='TableLoop'><sources><source nameref='Run'/></sources><loops><loop nameref='Runs'/></loops>" + mode + "</transform>");
			p.run("loads.Create");
			List<String> result = p.rows("transforms.Loop");
			if (header != null) {
				assertEquals(header, result.get(0), mode);
			}
			assertEquals(List.of(rows), result.stream().skip(1).sorted().toList(), mode);
		}
	}

	@Test
	@Timeout(120)
	void anExpressionWithoutAName() throws Exception {
		check(List.of(STREAMING, "", PARALLEL), "select '${v}', 1", null, "A|1", "B|1", "C|1"); // the first column is called 'A', 'B' and 'C'
	}

	@Test
	@Timeout(120)
	void aColumnThatIsElsewhereIsNotTakenByItsPosition() throws Exception {
		String query = "select * from t${v}"; // (a, b), (b, c) and (b, a)
		check(List.of("", PARALLEL), query, "A|B", "a1|b1", "a3|b3", "|b2");
		check(List.of(STREAMING), query, "A|B|C", "a1|b1|", "a3|b3|", "|b2|c2"); // knows the columns of the runs it starts with
	}
}
