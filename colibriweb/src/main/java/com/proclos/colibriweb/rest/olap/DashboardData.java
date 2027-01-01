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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.editors.olap.AsyncDashboardLoader;
import com.proclos.colibriweb.editors.olap.ChartDetail;
import com.proclos.colibriweb.editors.olap.CommonFilterDetail;
import com.proclos.colibriweb.editors.olap.DashboardEditor;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.olap.Chart;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.DynamicElementCache;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;

/**
 * A dashboard computed as a reader sees it, without a browser: the filter bar's defaults, optionally with selections as a
 * click on a selection widget makes them (the "[Master Selection]" element of the filter bar's dimension, as
 * {@code DashboardEditor.rebuildSelectionSyntheticFilter}), then per widget what it draws (a chart's labels and series, a
 * table's rows, KPI cards, a ranking, an event list, the no-data case). The REST read {@code POST /api/olap/data/dashboards/{id}}
 * and the MCP tool check_dashboard use it (since 2026-12-23: a dashboard's pies hadn't followed a click, and no read could
 * show what a widget draws for a given selection).
 *
 * Without selections a selection widget's preselection is not applied: it is named ({@link Widget#preselects}). Runs on the
 * caller's thread without a transaction (the View loader reads dimensions on worker threads).
 */
public final class DashboardData {

	private static final Logger log = LogManager.getLogger(DashboardData.class);
	private static final ObjectMapper JSON = new ObjectMapper();

	private DashboardData() {
	}

	/** One series of a chart: its label (a measure, or a row with Swap Data) and a value per label. */
	public record Series(String label, List<Double> values) {
	}

	/** A table row as shown: its row labels, then its formatted values. */
	public record TableRow(List<String> labels, List<String> values) {
	}

	public record Item(String name, String value) {
	}

	/**
	 * What one widget shows. {@code charts}: one per drawn chart (a pie per measure draws several), each with its labels and
	 * series; {@code rows}: a table's first rows ({@code rowCount} all of them); {@code items}: KPI cards, ranking or event
	 * list entries.
	 */
	public record Widget(Long viewId, Long widgetId, String type, String title, boolean active, String selectsOn, Integer preselects,
			boolean noData, String noDataTitle, List<ChartData> charts, Integer rowCount, List<TableRow> rows, List<Item> items, String error) {
	}

	/** One drawn chart: its first labels and series (at most {@code rows} each) and how many it has in all. */
	public record ChartData(List<String> labels, int labelCount, List<Series> series, int seriesCount) {
	}

	public record Result(Long id, String name, Integer version, Map<String, String> filterBar, Map<String, List<String>> selections,
			List<Widget> widgets, List<String> warnings) {
	}

