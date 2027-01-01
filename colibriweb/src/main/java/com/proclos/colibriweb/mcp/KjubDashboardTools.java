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

package com.proclos.colibriweb.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.DashboardData;
import com.proclos.colibriweb.rest.olap.DashboardEdits;
import com.proclos.colibriweb.rest.olap.DashboardResource;
import com.proclos.colibriweb.rest.olap.OlapDtoMapper;
import com.proclos.colibriweb.rest.olap.ViewReads;
import com.proclos.colibriweb.rest.olap.ViewResource;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.AddViewRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.CopyRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardPayload;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardViewEntry;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.OrderRequest;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewPayload;
import com.proclos.colibriweb.rest.olap.dto.WidgetPayload;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.etl.core.util.Errors;

import io.quarkiverse.mcp.server.McpServer;
import io.quarkiverse.mcp.server.Prompt;
import io.quarkiverse.mcp.server.PromptArg;
import io.quarkiverse.mcp.server.PromptMessage;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

/**
 * Dashboards on the KJUB server: read, build and change them as the dashboard editor does, through the OLAP API
 * ({@link DashboardResource}), each change undoable with {@code undo_change} (plan dashboard-mcp.md §5). Decided
 * 2026-12-23: writing needs {@code manage}; live dashboards are changed in place, with undo; widgets and Views are removed
 * inside a dashboard, whole dashboards only in KJUB; sharing and the portal settings only in KJUB.
 * <p>
 * Every tool takes the dashboard's version (get_dashboard, or the last change's answer) and answers the new one: one number
 * for the whole dashboard. For undo a dashboard with its Views and widgets is one object: its changes go back newest first.
 */
@McpServer(KjubMcpTools.SERVER)
public class KjubDashboardTools {

	private static final Logger log = LogManager.getLogger(KjubDashboardTools.class);
	private static final ObjectMapper JSON = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
	private static final ObjectMapper COMPACT = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

	static final String RULE = "SELECTION widgets stand in a column of their own, in the dashboard's order; each one's selection filters "
			+ "every other widget and the SELECTION widgets after it, never one before it.";

	static final String WIDGET_HELP = "The widget's properties as a JSON object (or the same JSON as a string), as get_dashboard shows them: "
			+ "type (-1 table, 0 bars, 1 bars acc, 2 lines, 3 lines acc, 6 pie, 7 ring, 8 polar area, 9 kpi, 10 event list, 11 ranking), "
			+ "widgetType (tables: NORMAL, SELECTION: its selected rows filter the other widgets, PDF), selectionMode (0 none, 1 single, "
			+ "2 multiple), preselect, aggregate, title, label, description, noDataTitle, noDataText, orderSwitch, bottomTitle, bottomDescription, "
			+ "active, width, height, rowCount, columnCount, minRows, rowLevel, columnLevel, showLegend, compression, circularColumns, swapAxes, "
			+ "swapData, multiAxis, aggregateValues, fillArea, hideNegative, minWidthCol, maxWidthCol, fontSize, sortable, searchable, "
			+ "drillable, style. Left out: unchanged; \"\" clears a text. One table per View; a SELECTION or PDF widget is a table and "
			+ "alone in its View.";

	@Inject
	McpSupport support;
	@Inject
	DashboardResource dashboards;
	@Inject
	DashboardEdits edits;
	@Inject
	ViewReads viewReads;
	@Inject
	ViewResource views;

	// --- reading -----------------------------------------------------------

