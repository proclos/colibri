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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.DashboardView;

/** Which dimension a selection widget selects on: its View's first row dimension, from the layout (older Views lack the summary). */
class DashboardDataTest {

	@Test
	void firstRowDimensionFromLayoutElseSummary() {
		DashboardView v = new DashboardView();
		v.setComponentXML("<view layout=\"2\"><columns><dimension name=\"Measures\"/></columns><rows><dimension name=\"Customer\"/>"
				+ "<dimension name=\"Product\"/></rows></view>");
		assertEquals("Customer", DashboardData.firstRowDimension(v));

		DashboardView summary = new DashboardView();
		summary.setComponentXML("<view layout=\"2\"><rows/></view>");
		summary.setRows("Region, Customer");
		assertEquals("Region", DashboardData.firstRowDimension(summary));

		assertNull(DashboardData.firstRowDimension(new DashboardView()));
	}
}
