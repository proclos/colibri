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

package com.proclos.colibriweb.rules;

import java.util.List;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.olap.DashboardView;

/**
 * How a dashboard is put together -- the one place the dashboard editor and the API ({@code /api/olap/dashboards}) take
 * it from, so the two can't drift apart (plan {@code dashboard-mcp.md} §4). JSF-free, as {@link NamingRules}.
 * <ul>
 * <li>A View has at most one table widget.</li>
 * <li>A SELECTION or PDF widget is a table and alone in its View.</li>
 * <li>Selection widgets stand in a column of their own (the page's selection canvas), in the dashboard's order. Each
 * one's selection filters every other widget, and the selection widgets after it, never one before it
 * ({@code DashboardEditor.ignoredSelections}): among selection widgets the order is the wiring, nothing else stores it.</li>
 * <li>The last selection widget stays while widgets without a selection exist.</li>
 * <li>A dashboard's Views are numbered by their order ({@code D<dashboard id>C<position>}).</li>
 * </ul>
 * The editor adjusts quietly where a person picks from a menu (a second table becomes bars); the API asks first with the
 * {@code …Problem} methods and refuses with their text.
 */
public final class DashboardRules {

	private DashboardRules() {
	}

	public static boolean isTable(ChartViewSetting s) {
		return s != null && ChartType.TABLE.getIndex().equals(s.getChartType());
	}

	/** SELECTION and PDF widgets: one per View, nothing beside them. */
	public static boolean isSingle(ChartViewType type) {
		return ChartViewType.PDF.equals(type) || ChartViewType.SELECTION.equals(type);
	}

	public static boolean isSelection(ChartViewSetting s) {
		return isTable(s) && ChartViewType.SELECTION.equals(s.getChartViewType());
	}

	/** Whether a widget may be added to the View: none of its widgets is a SELECTION or PDF one. */
	public static boolean canAddWidget(DashboardView view) {
		return view != null && (view.getCharts() == null || view.getCharts().stream().noneMatch(s -> s != null && isSingle(s.getChartViewType())));
	}

	/** Whether the widget may be a table: it is one, or no other widget of its View is. */
	public static boolean canBeTable(ChartViewSetting s) {
		if (s == null || s.getView() == null || s.getView().getCharts() == null) {
			return true;
		}
		return isTable(s) || s.getView().getCharts().stream().filter(o -> o != null && o != s).noneMatch(DashboardRules::isTable);
	}

	/** Whether the widget may be a SELECTION or PDF one: it is one, or it is its View's only widget. */
	public static boolean canBeSingle(ChartViewSetting s) {
		if (s == null || s.getView() == null || s.getView().getCharts() == null) {
			return true;
		}
		return isSingle(s.getChartViewType()) || s.getView().getCharts().size() <= 1;
	}

	/**
	 * Adds the widget at the View's end, as the editor's "add chart": a SELECTION/PDF widget into a View with widgets becomes
	 * NORMAL, a second table becomes bars. The caller checks {@link #canAddWidget} first.
	 */
	public static void addWidget(DashboardView view, ChartViewSetting s) {
		if (isSingle(s.getChartViewType()) && view.getCharts() != null && !view.getCharts().isEmpty()) {
			s.setChartViewType(ChartViewType.NORMAL);
		}
		s.setView(view);
		if (isTable(s) && view.getCharts().stream().anyMatch(DashboardRules::isTable)) {
			s.setChartType(ChartType.BARS.getIndex());
		}
		s.setSortOrder(view.getCharts().size());
		s.setChart(null);
		view.getCharts().add(s);
		numberWidgets(view);
	}

	/** After the widget's chart type changed: a table where the View has one becomes bars; a chart is a NORMAL widget. */
	public static void chartTypeChanged(ChartViewSetting s) {
		if (isTable(s) && !canBeTable(s)) {
			s.setChartType(ChartType.BARS.getIndex());
		}
		if (s.getChartType() != null && !isTable(s)) {
			s.setChartViewType(ChartViewType.NORMAL);
		}
		s.setChart(null);
	}

	/** After the widget type (NORMAL, SELECTION, PDF) changed: a SELECTION/PDF widget is a table, alone in its View, else NORMAL. */
	public static void widgetTypeChanged(ChartViewSetting s) {
		if (isSingle(s.getChartViewType())) {
			s.setChartType(ChartType.TABLE.getIndex());
			if (!canBeSingle(s)) {
				s.setChartViewType(ChartViewType.NORMAL);
			}
		}
		if (!ChartViewType.PDF.equals(s.getChartViewType())) {
			s.setPdfFetcherAttribute(null);
		}
		s.setChart(null);
	}

	/**
	 * Why the widget may not be removed, or null: the last selection widget stays while widgets without one exist, since they
	 * depend on it. {@code views}: the dashboard's Views with widgets.
	 */
	public static String removalProblem(ChartViewSetting s, List<DashboardView> views) {
		if (!isSelection(s)) {
			return null;
		}
		long selectionViews = views.stream().filter(v -> v.getCharts().stream().anyMatch(DashboardRules::isSelection)).count();
		boolean others = views.stream().anyMatch(v -> !v.getCharts().isEmpty() && v.getCharts().stream().noneMatch(DashboardRules::isSelection));
		return selectionViews <= 1 && others ? "the last selection widget stays while other widgets depend on it: remove those first" : null;
	}

	/** The widgets' order within their View is their list's order. */
	public static void numberWidgets(DashboardView view) {
		if (view == null || view.getCharts() == null) {
			return;
		}
		for (int i = 0; i < view.getCharts().size(); i++) {
			view.getCharts().get(i).setSortOrder(i);
		}
	}

	/** The Views' order is the list's; each is named after its place ({@code D<dashboard id>C<position>}). */
	public static void numberViews(Long dashboardId, List<DashboardView> ordered) {
		for (int i = 0; i < ordered.size(); i++) {
			ordered.get(i).setSortOrder(i);
			ordered.get(i).setName("D" + dashboardId + "C" + i);
		}
	}
}
