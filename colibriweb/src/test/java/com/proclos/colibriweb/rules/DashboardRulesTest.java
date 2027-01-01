package com.proclos.colibriweb.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.olap.DashboardView;

/** How a dashboard is put together, as the editor and the API both take it from DashboardRules. */
class DashboardRulesTest {

	private static ChartViewSetting widget(ChartType type, ChartViewType widgetType) {
		ChartViewSetting s = new ChartViewSetting();
		s.setChartType(type.getIndex());
		s.setChartViewType(widgetType);
		return s;
	}

	private static DashboardView view(ChartViewSetting... widgets) {
		DashboardView v = new DashboardView();
		for (ChartViewSetting w : widgets) {
			DashboardRules.addWidget(v, w);
		}
		return v;
	}

	@Test
	void aSecondTableBecomesBarsAndOrderIsNumbered() {
		ChartViewSetting first = widget(ChartType.TABLE, ChartViewType.NORMAL);
		ChartViewSetting second = widget(ChartType.TABLE, ChartViewType.NORMAL);
		DashboardView v = view(first, second);
		assertEquals(ChartType.BARS.getIndex(), second.getChartType(), "one table per View");
		assertEquals(List.of(0, 1), v.getCharts().stream().map(ChartViewSetting::getSortOrder).toList());
		assertFalse(DashboardRules.canBeTable(second));
		assertTrue(DashboardRules.canBeTable(first));
	}

	@Test
	void selectionAndPdfWidgetsAreAlone() {
		ChartViewSetting selection = widget(ChartType.TABLE, ChartViewType.SELECTION);
		DashboardView v = view(selection);
		assertFalse(DashboardRules.canAddWidget(v), "nothing beside a SELECTION widget");

		ChartViewSetting bars = widget(ChartType.BARS, ChartViewType.NORMAL);
		ChartViewSetting late = widget(ChartType.TABLE, ChartViewType.PDF);
		view(bars, late);
		assertEquals(ChartViewType.NORMAL, late.getChartViewType(), "a PDF widget added beside others becomes NORMAL");
		assertFalse(DashboardRules.canBeSingle(late));

		ChartViewSetting chart = widget(ChartType.PIE, ChartViewType.NORMAL);
		view(chart);
		chart.setChartViewType(ChartViewType.SELECTION);
		DashboardRules.widgetTypeChanged(chart);
		assertEquals(ChartType.TABLE.getIndex(), chart.getChartType(), "a SELECTION widget is a table");

		chart.setPdfFetcherAttribute("Datei");
		chart.setChartType(ChartType.LINES.getIndex());
		DashboardRules.chartTypeChanged(chart);
		assertEquals(ChartViewType.NORMAL, chart.getChartViewType(), "a chart is a NORMAL widget");
		DashboardRules.widgetTypeChanged(chart);
		assertNull(chart.getPdfFetcherAttribute(), "a PDF setting goes with the PDF type");
	}

	@Test
	void theLastSelectionStaysWhileOthersDependOnIt() {
		ChartViewSetting selection = widget(ChartType.TABLE, ChartViewType.SELECTION);
		ChartViewSetting other = widget(ChartType.BARS, ChartViewType.NORMAL);
		DashboardView top = view(selection);
		DashboardView below = view(other);
		assertNotNull(DashboardRules.removalProblem(selection, List.of(top, below)));
		assertNull(DashboardRules.removalProblem(other, List.of(top, below)), "a widget without selection may go");
		assertNull(DashboardRules.removalProblem(selection, List.of(top)), "alone it may go");

		ChartViewSetting second = widget(ChartType.TABLE, ChartViewType.SELECTION);
		assertNull(DashboardRules.removalProblem(selection, List.of(top, view(second), below)), "another selection widget stays");
	}

	@Test
	void viewsAreNamedAfterTheirPlace() {
		DashboardView a = new DashboardView();
		DashboardView b = new DashboardView();
		DashboardRules.numberViews(301L, List.of(b, a));
		assertEquals("D301C0", b.getName());
		assertEquals(1, a.getSortOrder());
		assertEquals("D301C1", a.getName());
	}
}
