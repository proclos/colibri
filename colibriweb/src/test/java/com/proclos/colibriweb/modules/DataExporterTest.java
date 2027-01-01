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

package com.proclos.colibriweb.modules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class DataExporterTest {

	@Test
	void anEmptyValueKeepsItsColumn() {
		assertEquals("a;;c;", DataExporter.csvLine(new String[] { "a", null, "c" }, 3));
		assertNull(DataExporter.csvLine(new String[] { null, null }, 2));
	}

	@Test
	void separatorsQuotesAndLineBreaksAreQuoted() {
		assertEquals("\"x;y\";\"say \"\"hi\"\"\";\"1\n2\";plain, text;", DataExporter.csvLine(new String[] { "x;y", "say \"hi\"", "1\n2", "plain, text" }, 4));
	}
}
