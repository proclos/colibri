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

package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;

/**
 * A dashboard widget without data shows the no-data placeholder: a chart whose values are all empty or 0, an
 * event list or a ranking without rows. Tables keep their own empty message, KPI cards their labels.
 */
class NoDataTest {

	private static Chart chart(ChartType type) {
		ChartViewSetting setting = new ChartViewSetting();
		setting.setChartType(type.getIndex());
		return new Chart(setting, null);
	}

	@Test
	void widgetsWithoutDataHaveNone() {
		assertTrue(chart(ChartType.BARS).isNoData());
		assertTrue(chart(ChartType.PIE).isNoData());
		assertTrue(chart(ChartType.EVENT_LIST).isNoData());
		assertTrue(chart(ChartType.RANKING).isNoData());
		assertFalse(chart(ChartType.TABLE).isNoData(), "a table shows its own empty message");
		assertFalse(chart(ChartType.KPI).isNoData(), "KPI cards keep their labels");
	}

	@Test
	void onlyEmptyAndZeroValuesAreNoData() {
		assertFalse(Chart.hasPlottedValue("{\"data\":{\"labels\":[],\"datasets\":[]}}"));
		assertFalse(Chart.hasPlottedValue("{\"data\":{\"labels\":[\"a\",\"b\"],\"datasets\":[{\"data\":[0,null]},{\"data\":[0.0]}]}}"));
		assertTrue(Chart.hasPlottedValue("{\"data\":{\"labels\":[\"a\",\"b\"],\"datasets\":[{\"data\":[0,null]},{\"data\":[0,-3.5]}]}}"));
		// XY and bubble points
		assertFalse(Chart.hasPlottedValue("{\"data\":{\"datasets\":[{\"data\":[{\"x\":1,\"y\":0}]}]}}"));
		assertTrue(Chart.hasPlottedValue("{\"data\":{\"datasets\":[{\"data\":[{\"x\":1,\"y\":2}]}]}}"));
		assertTrue(Chart.hasPlottedValue("{\"data\":{\"datasets\":[{\"data\":[{\"x\":1,\"y\":0,\"r\":4}]}]}}"));
		assertFalse(Chart.hasPlottedValue(null));
	}
}
