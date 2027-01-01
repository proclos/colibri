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

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;

/** get_view's layout in words, from the JSON a model reads and writes back. */
class KjubViewOutlineTest {

	@Test
	void outline() throws Exception {
		ViewLayout l = new ObjectMapper().readValue("""
				{"rows": [{"dimension": "Products", "selectedElements": [{"path": ["All Products"], "open": true}, {"path": ["*Top 10"]}]}],
				 "columns": [{"dimension": "Years", "selectedElements": [{"path": ["All Years", "2024"]}, {"path": ["2025"]}]}],
				 "filters": [{"dimension": "Measures", "selectedElements": [{"path": ["Sales"], "active": true}]}, {"dimension": "Customers"}],
				 "sort": {"by": "column", "tuple": {"Years": ["2025"]}, "descending": true}}
				""", ViewLayout.class);
		assertEquals("""
				Rows:
				- Products: All Products (expanded), *Top 10
				Columns:
				- Years: 2024, 2025
				Filters:
				- Measures: Sales (filtered on)
				- Customers: its top elements
				Sort: by column {Years=[2025]}, descending
				""", KjubViewTools.outline(l));
		assertEquals("(no layout yet)\n", KjubViewTools.outline(null));
	}
}
