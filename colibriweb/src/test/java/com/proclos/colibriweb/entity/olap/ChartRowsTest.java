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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.editors.olap.ChartDetail;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.olap.CellContent;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.TestDimensions;

/**
 * Which rows a dashboard widget draws: the bottom rows of the top/bottom switch and the "Rest" of a chart that
 * sums its rows when a row limit leaves some out, the View's own maxRows (its cut rows) included.
 */
class ChartRowsTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** One row and one column dimension: a header row, then one row per name with its value. */
	static class Widget extends ChartDetail {
		static final LinkedHashMap<String, HeaderColumn> HEADER = new LinkedHashMap<>();
		static {
			for (String name : List.of("Artikel", "Umsatz")) {
				HeaderColumn column = new HeaderColumn();
				column.setId(HEADER.size());
				column.setName(name);
				HEADER.put(name, column);
			}
		}
		final List<OlapDataRow> data = new ArrayList<>();
		final List<OlapDataRow> cut = new ArrayList<>();

		Widget(Object... namesAndValues) {
			OlapDataRow header = new OlapDataRow();
			header.setHeader(HEADER);
			header.setData(new String[] { "", "Umsatz" });
			data.add(header);
			add(data, namesAndValues);
		}

		Widget cut(Object... namesAndValues) {
			add(cut, namesAndValues);
			return this;
		}

		private static void add(List<OlapDataRow> rows, Object... namesAndValues) {
			for (int i = 0; i < namesAndValues.length; i += 2) {
				Double value = (Double) namesAndValues[i + 1];
				OlapDataRow row = new OlapDataRow();
				row.setHeader(HEADER);
				row.setData(new String[] { (String) namesAndValues[i], value == null ? "" : String.valueOf(value) });
				row.setRawValues(Collections.singletonList(new CellContent(value, null, null)));
				rows.add(row);
			}
		}

		@Override
		public List<OlapDataRow> getOlapData() {
			return data;
		}

		@Override
		public List<OlapDataRow> getCutRows() {
			return cut;
		}

		private final List<DynamicDimension> columns = List.of(TestDimensions.plain("Kennzahlen"));
		private final List<DynamicDimension> rows = List.of(TestDimensions.plain("Artikel"));

		@Override
		public List<DynamicDimension> getColumns() {
			return columns;
		}

		@Override
		public List<DynamicDimension> getRows() {
			return rows;
		}

		@Override
		public List<DynamicDimension> getFilters() {
			return List.of();
		}
	}

	private static ChartViewSetting setting(ChartType type, int rowCount) {
		ChartViewSetting setting = new ChartViewSetting();
		setting.setChartType(type.getIndex());
		setting.setRowCount(rowCount);
		return setting;
	}

	private static JsonNode config(ChartViewSetting setting, Widget widget) throws Exception {
		return MAPPER.readTree(new Chart(setting, widget).getPrimeChartConfig());
	}

	private static List<String> labels(JsonNode config) {
		List<String> labels = new ArrayList<>();
		config.path("data").path("labels").forEach(l -> labels.add(l.asText()));
		return labels;
	}

	private static List<Double> values(JsonNode config, int dataset) {
		List<Double> values = new ArrayList<>();
		config.path("data").path("datasets").get(dataset).path("data").forEach(v -> values.add(v.asDouble()));
		return values;
	}

	@Test
	void lowestValuesFirstWithoutEmptyAndZero() {
		List<Double> values = Arrays.asList(5.0, null, 0.0, -2.0, 3.0, 1.0);
		assertEquals(List.of(3, 5, 4), Chart.lowestPositions(values, 3));
		assertEquals(List.of(3, 5, 4, 0), Chart.lowestPositions(values, 0));
		assertEquals(List.of(), Chart.lowestPositions(Arrays.asList(0.0, null), 15));
	}

	@Test
	void bottomRowsOnlyWhenSwitchedOn() throws Exception {
		Widget widget = new Widget("A", 50.0, "B", 40.0, "C", 30.0, "D", 0.0, "E", -5.0).cut("F", 2.0, "G", null);
		ChartViewSetting setting = setting(ChartType.BARS, 3);
		assertEquals(List.of("A", "B", "C"), labels(config(setting, widget)), "top rows: the View's order");

		setting.setBottomShown(true);
		assertEquals(List.of("A", "B", "C"), labels(config(setting, widget)), "no switch: always the top rows");

		setting.setOrderSwitch(true);
		setting.setBottomShown(true);
		assertTrue(setting.isBottomShown());
		JsonNode bottom = config(setting, widget);
		assertEquals(List.of("E", "F", "C"), labels(bottom), "lowest first, the View's cut rows too, without 0 and empty");
		assertEquals(List.of(-5.0, 2.0, 30.0), values(bottom, 0));

		setting.setBottomShown(false);
		assertEquals(List.of("A", "B", "C"), labels(config(setting, widget)));
	}

	@Test
	void switchNeedsRowCount() {
		ChartViewSetting setting = setting(ChartType.BARS, 0);
		setting.setOrderSwitch(true);
		setting.setBottomShown(true);
		assertFalse(setting.isOrderSwitchShown());
		assertFalse(setting.isBottomShown());
	}

	@Test
	void pieAddsTheRowsLeftOutAsRest() throws Exception {
		Widget widget = new Widget("A", 50.0, "B", 40.0, "C", 30.0, "D", 20.0, "E", 10.0);
		JsonNode pie = config(setting(ChartType.PIE, 3), widget);
		assertEquals(List.of("A", "B", "C", "Others"), labels(pie));
		assertEquals(List.of(50.0, 40.0, 30.0, 30.0), values(pie, 0));

		// the View's own maxRows cut the rows, the widget has no row count
		Widget limited = new Widget("Frei", 4.0, "Verkauft", 155.0).cut("Reserviert", 6.0, "Gesperrt", 36.0);
		JsonNode cut = config(setting(ChartType.PIE, 0), limited);
		assertEquals(List.of("Frei", "Verkauft", "Others"), labels(cut));
		assertEquals(List.of(4.0, 155.0, 42.0), values(cut, 0));

		JsonNode all = config(setting(ChartType.PIE, 0), new Widget("A", 1.0, "B", 2.0));
		assertEquals(List.of("A", "B"), labels(all), "nothing left out: no rest");
	}

	/**
	 * The chart lives as long as its widget: after a new calculation (a selection, a filter, a search) it draws the new rows,
	 * not the values of the first calculation at the new rows' indexes (as before 2026-12-23: the pies showed
	 * the first row of a search instead of the clicked one).
	 */
	@Test
	void newDataAfterRecalculation() throws Exception {
		Widget first = new Widget("Kat. 1", 22.0, "Kat. 2", 22.0, "Kat. 3", 2.0, "Kat. 4", 4.0);
		Widget selection = new Widget("Auch dabei", 120.0, "Bühnennah", 128.0, "Edelticket", 256.0);
		DelegatingWidget widget = new DelegatingWidget(first);
		Chart chart = new Chart(setting(ChartType.PIE, 0), widget);
		JsonNode before = MAPPER.readTree(chart.getPrimeChartConfig());
		assertEquals(List.of(22.0, 22.0, 2.0, 4.0), values(before, 0));

		widget.current = selection; // the widget was calculated again (ChartEditor.calcDone)
		chart.setPrimeChartConfig(null);
		JsonNode after = MAPPER.readTree(chart.getPrimeChartConfig());
		assertEquals(List.of("Auch dabei", "Bühnennah", "Edelticket"), labels(after));
		assertEquals(List.of(120.0, 128.0, 256.0), values(after, 0));

		widget.current = new Widget("Frei", 4.0).cut("Blockiert", 2.0); // and once more, now with cut rows
		chart.setPrimeChartConfig(null);
		JsonNode cut = MAPPER.readTree(chart.getPrimeChartConfig());
		assertEquals(List.of(4.0, 2.0), values(cut, 0));
	}

	/** A widget whose data a recalculation replaces (new lists, as LayoutDetail.setData). */
	static class DelegatingWidget extends Widget {
		Widget current;

		DelegatingWidget(Widget current) {
			this.current = current;
		}

		@Override
		public List<OlapDataRow> getOlapData() {
			return current.getOlapData();
		}

		@Override
		public List<OlapDataRow> getCutRows() {
			return current.getCutRows();
		}
	}

	@Test
	void restOnlyForChartsThatSumTheirRows() throws Exception {
		Widget widget = new Widget("A", 50.0, "B", 40.0, "C", 30.0);
		assertEquals(List.of("A", "B"), labels(config(setting(ChartType.BARS, 2), widget)), "bars don't sum their rows");

		ChartViewSetting stacked = setting(ChartType.BARS_ACC, 2);
		stacked.setSwapData(true); // the rows are the stacked series
		JsonNode config = config(stacked, widget);
		JsonNode datasets = config.path("data").path("datasets");
		assertEquals(3, datasets.size());
		assertEquals("Others", datasets.get(2).path("label").asText());
		assertEquals(List.of(30.0), values(config, 2));

		ChartViewSetting zeroRest = setting(ChartType.PIE, 2);
		assertEquals(List.of("A", "B"), labels(config(zeroRest, new Widget("A", 5.0, "B", 4.0, "C", 0.0))), "a rest of 0 is left out");
	}

	@Test
	void axisChartsKeepTheirPlotWithoutData() {
		assertTrue(new Chart(setting(ChartType.LINES, 0), new Widget()).isNoDataOverlay());
		assertTrue(new Chart(setting(ChartType.BARS, 0), new Widget()).isNoDataOverlay());
		assertFalse(new Chart(setting(ChartType.PIE, 0), new Widget()).isNoDataOverlay());
		assertFalse(new Chart(setting(ChartType.RANKING, 0), new Widget()).isNoDataOverlay());
	}

	@Test
	void theTitleFollowsTheSwitch() {
		ChartViewSetting setting = setting(ChartType.BARS, 15);
		setting.setTitle("Top 15");
		setting.setOrderSwitch(true);
		setting.setBottomShown(true);
		assertEquals("Top 15", setting.getShownTitle(), "no bottom title: the title stays");
		setting.setBottomTitle("Schwächste 15");
		assertEquals("Schwächste 15", setting.getShownTitle());
		setting.setBottomShown(false);
		assertEquals("Top 15", setting.getShownTitle());
	}

	@Test
	void settingsSurviveCopyAndXml() throws Exception {
		ChartViewSetting setting = setting(ChartType.BARS, 15);
		setting.setNoDataTitle("Heute wurden noch keine Tickets verkauft.");
		setting.setNoDataText("Das Diagramm füllt sich mit dem ersten Verkauf.");
		setting.setOrderSwitch(true);
		setting.setBottomTitle("Schwächste 15");
		setting.setBottomDescription("Die schwächsten Artikel");
		ChartViewSetting copy = setting.copyOf();
		ChartViewSetting imported = new ChartViewSetting();
		imported.fromXml(setting.toXml(), null);
		for (ChartViewSetting s : List.of(copy, imported)) {
			assertEquals("Heute wurden noch keine Tickets verkauft.", s.getNoDataTitle());
			assertEquals("Das Diagramm füllt sich mit dem ersten Verkauf.", s.getNoDataText());
			assertTrue(s.isOrderSwitch());
			assertEquals("Schwächste 15", s.getBottomTitle());
			assertEquals("Die schwächsten Artikel", s.getBottomDescription());
		}
		setting.setNoDataTitle("  ");
		assertEquals(null, setting.getNoDataTitle(), "blank: the theme's text");
	}
}
