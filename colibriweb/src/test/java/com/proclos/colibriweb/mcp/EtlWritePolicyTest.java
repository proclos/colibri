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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EtlWritePolicyTest {

	private static final String OLAP = "<connection name=\"olap\" type=\"Olap\"><database>Sales</database><comment>x</comment></connection>";

	@Test
	void olapWithDatabaseIsAccepted() {
		assertDoesNotThrow(() -> EtlWritePolicy.check("connections", OLAP, null));
		assertDoesNotThrow(() -> EtlWritePolicy.check("connections", OLAP, "Olap"));
		assertDoesNotThrow(() -> EtlWritePolicy.check("connections", "<connection name=\"d\" type=\"ColibriDrill\"/>", null));
	}

	@Test
	void olapWithLegacyOptionsIsRefused() {
		String xml = "<connection name=\"olap\" type=\"Olap\"><host>h</host><database>Sales</database><password>(hidden)</password></connection>";
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", xml, "Olap"));
		assertTrue(e.getMessage().contains("leave out host, password"), e.getMessage());
	}

	@Test
	void externalConnectionsAreRefused() {
		String pg = "<connection name=\"db\" type=\"Postgresql\"><host>h</host><password>(hidden)</password></connection>";
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", pg, "Postgresql"));
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", pg, null));
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", "<connection name=\"m\" type=\"ColibriModel\"/>", null));
		// an external connection is not turned into an Olap one either
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", OLAP, "Postgresql"));
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("connections", "<connection name=\"x\"><database>A</database></connection>", null));
	}

	@Test
	void jobsWithCredentialsAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("jobs", "<job name=\"r\" type=\"RemoteJob\"/>", null));
		assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("jobs", "<job name=\"s\" type=\"Standard\"/>", "SyncJob"));
		assertDoesNotThrow(() -> EtlWritePolicy.check("jobs", "<job name=\"s\" type=\"Standard\"/>", null));
	}

	@Test
	void literalSecretsAreRefusedHiddenOnesKept() {
		String hidden = "<job name=\"j\" type=\"Standard\"><variables><variable name=\"apiToken\">(hidden)</variable></variables></job>";
		assertDoesNotThrow(() -> EtlWritePolicy.check("jobs", hidden, "Standard"));
		String literal = hidden.replace("(hidden)", "abc");
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> EtlWritePolicy.check("jobs", literal, "Standard"));
		assertTrue(e.getMessage().contains("apiToken"), e.getMessage());
		assertDoesNotThrow(() -> EtlWritePolicy.check("jobs", hidden.replace("(hidden)", ""), "Standard"));
	}

	@Test
	void olapDatabase() {
		assertEquals("Sales", EtlWritePolicy.olapDatabase(OLAP));
		assertNull(EtlWritePolicy.olapDatabase("<connection name=\"d\" type=\"ColibriDrill\"/>"));
		assertNull(EtlWritePolicy.olapDatabase("not xml"));
	}

	@Test
	void jobsUseExecutions() {
		assertThrows(IllegalArgumentException.class,
				() -> EtlWritePolicy.check("jobs", "<job name=\"default\" type=\"Standard\"><execution type=\"load\" nameref=\"L\"/></job>", null));
		assertDoesNotThrow(() -> EtlWritePolicy.check("jobs",
				"<job name=\"default\" type=\"Standard\"><executions><execution type=\"load\" nameref=\"L\"/></executions></job>", null));
	}
}
