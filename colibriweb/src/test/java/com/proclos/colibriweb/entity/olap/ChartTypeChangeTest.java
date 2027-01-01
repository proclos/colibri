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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;

/**
 * The column count means something else per widget type group: "select column n" for Chart.js charts, the
 * progress column for a table or event list, value/comparison pairs for KPI. Changing the type across groups must not carry
 * it over (a chart's column select would otherwise turn a column of the new table into progress bars).
 */
class ChartTypeChangeTest {

    private static Chart chart(ChartType type, int columnCount) {
        ChartViewSetting setting = new ChartViewSetting();
        setting.setChartType(type.getIndex());
        setting.setColumnCount(columnCount);
        return new Chart(setting, null);
    }

    @Test
    void columnCountIsResetAcrossTypeGroups() {
        Chart chart = chart(ChartType.BARS, 3);
        chart.setChartType(ChartType.TABLE.getIndex());
        assertEquals(0, chart.getSetting().getColumnCount());

        chart = chart(ChartType.TABLE, 2);
        chart.setChartType(ChartType.KPI.getIndex());
        assertEquals(0, chart.getSetting().getColumnCount());
    }

    @Test
    void columnCountIsKeptBetweenCharts() {
        Chart chart = chart(ChartType.BARS, 3);
        chart.setChartType(ChartType.LINES.getIndex());
        assertEquals(3, chart.getSetting().getColumnCount());
    }

    @Test
    void tableHasNoProgressColumn() {
        // the progress column is an event-list feature: a table's column count is not carried over
        Chart chart = chart(ChartType.TABLE, 2);
        chart.setChartType(ChartType.EVENT_LIST.getIndex());
        assertEquals(0, chart.getSetting().getColumnCount());
        assertFalse(chart.isChartJs(), "an event list is no Chart.js chart");
        assertNull(chart(ChartType.TABLE, 1).getProgressCoordinate());
    }

    @Test
    void kpiColumnsAreTheCircularColumns() {
        Chart chart = chart(ChartType.KPI, 2); // column count 2: comparison, not the cards per line
        assertEquals(3, chart.getKpiColumns());
        chart.getSetting().setKpiColumns(5);
        assertEquals(5, chart.getKpiColumns());
        // 0: all cards in one line (none without data, still a valid column count); a circular chart needs 1
        chart.getSetting().setKpiColumns(0);
        assertEquals(1, chart.getKpiColumns());
        assertEquals(0, chart.getSetting().getKpiColumns());
        assertEquals(1, chart.getSetting().getCircularColumns());
    }

    @Test
    void rankingSharesTheChartsColumnChoiceButIsNoPlainChart() {
        // its column count is "value column n", as a chart's "select column n"
        Chart chart = chart(ChartType.BARS, 2);
        chart.setChartType(ChartType.RANKING.getIndex());
        assertEquals(2, chart.getSetting().getColumnCount());
        assertTrue(chart.isRanking());
        assertFalse(chart.isChartJs(), "rendered with its list, not as a chart alone");
        assertEquals(11, ChartType.RANKING.getIndex());
        assertEquals("01.", chart.rank(0));
        assertEquals("10.", chart.rank(9));
    }

    @Test
    void noMinimumOfRowsHidesNothing() {
        Chart chart = chart(ChartType.RANKING, 0);
        assertFalse(chart.isBelowMinRows());
        chart.getSetting().setMinRows(2);
        assertFalse(chart.isBelowMinRows(), "without data there is nothing to count");
    }

    @Test
    void noProgressColumnWithoutData() {
        Chart chart = chart(ChartType.EVENT_LIST, 1);
        assertNull(chart.getProgressCoordinate());
        assertEquals(0, chart.progressPercent(null, null));
    }

	@Test
	void eventListIsNotOfferedTheOthersAre() {
		assertFalse(ChartType.EVENT_LIST.isSelectable());
		for (ChartType type : ChartType.values()) {
			if (type != ChartType.EVENT_LIST) {
				assertTrue(type.isSelectable(), type.name());
			}
		}
	}

	@Test
	void typeOfStoredIndex() {
		assertEquals(ChartType.TABLE, ChartType.ofIndex(-1));
		assertEquals(ChartType.KPI, ChartType.ofIndex(9));
		assertEquals(ChartType.RANKING, ChartType.ofIndex(11));
		assertNull(ChartType.ofIndex(12));
		assertNull(ChartType.ofIndex(-2));
		assertNull(ChartType.ofIndex(null));
	}
}