	/**
	 * Computes the dashboard. {@code selections}: dimension → element names (one for a single-selection widget; several
	 * are summed, or as the selection widget aggregates them); every dimension must be a selection widget's row dimension.
	 * {@code shown}: rows and labels per widget. {@code control}: the time limit and cancel of the whole computation
	 * ({@link ViewReads#dashboard}, the way to call this); stopped, it throws {@link OlapReadCancelledException}.
	 */
	static Result compute(Dashboard d, ColibriUser user, Map<String, List<String>> selections, int shown, ReadControl control) {
		Map<String, List<String>> wanted = selections == null ? Map.of() : selections;
		d.getConnection().initialize(2); // the loader's threads walk the managed dimensions' lazy collections
		DynamicElementCache cache = new DynamicElementCache();
		CommonFilterDetail common = d.getFilterView().map(f -> new CommonFilterDetail(f, user, null, cache, null)).orElse(null);
		List<DashboardView> views = DashboardEdits.chartViews(d);
		List<DashboardView> masters = views.stream().filter(DashboardView::isMaster).toList();
		Map<String, ChartViewSetting> selectionWidgets = new LinkedHashMap<>();
		for (DashboardView m : masters) {
			String dim = firstRowDimension(m);
			m.getCharts().stream().filter(DashboardRules::isSelection).findFirst().ifPresent(s -> {
				if (dim != null) {
					selectionWidgets.putIfAbsent(dim, s);
				}
			});
		}
		if (!wanted.isEmpty()) {
			if (common == null) {
				throw OlapApiException.badRequest("Dashboard " + d.getId() + " has no filter bar: selections can't apply");
			}
			for (Map.Entry<String, List<String>> e : wanted.entrySet()) {
				ChartViewSetting widget = selectionWidgets.get(e.getKey());
				if (widget == null) {
					throw OlapApiException.badRequest("No selection widget selects on '" + e.getKey() + "'; selection widgets select on "
							+ (selectionWidgets.isEmpty() ? "nothing (the dashboard has none)" : String.join(", ", selectionWidgets.keySet())));
				}
				select(common, e.getKey(), e.getValue(), widget);
			}
		}
		AsyncDashboardLoader loader = new AsyncDashboardLoader(ignoredSelections(masters));
		loader.setReadControl(control);
		Map<DashboardView, ChartDetail> details = new LinkedHashMap<>();
		Map<DashboardView, String> errors = new HashMap<>();
		// the selection widgets first, top down, as the dashboard does: the others read them (AsyncDashboardLoader.getOverrideMode)
		List<DashboardView> order = new ArrayList<>(masters);
		views.stream().filter(v -> !v.isMaster()).forEach(order::add);
		for (DashboardView v : order) {
			control.check();
			try {
				ChartDetail detail = loader.prepareDetail(v, details, user, null, cache, common, true);
				if (detail != null) {
					details.put(v, detail);
				}
			} catch (OlapReadCancelledException e) {
				throw e;
			} catch (Exception e) {
				log.warn("Dashboard data " + d.getId() + " View " + v.getId() + ": " + Errors.describe(e), e);
				errors.put(v, Errors.describe(e));
			}
		}
		List<Widget> widgets = new ArrayList<>();
		List<String> warnings = new ArrayList<>();
		Set<String> selectionDims = new HashSet<>();
		for (DashboardView v : views) {
			ChartDetail detail = details.get(v);
			for (ChartViewSetting s : v.getCharts().stream().sorted(Comparator.comparing(x -> x.getSortOrder() == null ? 0 : x.getSortOrder())).toList()) {
				String selectsOn = DashboardRules.isSelection(s) ? firstRowDimension(v) : null;
				if (selectsOn != null && !selectionDims.add(selectsOn)) {
					warnings.add("two selection widgets select on " + selectsOn + ": the last click wins; use one per dimension");
				}
				Integer preselects = selectsOn != null && s.getPreSelectedOlapRows() > 0 && !wanted.containsKey(selectsOn) ? s.getPreSelectedOlapRows() : null;
				if (detail == null) {
					widgets.add(new Widget(v.getId(), s.getId(), typeName(s), title(s), !Boolean.FALSE.equals(s.getActive()), selectsOn, preselects, false,
							null, null, null, null, null, errors.getOrDefault(v, "not computed")));
					continue;
				}
				widgets.add(widget(v, s, detail, selectsOn, preselects, shown));
				if (s.getMinRows() != null && s.getMinRows() > 0 && new Chart(s, detail).isBelowMinRows()) {
					warnings.add("widget " + s.getId() + " is hidden from readers: fewer than minRows " + s.getMinRows() + " rows");
				}
			}
		}
		Map<String, String> filterBar = new LinkedHashMap<>();
		if (common != null) {
			for (DynamicDimension f : common.getFilters()) {
				filterBar.put(f.getName(), selected(f));
			}
		}
		return new Result(d.getId(), d.getName(), d.getVersion(), filterBar, wanted, widgets, warnings);
	}

