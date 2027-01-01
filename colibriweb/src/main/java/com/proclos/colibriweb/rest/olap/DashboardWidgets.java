package com.proclos.colibriweb.rest.olap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.ChartViewSetting.ChartViewType;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.rest.olap.dto.WidgetPayload;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.joc.IElement.ElementOperation;

/**
 * A dashboard's widgets for the API ({@code /api/olap/dashboards/{id}/widgets}): read as the widget properties show them,
 * and a partial change of one widget without replacing the dashboard (the XML import gives every View and widget a new
 * id). The rules are {@link DashboardRules}': where the editor adjusts quietly (a second table becomes bars), the API
 * refuses with the reason.
 */
final class DashboardWidgets {

	private DashboardWidgets() {
	}

	/** The dashboard's widgets, View by View (the dashboard's order), left to right within a View. */
	static List<WidgetPayload> list(Dashboard dashboard) {
		List<WidgetPayload> result = new ArrayList<>();
		if (dashboard.getViews() == null) {
			return result;
		}
		for (DashboardView view : dashboard.getViews()) {
			if (view.getCharts() == null) {
				continue;
			}
			view.getCharts().stream().sorted(Comparator.comparing(s -> s.getSortOrder() == null ? 0 : s.getSortOrder()))
					.forEach(s -> result.add(payload(s)));
		}
		return result;
	}

	/** The widget of this id on the dashboard, or null. */
	static ChartViewSetting find(Dashboard dashboard, Long widgetId) {
		if (dashboard.getViews() == null || widgetId == null) {
			return null;
		}
		for (DashboardView view : dashboard.getViews()) {
			if (view.getCharts() != null) {
				for (ChartViewSetting s : view.getCharts()) {
					if (widgetId.equals(s.getId())) {
						return s;
					}
				}
			}
		}
		return null;
	}

	static WidgetPayload payload(ChartViewSetting s) {
		WidgetPayload p = new WidgetPayload();
		p.id = s.getId();
		p.version = s.getVersion();
		if (s.getView() != null) {
			p.viewId = s.getView().getId();
			p.viewName = s.getView().getName();
		}
		p.sortOrder = s.getSortOrder();
		boolean table = ChartType.TABLE.getIndex().equals(s.getChartType());
		if (table) {
			p.widgetType = s.getChartViewType() != null ? s.getChartViewType().name() : ChartViewType.NORMAL.name();
			if (ChartViewType.SELECTION.equals(s.getChartViewType())) {
				p.selectionMode = s.getOlapSelectionMode();
				p.preselect = s.getPreSelectedOlapRows();
				p.aggregate = s.getAggregateMode() == null ? "" : s.getAggregateMode().name();
			}
			if (ChartViewType.PDF.equals(s.getChartViewType())) {
				p.pdfAttribute = s.getPdfFetcherAttribute();
				p.pdfNameAttribute = s.getPdfNameAttribute() == null ? "" : s.getPdfNameAttribute();
			}
		}
		p.title = s.getTitle();
		p.type = s.getChartType();
		p.label = s.getLabel();
		p.description = s.getDescription();
		p.noDataTitle = s.getNoDataTitle();
		p.noDataText = s.getNoDataText();
		p.orderSwitch = s.isOrderSwitch();
		p.bottomTitle = s.getBottomTitle();
		p.bottomDescription = s.getBottomDescription();
		p.active = s.getActive() == null || s.getActive();
		p.width = s.getWidth();
		p.height = s.getHeight();
		p.rowCount = s.getRowCount();
		p.columnCount = s.getColumnCount();
		p.minRows = s.getMinRows();
		p.rowLevel = s.getRowLevel();
		p.columnLevel = s.getColumnLevel();
		p.showLegend = s.getShowLegend();
		p.compression = s.getCompression();
		p.circularColumns = s.getKpiColumns();
		p.swapAxes = s.getSwapAxes();
		p.swapData = s.getSwapData();
		p.multiAxis = s.getMultiAxis();
		p.aggregateValues = s.getAggregateValues();
		p.fillArea = s.getFillAccumulatedLineArea();
		p.hideNegative = s.isHideNegative();
		if (table) {
			p.minWidthCol = s.getMinWidthCol();
			p.maxWidthCol = s.getMaxWidthCol();
			p.fontSize = s.getFontSize();
			p.sortable = s.getSortable();
			p.searchable = s.getSearchable();
			p.drillable = s.getDrillable();
			p.style = s.getStyleClass() == null ? "" : s.getStyleClass();
		}
		return p;
	}