	@Tool(name = "get_dashboard", description = "Shows a dashboard the way to change it: its settings and version, who sees it (set in KJUB), "
			+ "the filter bar, and its Views top to bottom with their widgets left to right, each widget's properties as save_widget takes "
			+ "them. " + RULE + " get_view shows a View's layout, "
			+ "check_dashboard what the widgets show.", annotations = @Tool.Annotations(title = "Show a dashboard", readOnlyHint = true,
					destructiveHint = false, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String getDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id (list_dashboards)") String dashboard) {
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		return describe(c, d, ToolSupport.call(() -> dashboards.getDashboard(d.getId())));
	}

	@Tool(name = "check_dashboard", description = "Computes every widget of a dashboard as the dashboard does for you (the filter bar's "
			+ "defaults, your restrictions) and answers what each shows: a chart's labels and values, a table's first rows, the no-data "
			+ "case, and the warnings (a widget readers don't see because of minRows, two selection widgets on one dimension). Without "
			+ "selection it is computed before any click: a selection widget's preselection is named, not applied; with selection as "
			+ "after clicking those rows.", annotations = @Tool.Annotations(
					title = "Check what a dashboard shows", readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false))
	// no transaction, as run_view: the View loader reads the dimensions on worker threads, which a transaction of this thread refuses
	public String checkDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "Rows or labels shown per widget (default 8, at most 50)", required = false) Integer rows,
			@ToolArg(description = "Clicks on selection widgets: 'Dimension=element' (element names, not labels), several elements "
					+ "with '|', several dimensions with ';', e.g. 'Product=Heat pump'", required = false) String selection) {
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		int shown = rows == null || rows <= 0 ? 8 : Math.min(rows, 50);
		DashboardData.Result result = ToolSupport.call(() -> viewReads.dashboard(new ViewReads.Caller(OlapReadRegistry.Source.MCP, support.kjubUser()), d,
				parseSelection(selection), shown));
		return describe(result);
	}

	/** 'Dim=a|b; Dim2=c' as dimension -> element names. */
	static Map<String, List<String>> parseSelection(String selection) {
		Map<String, List<String>> result = new LinkedHashMap<>();
		if (selection == null || selection.isBlank()) {
			return result;
		}
		for (String part : selection.split(";")) {
			if (part.isBlank()) {
				continue;
			}
			int eq = part.indexOf('=');
			if (eq <= 0) {
				throw new ToolCallException("selection: '" + part.trim() + "' is not 'Dimension=element'");
			}
			List<String> names = new ArrayList<>();
			for (String n : part.substring(eq + 1).split("\\|")) {
				if (!n.isBlank()) {
					names.add(n.trim());
				}
			}
			result.put(part.substring(0, eq).trim(), names);
		}
		return result;
	}

	/** The computed dashboard in a few lines per widget. */
	static String describe(DashboardData.Result r) {
		StringBuilder out = new StringBuilder("Dashboard " + r.name() + " (id " + r.id() + ", version " + r.version() + ")");
		if (!r.filterBar().isEmpty()) {
			out.append("\nFilter bar: ").append(r.filterBar().entrySet().stream().map(e -> e.getKey() + " = " + e.getValue()).reduce((a, b) -> a + ", " + b).orElse(""));
		}
		if (!r.selections().isEmpty()) {
			out.append("\nSelected: ").append(r.selections().entrySet().stream().map(e -> e.getKey() + " = " + String.join(" | ", e.getValue()))
					.reduce((a, b) -> a + ", " + b).orElse(""));
		}
		Long view = null;
		int position = 0;
		for (DashboardData.Widget w : r.widgets()) {
			if (!w.viewId().equals(view)) {
				view = w.viewId();
				out.append("\n\n## ").append(++position).append(". View id ").append(view);
			}
			out.append("\n- widget id ").append(w.widgetId()).append(": ").append(w.type()).append(w.title() == null ? "" : " \"" + w.title() + "\"");
			if (!w.active()) {
				out.append(" (inactive: not shown)");
				continue;
			}
			if (w.selectsOn() != null) {
				out.append(" — selects on ").append(w.selectsOn()).append(", filters the other widgets and the selection widgets after it")
						.append(w.preselects() != null ? "; preselects its first " + w.preselects() + " row(s) when opened" : "");
			}
			if (w.error() != null) {
				out.append("\n  ").append(w.error());
			} else if (w.noData()) {
				out.append("\n  no data: shows ").append(w.noDataTitle() != null ? "\"" + w.noDataTitle() + "\"" : "the theme's no-data text");
			} else if (w.rows() != null) {
				out.append("\n  ").append(w.rowCount()).append(" rows");
				for (DashboardData.TableRow row : w.rows()) {
					List<String> parts = new ArrayList<>(row.labels());
					parts.addAll(row.values().subList(0, Math.min(6, row.values().size())));
					out.append("\n  | ").append(String.join(" | ", parts));
				}
			} else if (w.items() != null) {
				w.items().forEach(i -> out.append("\n  ").append(i.name()).append(i.value() == null ? "" : ": " + i.value()));
			} else if (w.charts() != null) {
				for (DashboardData.ChartData chart : w.charts()) {
					out.append("\n  labels (").append(chart.labelCount()).append("): ").append(String.join(", ", chart.labels()))
							.append(chart.labelCount() > chart.labels().size() ? ", …" : "");
					if (chart.seriesCount() > chart.series().size()) {
						out.append("\n  series: the first ").append(chart.series().size()).append(" of ").append(chart.seriesCount());
					}
					for (DashboardData.Series set : chart.series()) {
						out.append("\n  ").append(set.label() == null ? "values" : set.label()).append(": ")
								.append(set.values().stream().map(v -> v == null ? "" : number(v)).reduce((a, b) -> a + ", " + b).orElse(""));
					}
				}
			}
		}
		if (position == 0) {
			out.append("\n\nNo Views yet: add_dashboard_view adds one.");
		}
		if (!r.warnings().isEmpty()) {
			out.append("\n\nWarnings:\n- ").append(String.join("\n- ", r.warnings()));
		}
		return out.toString();
	}

	private static String number(double v) {
		return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.2f", v);
	}

	// --- the dashboard -----------------------------------------------------

	@Tool(name = "save_dashboard", description = "Creates a dashboard (connection, name; description, tags, number format, language) or, "
			+ "with dashboard and the version read, changes those settings. A new one is empty: add_dashboard_view adds Views. Who sees it "
			+ "follows the project's settings; sharing and the portal are set in KJUB. undo_change takes it back (a creation: deleted). "
			+ "Only when the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Save a dashboard",
					readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String saveDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard to change: its name or id; left out: a new one", required = false) String dashboard,
			@ToolArg(description = "With dashboard: its version (get_dashboard or the last change's answer)", required = false) Integer version,
			@ToolArg(description = "The name (new, or renamed)", required = false) String name,
			@ToolArg(description = "What the dashboard shows, for people and models; \"\" removes it", required = false) String description,
			@ToolArg(description = "Tags", required = false) List<String> tags,
			@ToolArg(name = "number_format", description = "Number format, e.g. #,##0.00", required = false) String numberFormat,
			@ToolArg(description = "The language of its texts, e.g. de; \"\" = the default", required = false) String language,
			@ToolArg(description = "false hides it, true shows it again", required = false) Boolean active) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		DashboardPayload p = new DashboardPayload();
		p.name = name;
		p.description = description;
		p.tags = tags;
		p.numberFormat = numberFormat;
		p.language = language;
		p.active = active;
		if (dashboard == null || dashboard.isBlank()) {
			if (name == null || name.isBlank()) {
				throw new ToolCallException("A new dashboard needs a name (or give dashboard to change one).");
			}
			p.projectId = c.getProject().getId();
			p.connectionId = c.getId();
			DashboardPayload saved = (DashboardPayload) ToolSupport.call(() -> dashboards.createDashboard(p)).getEntity();
			log.info("MCP: " + user.getUsername() + " created dashboard " + saved.id + " " + saved.name + " through an AI client");
			return "Created dashboard " + saved.name + " (id " + saved.id + ", version " + saved.version + ") in " + McpSupport.qualifiedName(c)
					+ ". add_dashboard_view adds its Views." + KjubViewTools.undoHint();
		}
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		p.version = version;
		DashboardPayload saved = ToolSupport.call(() -> dashboards.changeDashboard(d.getId(), null, p));
		log.info("MCP: " + user.getUsername() + " changed dashboard " + saved.id + " " + saved.name + " through an AI client");
		return "Changed dashboard " + saved.name + " (id " + saved.id + "), now version " + saved.version + "." + KjubViewTools.undoHint();
	}

	@Tool(name = "copy_dashboard", description = "Copies a dashboard with its Views, widgets and their dynamic elements under a new name, to "
			+ "try changes on the copy first. The copy is seen by the project's users only (no viewer groups, not in the portal) unless "
			+ "keep_access. undo_change deletes it. Only when the user asked for it. Needs the role viewmanager or viewadmin.",
			annotations = @Tool.Annotations(title = "Copy a dashboard", readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String copyDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard to copy: its name or id") String dashboard,
			@ToolArg(description = "The copy's name") String name,
			@ToolArg(name = "keep_access", description = "true: the copy keeps the viewer groups, group resolver and portal page", required = false) Boolean keepAccess) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		CopyRequest r = new CopyRequest();
		r.name = name;
		r.keepAccess = keepAccess;
		DashboardPayload copy = (DashboardPayload) ToolSupport.call(() -> dashboards.copyDashboard(d.getId(), r)).getEntity();
		log.info("MCP: " + user.getUsername() + " copied dashboard " + d.getId() + " to " + copy.id + " " + copy.name + " through an AI client");
		return "Copied dashboard " + d.getName() + " to " + copy.name + " (id " + copy.id + ", version " + copy.version + ")"
				+ (Boolean.TRUE.equals(keepAccess) ? ", with its access." : ", seen by the project's users only.") + KjubViewTools.undoHint();
	}

	// --- Views and widgets -------------------------------------------------

	@Tool(name = "add_dashboard_view", description = "Adds a View to a dashboard with one widget: a copy of a saved View (view: its layout, "
			+ "settings and own dynamic elements) or a new one from cube and layout. position: its place (0 = top, default the bottom); "
			+ "among SELECTION widgets, one filters those after it. widget: the first widget's properties (default a table). "
			+ "undo_change takes it back. Only when the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(
					title = "Add a View to a dashboard", readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String addDashboardView(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "The dashboard's version (get_dashboard or the last change's answer)") Integer version,
			@ToolArg(description = "A saved View to copy: its name or id (list_views)", required = false) String view,
			@ToolArg(description = "Without view: the cube", required = false) String cube,
			@ToolArg(description = "Without view: " + KjubViewTools.LAYOUT_HELP, required = false) Object layout,
			@ToolArg(description = "Its place among the Views, 0 = top; default: the bottom", required = false) Integer position,
			@ToolArg(description = "The first widget: " + WIDGET_HELP, required = false) Object widget) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		AddViewRequest r = new AddViewRequest();
		r.version = version;
		r.position = position;
		if (view != null && !view.isBlank()) {
			if (cube != null || !KjubViewTools.blank(layout)) {
				throw new ToolCallException("Give view (a saved View to copy) or cube and layout, not both.");
			}
			View source = viewTools().view(c, view);
			r.viewId = source.getId();
		} else {
			if (cube == null || cube.isBlank() || KjubViewTools.blank(layout)) {
				throw new ToolCallException("Give view (a saved View to copy) or cube and layout.");
			}
			r.cube = cube;
			r.layout = KjubViewTools.layout(layout);
		}
		r.widget = widget == null ? null : widget(widget);
		DashboardViewEntry added = (DashboardViewEntry) ToolSupport.call(() -> dashboards.addView(d.getId(), null, r)).getEntity();
		log.info("MCP: " + user.getUsername() + " added View " + added.id + " to dashboard " + d.getId() + " through an AI client");
		return "Added View " + added.id + " (cube " + added.cube + ", place " + (added.sortOrder + 1) + ") with widget "
				+ added.widgets.get(0).id + " (" + typeName(added.widgets.get(0).type, added.widgets.get(0).widgetType) + ") to dashboard " + d.getName()
				+ ", now version " + added.dashboardVersion + "." + KjubViewTools.undoHint();
	}

	@Tool(name = "save_widget", description = "Adds a widget to a dashboard View (view) or changes one (widget): " + WIDGET_HELP
			+ " undo_change takes it back. Only when the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(
					title = "Save a dashboard widget", readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String saveWidget(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "The dashboard's version (get_dashboard or the last change's answer)") Integer version,
			@ToolArg(description = "The widget to change: its id (get_dashboard)", required = false) Long widget,
			@ToolArg(description = "Without widget: the dashboard View to add one to: its id", required = false) Long view,
			@ToolArg(description = WIDGET_HELP) Object properties) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		WidgetPayload p = widget(properties);
		if ((widget == null) == (view == null)) {
			throw new ToolCallException("Give widget (to change one) or view (to add one to that dashboard View).");
		}
		if (widget != null) {
			ChartViewSetting s = support.em().find(ChartViewSetting.class, widget);
			if (s == null || s.getView() == null || s.getView().getDashboard() == null || !s.getView().getDashboard().getId().equals(d.getId())) {
				throw new ToolCallException("No widget " + widget + " in dashboard " + d.getName() + ": get_dashboard lists them.");
			}
			WidgetPayload saved = ToolSupport.call(() -> dashboards.changeWidget(d.getId(), widget, null, p));
			log.info("MCP: " + user.getUsername() + " changed widget " + widget + " of dashboard " + d.getId() + " through an AI client");
			return "Changed widget " + widget + " (" + typeName(saved.type, saved.widgetType) + "), dashboard " + d.getName() + " now version "
					+ saved.dashboardVersion + ". check_dashboard shows it." + KjubViewTools.undoHint();
		}
		p.dashboardVersion = version;
		WidgetPayload saved = (WidgetPayload) ToolSupport.call(() -> dashboards.addWidget(d.getId(), view, null, p)).getEntity();
		log.info("MCP: " + user.getUsername() + " added widget " + saved.id + " to dashboard " + d.getId() + " through an AI client");
		return "Added widget " + saved.id + " (" + typeName(saved.type, saved.widgetType) + ") to View " + view + ", dashboard " + d.getName()
				+ " now version " + saved.dashboardVersion + "." + KjubViewTools.undoHint();
	}

	@Tool(name = "arrange_dashboard", description = "Orders a dashboard's Views (views: every View id, top to bottom) and the widgets within "
			+ "a View (widgets: View id -> all its widget ids, left to right). " + RULE + " The answer says what now filters what. undo_change takes it back. Only when the user asked for it. Needs "
			+ "the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Arrange a dashboard", readOnlyHint = false,
					destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String arrangeDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "The dashboard's version (get_dashboard or the last change's answer)") Integer version,
			@ToolArg(description = "Every View id, top to bottom", required = false) List<Long> views,
			@ToolArg(description = "View id -> all its widget ids, left to right", required = false) Map<String, List<Long>> widgets) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		OrderRequest r = new OrderRequest();
		r.version = version;
		r.views = views;
		if (widgets != null) {
			r.widgets = new LinkedHashMap<>();
			for (Map.Entry<String, List<Long>> e : widgets.entrySet()) {
				try {
					r.widgets.put(Long.valueOf(e.getKey().trim()), e.getValue());
				} catch (NumberFormatException x) {
					throw new ToolCallException("widgets: the keys are View ids, not " + e.getKey());
				}
			}
		}
		DashboardPayload saved = ToolSupport.call(() -> dashboards.orderDashboard(d.getId(), null, r));
		log.info("MCP: " + user.getUsername() + " arranged dashboard " + d.getId() + " through an AI client");
		return "Arranged dashboard " + saved.name + ", now version " + saved.version + ".\n" + wiring(saved) + KjubViewTools.undoHint();
	}

	@Tool(name = "remove_from_dashboard", description = "Removes a widget (widget) or a whole View with its widgets and own dynamic elements "
			+ "(view) from a dashboard; a View goes too with its last widget. The last selection widget stays while others depend on it. "
			+ "Not whole dashboards (in KJUB only). undo_change puts it back. Only when the user asked for it. Needs the role "
			+ "viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Remove from a dashboard", readOnlyHint = false,
					destructiveHint = true, idempotentHint = false, openWorldHint = false))
	@Transactional
	public String removeFromDashboard(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "The dashboard's version (get_dashboard or the last change's answer)") Integer version,
			@ToolArg(description = "The widget to remove: its id", required = false) Long widget,
			@ToolArg(description = "The View to remove: its id", required = false) Long view) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		if ((widget == null) == (view == null)) {
			throw new ToolCallException("Give widget or view.");
		}
		List<DashboardView> ordered = DashboardEdits.chartViews(d);
		String what;
		DashboardPayload saved;
		DashboardView v;
		if (widget != null) {
			ChartViewSetting s = ordered.stream().flatMap(x -> x.getCharts().stream()).filter(x -> x.getId().equals(widget)).findFirst()
					.orElseThrow(() -> new ToolCallException("No widget " + widget + " in dashboard " + d.getName() + ": get_dashboard lists them."));
			v = s.getView();
			what = v.getCharts().size() <= 1 ? "widget " + widget + " and its View " + v.getId() + " (its last widget)" : "widget " + widget;
			saved = ToolSupport.call(() -> dashboards.removeWidget(d.getId(), widget, version, null));
		} else {
			v = ordered.stream().filter(x -> x.getId().equals(view)).findFirst()
					.orElseThrow(() -> new ToolCallException("No View " + view + " in dashboard " + d.getName() + ": get_dashboard lists them."));
			what = "View " + view + " with its " + v.getCharts().size() + " widget(s)";
			saved = ToolSupport.call(() -> dashboards.removeView(d.getId(), view, version, null));
		}
		log.info("MCP: " + user.getUsername() + " removed " + what + " from dashboard " + d.getId() + " through an AI client");
		return "Removed " + what + " from dashboard " + saved.name + ", now version " + saved.version + "." + KjubViewTools.undoHint();
	}

	@Tool(name = "set_dashboard_filters", description = "Sets a dashboard's filter bar (its common filters): layout with the dimensions as "
			+ "filters, each with the element shown first (\"active\": true). " + KjubViewTools.LAYOUT_HELP + " undo_change takes it back. "
			+ "Only when the user asked for it. Needs the role viewmanager or viewadmin.", annotations = @Tool.Annotations(title = "Set a dashboard's filters",
					readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false))
	@Transactional
	public String setDashboardFilters(@ToolArg(description = "The connection (project/connection)") String connection,
			@ToolArg(description = "The dashboard's name or id") String dashboard,
			@ToolArg(description = "The dashboard's version (get_dashboard or the last change's answer)") Integer version,
			@ToolArg(description = "The filter bar's layout (filters, unused)") Object layout) {
		ColibriUser user = support.kjubWriter();
		Connection c = support.connection(connection);
		Dashboard d = dashboard(c, dashboard);
		requireVersion(d, version);
		DashboardView filter = d.getFilterView().orElseThrow(() -> new ToolCallException("Dashboard " + d.getName() + " has no filter bar View"));
		ViewPayload p = new ViewPayload();
		p.layout = KjubViewTools.layout(layout);
		p.version = filter.getVersion();
		ToolSupport.call(() -> views.update(filter.getId(), null, p));
		support.em().flush();
		log.info("MCP: " + user.getUsername() + " set the filters of dashboard " + d.getId() + " through an AI client");
		return "Set the filter bar of dashboard " + d.getName() + ": " + KjubViewTools.shortLayout(OlapDtoMapper.view(filter).layout) + "; now version "
				+ d.getVersion() + "." + KjubViewTools.undoHint();
	}

	// --- helpers -----------------------------------------------------------

	private static void requireVersion(Dashboard d, Integer version) {
		if (version == null) {
			throw new ToolCallException("Give the dashboard's version (get_dashboard shows it; dashboard " + d.getName() + " is at version " + d.getVersion() + ").");
		}
		if (!version.equals(d.getVersion())) {
			throw new ToolCallException("Dashboard " + d.getName() + " was changed since (version " + d.getVersion() + ", you gave " + version
					+ "): get_dashboard shows it as it is now.");
		}
	}

	/** A dashboard of the connection the caller may open, by id or name. */
	Dashboard dashboard(Connection c, String ref) {
		if (ref == null || ref.isBlank()) {
			throw new ToolCallException("Give the dashboard (its name or id; list_dashboards lists them).");
		}
		return ToolSupport.find(() -> support.lookup().dashboard(c, ref), "list_dashboards lists them.");
	}

	private String describe(Connection c, Dashboard d, DashboardPayload p) {
		StringBuilder out = new StringBuilder("# Dashboard " + p.name + " (id " + p.id + ", version " + p.version + ") in " + McpSupport.qualifiedName(c));
		if (Boolean.FALSE.equals(p.active)) {
			out.append(" — inactive");
		}
		if (p.description != null) {
			out.append('\n').append(p.description.trim());
		}
		out.append("\nTags: ").append(p.tags == null || p.tags.isEmpty() ? "(none)" : String.join(", ", p.tags)).append(" · number format ")
				.append(p.numberFormat).append(" · language ").append(p.language);
		out.append("\nWho sees it (set in KJUB): ").append(p.viewerGroups.isEmpty() ? "the project's users" : "groups " + String.join(", ", p.viewerGroups))
				.append(p.groupResolver == null || p.groupResolver.isBlank() ? "" : "; group resolver " + p.groupResolver)
				.append(p.portalPage == null || "NONE".equals(p.portalPage) ? "" : "; portal page " + p.portalPage)
				.append(p.audience == null || "NONE".equals(p.audience) ? "" : "; audience " + p.audience);
		d.getFilterView().ifPresent(f -> out.append("\nFilter bar (View id ").append(f.getId()).append("; set_dashboard_filters): ")
				.append(blankTo(KjubViewTools.shortLayout(OlapDtoMapper.view(f).layout), "(none)")));
		if (p.views.isEmpty()) {
			out.append("\n\nNo Views yet: add_dashboard_view adds one.");
			return out.toString();
		}
		out.append("\n\nViews, top to bottom:");
		int i = 0;
		for (DashboardViewEntry v : p.views) {
			i++;
			View view = support.em().find(View.class, v.id);
			out.append("\n\n## ").append(i).append(". View id ").append(v.id).append(" (cube ").append(v.cube).append(", version ").append(v.version)
					.append("): ").append(blankTo(KjubViewTools.shortLayout(OlapDtoMapper.view(view).layout), "no layout"));
			if (v.dynamicElements != null && v.dynamicElements > 0) {
				out.append("; ").append(v.dynamicElements).append(" own dynamic element(s) (get_view)");
			}
			for (WidgetPayload w : v.widgets) {
				out.append("\n- widget id ").append(w.id).append(": ").append(typeName(w.type, w.widgetType));
				out.append("\n  ").append(compact(w));
			}
		}
		out.append("\n\n").append(wiring(p));
		return out.toString();
	}

	/** What filters what: each selection widget filters every other widget and the selection widgets after it. */
	private String wiring(DashboardPayload p) {
		List<String> selections = new ArrayList<>();
		List<String> on = new ArrayList<>();
		int others = 0;
		for (DashboardViewEntry v : p.views) {
			for (WidgetPayload w : v.widgets) {
				if ("SELECTION".equals(w.widgetType)) {
					ViewLayout layout = OlapDtoMapper.view(support.em().find(View.class, v.id)).layout;
					selections.add(String.valueOf(w.id));
					on.add(layout != null && layout.rows != null && !layout.rows.isEmpty() ? layout.rows.get(0).dimension : "its rows");
				} else {
					others++;
				}
			}
		}
		if (selections.isEmpty()) {
			return "No selection widget: the widgets are filtered by the filter bar only.";
		}
		List<String> lines = new ArrayList<>();
		for (int i = 0; i < selections.size(); i++) {
			List<String> after = selections.subList(i + 1, selections.size());
			lines.add("Selection widget " + selections.get(i) + " selects on " + on.get(i) + " and filters the " + others + " other widget(s)"
					+ (after.isEmpty() ? "" : " and the selection widget(s) " + String.join(", ", after) + " after it") + ".");
		}
		return "Selection widgets, in their column top down (" + String.join(", ", selections) + "):\n" + String.join("\n", lines);
	}

	static String typeName(ChartViewSetting s) {
		return typeName(s.getChartType(), DashboardRules.isTable(s) ? s.getChartViewType().name() : null);
	}

	static String typeName(Integer type, String widgetType) {
		ChartType t = type == null ? null : ChartType.ofIndex(type);
		String name = t == null ? "type " + type : t.name().toLowerCase().replace('_', ' ');
		return widgetType != null && !"NORMAL".equals(widgetType) ? widgetType.toLowerCase() + " " + name : name;
	}

	private static String compact(WidgetPayload w) {
		try {
			WidgetPayload shown = JSON.readValue(COMPACT.writeValueAsString(w), WidgetPayload.class);
			shown.id = null;
			shown.version = null;
			shown.viewId = null;
			shown.viewName = null;
			shown.sortOrder = null;
			shown.dashboardVersion = null;
			return COMPACT.writeValueAsString(shown);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static String blankTo(String s, String other) {
		return s == null || s.isBlank() ? other : s;
	}

	static WidgetPayload widget(Object o) {
		try {
			WidgetPayload p = o instanceof String s ? JSON.readValue(s, WidgetPayload.class) : JSON.convertValue(o, WidgetPayload.class);
			if (p.id != null || p.viewId != null || p.viewName != null || p.sortOrder != null) {
				throw new ToolCallException("id, viewId, viewName and sortOrder are not properties: give the widget as widget, the order with arrange_dashboard.");
			}
			p.version = null; // the dashboard's version guards the change
			p.dashboardVersion = null;
			return p;
		} catch (ToolCallException e) {
			throw e;
		} catch (Exception e) {
			throw new ToolCallException("The widget's properties are not readable: " + Errors.describe(e) + ". " + WIDGET_HELP);
		}
	}

	@Inject
	jakarta.enterprise.inject.Instance<KjubViewTools> viewToolsInstance;

	private KjubViewTools viewTools() {
		return viewToolsInstance.get();
	}

	// --- the prompt --------------------------------------------------------

	@Prompt(name = "build_dashboard", title = "Build a dashboard", description = "Builds a KJUB dashboard for a purpose: finds the cubes and "
			+ "Views, adds them with fitting widgets, wires selections by order, checks what it shows, all on the user's word.")
	PromptMessage buildDashboard(@PromptArg(name = "purpose", description = "What the dashboard is for, and who reads it") String purpose,
			@PromptArg(name = "connection", description = "The connection (project/connection), if known", required = false) String connection) {
		return PromptMessage.withUserRole("""
				Build a KJUB dashboard for: %s%s

				1. Look at what exists: list_dashboards (maybe one is close: get_dashboard, or copy_dashboard to start from it),
				   list_views and get_view (Views to copy), list_cubes and describe_cube (for new Views). read_help dashboard
				   explains widgets and selections.
				2. Plan the dashboard with the user: the filter bar, the Views top to bottom, per View its widgets (a table, a
				   chart, kpi cards, a ranking …). A SELECTION table's selection filters every other widget; KJUB shows the
				   SELECTION tables in a column of their own, in order, and one filters only those after it: put the coarse one first.
				3. On the user's word: save_dashboard (name, description), add_dashboard_view per View (view to copy one, or cube
				   and layout; preview_view checks a new layout first), save_widget for more widgets or their properties,
				   set_dashboard_filters for the filter bar, arrange_dashboard to reorder. Each answer gives the next version.
				4. check_dashboard: what each widget shows; fix what is empty or misleading (rowCount, rowLevel, noDataTitle).
				5. Tell the user the dashboard's name and that it opens in KJUB. Sharing and the portal are set in KJUB.
				6. If the user wants a change back, undo_change with the change id the answer gave (newest first).
				""".formatted(purpose, connection == null || connection.isBlank() ? "" : "\nConnection: " + connection));
	}
}
