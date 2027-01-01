package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.rest.olap.dto.WidgetPayload;
import com.proclos.colibriweb.rules.DashboardRules;

/** A widget's properties through the API: a partial change keeps what it doesn't name; types follow DashboardRules, refused with a reason. */
class DashboardWidgetsTest {

	private static ChartViewSetting widget(ChartType type) {
		ChartViewSetting s = new ChartViewSetting();
		s.setChartType(type.getIndex());
		s.setTitle(" Top 15");
		s.setDescription("Nach Umsatz brutto");
		s.setRowCount(15);
		return s;
	}

	@Test
	void givenFieldsChangeOthersStay() {
		ChartViewSetting s = widget(ChartType.BARS);
		WidgetPayload r = new WidgetPayload();
		r.orderSwitch = true;
		r.bottomTitle = "Bottom 15";
		r.noDataTitle = "Noch keine Verkäufe heute.";
		r.title = "";
		DashboardWidgets.apply(s, r);
		assertTrue(s.isOrderSwitch());
		assertEquals("Bottom 15", s.getBottomTitle());
		assertEquals("Noch keine Verkäufe heute.", s.getNoDataTitle());
		assertNull(s.getTitle(), "\"\" clears");
		assertEquals("Nach Umsatz brutto", s.getDescription(), "omitted: unchanged");
		assertEquals(15, s.getRowCount());

		WidgetPayload clear = new WidgetPayload();
		clear.noDataTitle = "";
		DashboardWidgets.apply(s, clear);
		assertNull(s.getNoDataTitle());
	}

	@Test
	void payloadShowsWhatTheEditorShows() {
		ChartViewSetting s = widget(ChartType.TABLE);
		s.setChartViewType(ChartViewType.SELECTION);
		WidgetPayload p = DashboardWidgets.payload(s);
		assertEquals("SELECTION", p.widgetType);
		assertEquals(1, p.selectionMode);
		assertEquals(" Top 15", p.title, "a designer's blank title stays");
		assertFalse(p.orderSwitch);
		assertNull(DashboardWidgets.payload(widget(ChartType.BARS)).widgetType, "a chart has no table widget type");
	}

	/** A View with these widgets, ids 1.., as the dashboard's. */
	private static DashboardView view(ChartViewSetting... widgets) {
		DashboardView v = new DashboardView();
		v.setId(7L);
		long id = 1;
		for (ChartViewSetting w : widgets) {
			w.setId(id++);
			DashboardRules.addWidget(v, w);
		}
		return v;
	}

	@Test
	void typeChangesFollowTheRules() {
		ChartViewSetting bars = widget(ChartType.BARS);
		ChartViewSetting table = widget(ChartType.TABLE);
		view(bars, table);

		WidgetPayload toTable = new WidgetPayload();
		toTable.type = ChartType.TABLE.getIndex();
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(bars, toTable), "one table per View");

		WidgetPayload selection = new WidgetPayload();
		selection.widgetType = "SELECTION";
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(table, selection), "a SELECTION widget is alone in its View");

		WidgetPayload toPie = new WidgetPayload();
		toPie.type = ChartType.PIE.getIndex();
		DashboardWidgets.apply(table, toPie);
		assertEquals(ChartType.PIE.getIndex(), table.getChartType(), "a table becomes a chart");
		DashboardWidgets.apply(bars, toTable);
		assertEquals(ChartType.TABLE.getIndex(), bars.getChartType(), "the View's table is gone: another may be one");

		WidgetPayload modes = new WidgetPayload();
		modes.selectionMode = 2;
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(bars, modes), "selection settings need a SELECTION widget");

		WidgetPayload unknown = new WidgetPayload();
		unknown.type = 42;
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(bars, unknown));

		WidgetPayload range = new WidgetPayload();
		range.compression = 101;
		range.title = "not applied";
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(bars, range));
		assertEquals(" Top 15", bars.getTitle(), "a refused change changes nothing");
	}

	@Test
	void aSelectionWidgetIsATableAlone() {
		ChartViewSetting alone = widget(ChartType.BARS);
		view(alone);
		WidgetPayload selection = new WidgetPayload();
		selection.widgetType = "selection";
		selection.preselect = 3;
		selection.aggregate = "SUM";
		DashboardWidgets.apply(alone, selection);
		assertEquals(ChartType.TABLE.getIndex(), alone.getChartType(), "made a table");
		assertEquals(ChartViewType.SELECTION, alone.getChartViewType());
		assertEquals(1, alone.getOlapSelectionMode(), "single, as a widget read without one");
		assertEquals(3, alone.getPreSelectedOlapRows());
		assertEquals("SUM", DashboardWidgets.payload(alone).aggregate);

		WidgetPayload asPie = new WidgetPayload();
		asPie.type = ChartType.PIE.getIndex();
		DashboardWidgets.apply(alone, asPie);
		assertEquals(ChartViewType.NORMAL, alone.getChartViewType(), "a chart is a NORMAL widget");

		WidgetPayload pdfOnChart = new WidgetPayload();
		pdfOnChart.pdfAttribute = "Datei";
		assertThrows(OlapApiException.class, () -> DashboardWidgets.apply(alone, pdfOnChart));
	}
}
