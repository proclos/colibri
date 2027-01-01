package com.proclos.colibriweb.rest.olap.dto;

import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;

/** A dashboard's structure and the requests that change it ({@code /api/olap/dashboards}, plan dashboard-mcp.md §4). */
public final class DashboardPayloads {

	private DashboardPayloads() {
	}

	@Schema(name = "OlapDashboard", description = "A dashboard: its settings, the View of its filter bar, and its Views in order with their widgets. "
			+ "SELECTION widgets stand in a column of their own, in the dashboard's order; each one's selection filters every other widget and the SELECTION widgets after it, never one before it.")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public static class DashboardPayload {
		@Schema(readOnly = true)
		public Long id;
		@Schema(description = "Raised by every change of the dashboard, its Views or widgets (here, in KJUB, by another call). Give it back on a change: "
				+ "409 when it changed meanwhile.")
		public Integer version;
		public String name;
		public String description;
		public List<String> tags;
		@Schema(description = "Required to create; cannot be changed.")
		public Long projectId;
		@Schema(description = "The OLAP connection; required to create; cannot be changed.")
		public Long connectionId;
		@Schema(description = "The number format, e.g. #,##0.00.")
		public String numberFormat;
		@Schema(description = "The language of the dashboard's texts, e.g. de; \"\" = the installation's default.")
		public String language;
		@Schema(description = "The place in the dashboard list.")
		public Integer sortOrder;
		public Boolean active;
		@Schema(description = "Who the dashboard is for in the portal; set in KJUB.", readOnly = true)
		public String audience;
		@Schema(description = "The portal page showing it (NONE when none); set in KJUB.", readOnly = true)
		public String portalPage;
		@Schema(description = "Viewer groups; set with /api/olap/dashboards/{id}/access.", readOnly = true)
		public List<String> viewerGroups;
		@Schema(description = "The group resolver; set with /api/olap/dashboards/{id}/access.", readOnly = true)
		public String groupResolver;
		@Schema(description = "The View of the filter bar (the common filters): its layout's filters, changed with PUT /api/olap/views/{id}.", readOnly = true)
		public Long filterViewId;
		@Schema(description = "The Views, top to bottom.", readOnly = true)
		public List<DashboardViewEntry> views;
	}

	@Schema(name = "OlapDashboardView", description = "A View of a dashboard: a copy of a View with its own layout (GET and PUT /api/olap/views/{id}) "
			+ "and its widgets, left to right.")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public static class DashboardViewEntry {
		public Long id;
		@Schema(description = "The View's version, for PUT /api/olap/views/{id}.")
		public Integer version;
		@Schema(description = "Named after its place: D<dashboard id>C<position>.")
		public String name;
		public String cube;
		public Integer sortOrder;
		@Schema(description = "The layout in short: the row and column dimensions.")
		public String rows;
		public String columns;
		@Schema(description = "Its own dynamic elements (·name in its layout).")
		public Integer dynamicElements;
		public List<WidgetPayload> widgets;
		@Schema(description = "On an answer to a change: the dashboard's version after it.")
		public Integer dashboardVersion;
	}

	@Schema(name = "OlapDashboardViewAdd", description = "A View added to a dashboard: a copy of a saved View (viewId) or a new one from cube and "
			+ "layout, with one widget (a table unless widget says otherwise).")
	public static class AddViewRequest {
		@Schema(description = "The dashboard's version read: 409 when it changed meanwhile.")
		public Integer version;
		@Schema(description = "A View of the dashboard's connection to copy (layout, settings, its own dynamic elements).")
		public Long viewId;
		@Schema(description = "Without viewId: the cube.")
		public String cube;
		@Schema(description = "Without viewId: the layout, as GET /api/olap/views/{id} shows it.")
		public ViewLayout layout;
		@Schema(description = "The place among the dashboard's Views, 0 = top; default: at the bottom.")
		public Integer position;
		@Schema(description = "The first widget's properties (type, title, …); default: a table.")
		public WidgetPayload widget;
	}

	@Schema(name = "OlapDashboardOrder", description = "The order of a dashboard's Views and of the widgets in them. The order is the wiring: a "
			+ "SELECTION widget filters the SELECTION widgets after it, never one before it (and every other widget).")
	public static class OrderRequest {
		@Schema(description = "The dashboard's version read: 409 when it changed meanwhile.")
		public Integer version;
		@Schema(description = "Every View id of the dashboard (not the filter View), top to bottom; omitted: unchanged.")
		public List<Long> views;
		@Schema(description = "Per View id the ids of all its widgets, left to right; Views left out keep their order.")
		public Map<Long, List<Long>> widgets;
	}

	@Schema(name = "OlapDashboardCopy", description = "A copy of a dashboard, with its Views, widgets and their dynamic elements.")
	public static class CopyRequest {
		@Schema(description = "The copy's name (unique in the connection).")
		public String name;
		@Schema(description = "true: the copy keeps the viewer groups, group resolver and portal page; default false: the copy is "
				+ "seen by nobody but the project's users, not in the portal (a copy to work on).")
		public Boolean keepAccess;
	}
}
