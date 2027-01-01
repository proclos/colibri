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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;

/**
 * The MCP fixes of 2026-12-05 (HR Analytics lecture, dashboards #SB6 HR / #SB7 HR-Vergleich): the layout argument as a
 * JSON object or string, the short layout of a dashboard's View, the dynamic elements of single Views in describe_cube.
 */
class KjubDashboardToolsTest {

	private static final String JSON = """
			{"rows": [{"dimension": "Customers", "selectedElements": [{"path": ["·David"]}, {"path": ["·Garrett"]}]}],
			 "columns": [{"dimension": "Measures", "selectedElements": [{"path": ["Units"]}, {"path": ["Gross Profit", "Sales"]}]}],
			 "filters": [{"dimension": "Years", "selectedElements": [{"path": ["All Years"]}, {"path": ["All Years", "2026"], "active": true}]}]}
			""";

	@Test
	void theLayoutComesAsStringOrObject() throws Exception {
		ViewLayout fromString = KjubViewTools.layout(JSON);
		@SuppressWarnings("unchecked")
		Map<String, Object> object = new com.fasterxml.jackson.databind.ObjectMapper().readValue(JSON, Map.class);
		ViewLayout fromObject = KjubViewTools.layout(object);
		assertEquals(KjubViewTools.shortLayout(fromString), KjubViewTools.shortLayout(fromObject));
		assertTrue(KjubViewTools.blank(" "));
		assertTrue(KjubViewTools.blank(null));
	}

	@Test
	void shortLayoutNamesAxesAndTheActiveFilters() {
		assertEquals("rows Customers (·David, ·Garrett); columns Measures (Units, Sales); filters Years = 2026",
				KjubViewTools.shortLayout(KjubViewTools.layout(JSON)));
	}
}
