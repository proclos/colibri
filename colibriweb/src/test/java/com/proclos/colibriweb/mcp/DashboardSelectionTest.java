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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

/** check_dashboard's selection argument (the clicks on selection widgets, as the REST read's selections). */
class DashboardSelectionTest {

	@Test
	void dimensionsAndElements() {
		assertEquals(Map.of("Customer", List.of("P-1001")), KjubDashboardTools.parseSelection("Customer=P-1001"));
		Map<String, List<String>> two = KjubDashboardTools.parseSelection(" Customer = a | b ; Event=x;");
		assertEquals(List.of("a", "b"), two.get("Customer"));
		assertEquals(List.of("x"), two.get("Event"));
		assertTrue(KjubDashboardTools.parseSelection(null).isEmpty());
		assertTrue(KjubDashboardTools.parseSelection("  ").isEmpty());
		assertThrows(ToolCallException.class, () -> KjubDashboardTools.parseSelection("Customer"));
	}
}