	/**
	 * The first row dimension of a View, from its layout ({@code <rows><dimension name=…>}), else from the stored summary
	 * ("Customer, Product"), which older Views lack.
	 */
	static String firstRowDimension(DashboardView v) {
		String xml = v.getComponentXML();
		if (xml != null && !xml.isBlank()) {
			try {
				Element rows = XMLUtil.stringTojdom(xml).getChild("rows");
				Element first = rows != null ? rows.getChild("dimension") : null;
				if (first != null && first.getAttributeValue("name") != null) {
					return first.getAttributeValue("name");
				}
			} catch (Exception e) {
				log.debug("View " + v.getId() + ": layout unreadable, " + e.getMessage());
			}
		}
		String rows = v.getRows();
		return rows == null || rows.isBlank() ? null : rows.split(",")[0].trim();
	}

	/** Per selection widget the row dimensions of the selection widgets below it: a selection never filters one above it. */
	private static Map<DashboardView, Set<String>> ignoredSelections(List<DashboardView> masters) {
		Map<DashboardView, Set<String>> result = new HashMap<>();
		for (int i = 0; i < masters.size(); i++) {
			Set<String> below = new HashSet<>();
			for (int j = i + 1; j < masters.size(); j++) {
				String name = firstRowDimension(masters.get(j));
				if (name != null) {
					below.add(name);
				}
			}
			result.put(masters.get(i), below);
		}
		return result;
	}

	/** The filter bar's dimension set to the selected elements, as a click does (DashboardEditor.rebuildSelectionSyntheticFilter). */
	private static void select(CommonFilterDetail common, String dimension, List<String> names, ChartViewSetting widget) {
		if (names == null || names.isEmpty()) {
			throw OlapApiException.badRequest("Selection on '" + dimension + "' names no element");
		}
		Optional<DynamicDimension> found = common.getDynamicDimensionByName(dimension);
		if (found.isEmpty()) {
			throw OlapApiException.badRequest("The filter bar has no dimension '" + dimension + "'");
		}
		DynamicDimension filter = found.get();
		common.getRows().remove(filter);
		common.getColumns().remove(filter);
		common.getUnused().remove(filter);
		if (!common.getFilters().contains(filter)) {
			common.addToFilters(filter, 0);
		}
		boolean dynamic = false;
		for (String name : names) {
			IElement element = filter.getElementByName(name);
			if (element == null && filter.getDynamicForrest().getTreeManagerInternal(name) == null) {
				throw OlapApiException.badRequest("Element '" + name + "' not found in dimension '" + dimension + "'");
			}
			dynamic |= filter.getDynamicForrest().getTreeManagerInternal(name) != null;
		}
		List<INamedValue<Double>> children = names.stream().map(name -> (INamedValue<Double>) new NamedValue<Double>(name, 1.0)).collect(Collectors.toList());
		ElementOperation operation = widget.getEffectiveAggregateMode();
		IElement synthetic = filter.getDynamicForrest().addSyntheticElement(DashboardEditor.FILTER_NAME, children, true, false, operation, null);
		if (dynamic) {
			ITreeManager manager = filter.getDynamicForrest().getTreeManager(synthetic.getName());
			manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
		}
		ElementWrapper wrapper = new ElementWrapper();
		wrapper.setElement(synthetic);
		wrapper.setFlag(ElementWrapper.FLAG_SELECTED);
		filter.getSelectionHandler().getSelectedElementObjects().add(0, wrapper);
		filter.getSelectionHandler().setSelectedFilterElement(wrapper);
		common.checkFilterUnused(filter);
	}

