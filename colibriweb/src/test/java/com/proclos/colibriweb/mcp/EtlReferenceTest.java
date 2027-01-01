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

package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class EtlReferenceTest {

	private static final String PAGE = """
			# Extracts

			## Databases

			### Relational

			Reads a query.

			#### Options

			many

			### RelationalTable

			Reads a table.

			## OLAP

			### Cube
			""";

	@Test
	void aSectionRunsToTheNextHeadingOfItsLevel() {
		assertEquals("### Relational\n\nReads a query.\n\n#### Options\n\nmany", EtlReference.section(PAGE, "Relational"));
		assertEquals("### RelationalTable\n\nReads a table.", EtlReference.section(PAGE, "relationaltable"));
		assertEquals("### Cube", EtlReference.section(PAGE, "Cube"));
	}

	@Test
	void aPartOfAHeadingMatchesWhenNoHeadingIsExact() {
		assertEquals("## OLAP\n\n### Cube", EtlReference.section(PAGE, "ola"));
		assertNull(EtlReference.section(PAGE, "Excel"));
	}
}