	/**
	 * Applies the given fields (null: unchanged; "" clears a text) to a widget of a View ({@code s.getView()}). 400 for what
	 * {@link DashboardRules} forbid (a second table in a View, a SELECTION or PDF widget beside others or not a table), a
	 * selection or PDF setting on another widget type, an unknown type and values out of range; nothing is changed then.
	 */
	static void apply(ChartViewSetting s, WidgetPayload r) {
		ChartViewType widgetType = r.widgetType == null ? null : widgetType(r.widgetType);
		if (r.type != null && !r.type.equals(s.getChartType()) && (ChartType.ofIndex(r.type) == null || r.type < -1 || r.type > ChartType.RANKING.getIndex())) {
			throw OlapApiException.badRequest("type " + r.type + " is no widget type (-1..11)");
		}
		boolean single = DashboardRules.isSingle(widgetType);
		Integer type = r.type != null ? r.type : single ? ChartType.TABLE.getIndex() : s.getChartType();
		boolean table = ChartType.TABLE.getIndex().equals(type);
		ChartViewType targetWidget = !table ? ChartViewType.NORMAL : widgetType != null ? widgetType : s.getChartViewType();
		if (single && !table) {
			throw OlapApiException.badRequest("a " + widgetType + " widget is a table (type -1)");
		}
		if (widgetType != null && widgetType != ChartViewType.NORMAL && !table) {
			throw OlapApiException.badRequest("widgetType " + widgetType + " needs a table (type -1)");
		}
		if (table && !DashboardRules.isTable(s) && !DashboardRules.canBeTable(s)) {
			throw OlapApiException.badRequest("View " + s.getView().getId() + " has a table already: one table per View");
		}
		if (DashboardRules.isSingle(targetWidget) && !DashboardRules.isSingle(s.getChartViewType()) && !DashboardRules.canBeSingle(s)) {
			throw OlapApiException.badRequest("a " + targetWidget + " widget is its View's only widget; View " + s.getView().getId() + " has others");
		}
		boolean selection = ChartViewType.SELECTION.equals(targetWidget);
		if (!selection && (r.selectionMode != null || r.preselect != null || r.aggregate != null)) {
			throw OlapApiException.badRequest("selectionMode, preselect and aggregate are for SELECTION widgets");
		}
		if (!ChartViewType.PDF.equals(targetWidget) && (r.pdfAttribute != null || r.pdfNameAttribute != null)) {
			throw OlapApiException.badRequest("pdfAttribute and pdfNameAttribute are for PDF widgets");
		}
		requireRange("selectionMode", r.selectionMode, 0, 2);
		requireRange("preselect", r.preselect, 0, 99);
		ElementOperation aggregate = r.aggregate == null || r.aggregate.isEmpty() ? null : aggregate(r.aggregate);
		requireRange("width", r.width, 0, 100000);
		requireRange("height", r.height, 0, 100000);
		requireRange("rowCount", r.rowCount, 0, 9999);
		requireRange("columnCount", r.columnCount, 0, 999);
		requireRange("minRows", r.minRows, 0, 9999);
		requireRange("rowLevel", r.rowLevel, 0, 99);
		requireRange("columnLevel", r.columnLevel, 0, 99);
		requireRange("showLegend", r.showLegend, 0, 99);
		requireRange("compression", r.compression, 0, 100);
		requireRange("circularColumns", r.circularColumns, 0, 99);
		requireRange("minWidthCol", r.minWidthCol, 0, 10000);
		requireRange("maxWidthCol", r.maxWidthCol, 0, 10000);
		requireRange("fontSize", r.fontSize, 1, 200);
		if (r.style != null && !r.style.isEmpty() && !"powerbi".equals(r.style)) {
			throw OlapApiException.badRequest("style: \"\" or \"powerbi\"");
		}

		boolean typeChanged = !java.util.Objects.equals(type, s.getChartType()) || targetWidget != s.getChartViewType();
		s.setChartType(type);
		s.setChartViewType(targetWidget);
		if (selection && s.getOlapSelectionMode() == null) {
			s.setOlapSelectionMode(1); // as a widget read from XML without one
		}
		if (typeChanged) {
			DashboardRules.widgetTypeChanged(s);
		}
		if (r.selectionMode != null) {
			s.setOlapSelectionMode(r.selectionMode);
		}
		if (r.preselect != null) {
			s.setPreSelectedOlapRows(r.preselect);
		}
		if (r.aggregate != null) {
			s.setAggregateMode(aggregate);
		}
		if (r.pdfAttribute != null) {
			s.setPdfFetcherAttribute(r.pdfAttribute.isEmpty() ? null : r.pdfAttribute);
		}
		if (r.pdfNameAttribute != null) {
			s.setPdfNameAttribute(r.pdfNameAttribute.isEmpty() ? null : r.pdfNameAttribute);
		}
		if (r.title != null) {
			s.setTitle(r.title.isEmpty() ? null : r.title);
		}
		if (r.label != null) {
			s.setLabel(r.label.isEmpty() ? null : r.label);
		}
		if (r.description != null) {
			s.setDescription(r.description.isEmpty() ? null : r.description);
		}
		if (r.noDataTitle != null) {
			s.setNoDataTitle(r.noDataTitle);
		}
		if (r.noDataText != null) {
			s.setNoDataText(r.noDataText);
		}
		if (r.orderSwitch != null) {
			s.setOrderSwitch(r.orderSwitch);
		}
		if (r.bottomTitle != null) {
			s.setBottomTitle(r.bottomTitle);
		}
		if (r.bottomDescription != null) {
			s.setBottomDescription(r.bottomDescription);
		}
		if (r.active != null) {
			s.setActive(r.active);
		}
		if (r.width != null) {
			s.setWidth(r.width);
		}
		if (r.height != null) {
			s.setHeight(r.height);
		}
		if (r.rowCount != null) {
			s.setRowCount(r.rowCount);
		}
		if (r.columnCount != null) {
			s.setColumnCount(r.columnCount);
		}
		if (r.minRows != null) {
			s.setMinRows(r.minRows);
		}
		if (r.rowLevel != null) {
			s.setRowLevel(r.rowLevel);
		}
		if (r.columnLevel != null) {
			s.setColumnLevel(r.columnLevel);
		}
		if (r.showLegend != null) {
			s.setShowLegend(r.showLegend);
		}
		if (r.compression != null) {
			s.setCompression(r.compression);
		}
		if (r.circularColumns != null) {
			s.setCircularColumns(r.circularColumns);
		}
		if (r.swapAxes != null) {
			s.setSwapAxes(r.swapAxes);
		}
		if (r.swapData != null) {
			s.setSwapData(r.swapData);
		}
		if (r.multiAxis != null) {
			s.setMultiAxis(r.multiAxis);
		}
		if (r.aggregateValues != null) {
			s.setAggregateValues(r.aggregateValues);
		}
		if (r.fillArea != null) {
			s.setFillAccumulatedLineArea(r.fillArea);
		}
		if (r.hideNegative != null) {
			s.setHideNegative(r.hideNegative);
		}
		if (r.minWidthCol != null) {
			s.setMinWidthCol(r.minWidthCol);
		}
		if (r.maxWidthCol != null) {
			s.setMaxWidthCol(r.maxWidthCol);
		}
		if (r.fontSize != null) {
			s.setFontSize(r.fontSize);
		}
		if (r.sortable != null) {
			s.setSortable(r.sortable);
		}
		if (r.searchable != null) {
			s.setSearchable(r.searchable);
		}
		if (r.drillable != null) {
			s.setDrillable(r.drillable);
		}
		if (r.style != null) {
			s.setStyleClass(r.style);
		}
		s.setChart(null); // built again from the new properties
	}

	private static ChartViewType widgetType(String name) {
		try {
			return ChartViewType.valueOf(name.trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			throw OlapApiException.badRequest("widgetType: NORMAL, SELECTION or PDF, not " + name);
		}
	}

	private static ElementOperation aggregate(String name) {
		String n = name.trim().toUpperCase();
		if (!List.of("SUM", "AVG", "STD", "MAX", "MIN").contains(n)) {
			throw OlapApiException.badRequest("aggregate: SUM, AVG, STD, MAX, MIN or \"\", not " + name);
		}
		return ElementOperation.valueOf(n);
	}

	private static void requireRange(String field, Integer value, int min, int max) {
		if (value != null && (value < min || value > max)) {
			throw OlapApiException.badRequest(field + " must be " + min + ".." + max);
		}
	}
}