	private static Widget widget(DashboardView v, ChartViewSetting s, ChartDetail detail, String selectsOn, Integer preselects, int shown) {
		boolean active = !Boolean.FALSE.equals(s.getActive());
		try {
			Chart chart = new Chart(s, detail);
			if (chart.isNoData()) {
				return new Widget(v.getId(), s.getId(), typeName(s), title(s), active, selectsOn, preselects, true,
						s.getNoDataTitle(), null, null, null, null, null);
			}
			if (DashboardRules.isTable(s)) {
				List<OlapDataRow> data = detail.getOlapData().stream().filter(row -> row.getRawValueCount() > 0).toList(); // not the headers
				List<TableRow> rows = data.subList(0, Math.min(shown, data.size())).stream().map(DashboardData::tableRow).toList();
				return new Widget(v.getId(), s.getId(), typeName(s), title(s), active, selectsOn, preselects, false, null, null, data.size(), rows,
						null, null);
			}
			List<Item> items = null;
			if (chart.isKpi()) {
				items = chart.getKpiCards().stream().map(c -> new Item(c.label(), c.value() + (c.trendText() == null ? "" : " (" + c.trendText() + ")")))
						.toList();
			} else if (chart.isRanking()) {
				items = chart.getRankingRows().stream().limit(shown).map(r -> new Item(r.name(), r.valueText())).toList();
			} else if (chart.isEventList()) {
				items = chart.getEventRows().stream().limit(shown).map(r -> new Item(r.name(), r.progressLabel())).toList();
			}
			if (items != null) {
				return new Widget(v.getId(), s.getId(), typeName(s), title(s), active, selectsOn, preselects, false, null, null, null, null, items, null);
			}
			List<String> configs = chart.isCircularMultiChart() ? chart.getPrimeChartConfigs() : List.of(chart.getPrimeChartConfig());
			List<ChartData> charts = new ArrayList<>();
			for (String config : configs) {
				JsonNode data = JSON.readTree(config).path("data");
				List<String> labels = new ArrayList<>();
				data.path("labels").forEach(l -> labels.add(l.asText()));
				List<Series> series = new ArrayList<>();
				for (JsonNode set : data.path("datasets")) {
					List<Double> values = new ArrayList<>();
					set.path("data").forEach(x -> values.add(x.isNumber() ? x.asDouble() : null));
					series.add(new Series(set.path("label").asText(null), values.subList(0, Math.min(shown, values.size()))));
				}
				charts.add(new ChartData(labels.subList(0, Math.min(shown, labels.size())), labels.size(), series.subList(0, Math.min(shown, series.size())),
						series.size()));
			}
			return new Widget(v.getId(), s.getId(), typeName(s), title(s), active, selectsOn, preselects, false, null, charts, null, null, null, null);
		} catch (OlapReadCancelledException e) {
			throw e;
		} catch (Exception e) {
			log.warn("Dashboard data widget " + s.getId() + ": " + Errors.describe(e), e);
			return new Widget(v.getId(), s.getId(), typeName(s), title(s), active, selectsOn, preselects, false, null, null, null, null, null,
					"could not be drawn: " + Errors.describe(e));
		}
	}

	private static TableRow tableRow(OlapDataRow row) {
		String[] cells = row.getData() == null ? new String[0] : row.getData();
		int offset = Math.min(row.getRawDataOffset(), cells.length);
		List<String> labels = new ArrayList<>();
		List<String> values = new ArrayList<>();
		for (int i = 0; i < cells.length; i++) {
			String text = cells[i] == null ? "" : cells[i].trim();
			(i < offset ? labels : values).add(text);
		}
		return new TableRow(labels, values);
	}

	private static String title(ChartViewSetting s) {
		return s.getTitle() == null || s.getTitle().isBlank() ? null : s.getTitle().trim();
	}

	/** The widget's kind as the widget API names it: chart type, and for a table its widget type (selection, pdf). */
	public static String typeName(ChartViewSetting s) {
		Chart.ChartType t = s.getChartType() == null ? null : Chart.ChartType.ofIndex(s.getChartType());
		String name = t == null ? "type " + s.getChartType() : t.name().toLowerCase().replace('_', ' ');
		String widgetType = DashboardRules.isTable(s) && s.getChartViewType() != null ? s.getChartViewType().name() : null;
		return widgetType != null && !"NORMAL".equals(widgetType) ? widgetType.toLowerCase() + " " + name : name;
	}

	private static String selected(DynamicDimension f) {
		try {
			ElementWrapper e = f.getSelectionHandler().getSelectedFilterElement();
			return e == null || e.getElement() == null ? "(all)" : e.getElement().getName();
		} catch (Exception x) {
			return "?";
		}
	}
}
