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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Chart.ChartType;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DashboardView.DashboardViewType;
import com.proclos.colibriweb.entity.olap.Dashboard.PortalVisibility;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.joc.ICube;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.AddViewRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.CopyRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardPayload;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardViewEntry;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.OrderRequest;
import com.proclos.colibriweb.rest.olap.dto.WidgetPayload;
import com.proclos.colibriweb.rules.DashboardRules;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Changes of a dashboard's structure for {@link DashboardResource} and the KJUB MCP tools' undo: create, settings, copy,
 * Views, widgets, order (plan dashboard-mcp.md §4). The rules are {@link DashboardRules}', the steps the dashboard
 * editor's ({@code DashboardEditor.createChartView}, {@code persistInstance}, {@code cloneDashboard}). Every change raises
 * the dashboard's version ({@link #touch}), which the editor checks before it saves.
 */
@ApplicationScoped
public class DashboardEdits {

	@Inject
	OlapRestSupport support;

	@Inject
	ViewResource views;

	/** Marks the dashboard changed: its version goes up at the next flush, so an open editor and other callers see it. */
	public static void touch(ApiSupport support, Dashboard dashboard) {
		dashboard.setModificationDate(Instant.now());
		support.stamp(dashboard);
	}

	/** The 409 check of a change: {@code expected} null for none (as everywhere in the API). */
	public static void requireVersion(Dashboard dashboard, Integer expected) {
		ApiSupport.requireVersion(dashboard, expected, "Dashboard " + dashboard.getId());
	}

	// --- reading -------------------------------------------------------------

	/** The dashboard's Views with widgets (not the filter View), top to bottom. */
	public static List<DashboardView> chartViews(Dashboard d) {
		return d.getViews().stream().filter(v -> !DashboardViewType.FILTER.equals(v.getViewType()))
				.sorted(Comparator.comparing((DashboardView v) -> v.getSortOrder() == null ? Integer.MAX_VALUE : v.getSortOrder()).thenComparing(DashboardView::getId))
				.toList();
	}

	public DashboardPayload payload(Dashboard d) {
		support.em().flush();
		d.setViews(null); // read again: a change may have added or removed some
		DashboardPayload p = new DashboardPayload();
		p.id = d.getId();
		p.version = d.getVersion();
		p.name = d.getName();
		p.description = d.getDescription();
		p.tags = OlapDtoMapper.tags(d.getTags());
		p.projectId = OlapRestSupport.idOf(d.getProject());
		p.connectionId = OlapRestSupport.idOf(d.getConnection());
		p.numberFormat = d.getNumberFormat();
		p.language = d.getLanguage();
		p.sortOrder = d.getSortOrder() == Integer.MAX_VALUE ? null : d.getSortOrder();
		p.active = d.getActive() == null || d.getActive();
		p.audience = d.getAudience() != null ? d.getAudience().name() : null;
		p.portalPage = d.getGroupPage() != null ? d.getGroupPage().name() : null;
		p.viewerGroups = d.getViewerGroups().stream().map(ColibriGroup::getName).sorted().toList();
		p.groupResolver = d.getGroupResolver();
		p.filterViewId = d.getFilterView().map(DashboardView::getId).orElse(null);
		p.views = chartViews(d).stream().map(DashboardEdits::entry).toList();
		return p;
	}

	static DashboardViewEntry entry(DashboardView v) {
		DashboardViewEntry e = new DashboardViewEntry();
		e.id = v.getId();
		e.version = v.getVersion();
		e.name = v.getName();
		e.cube = v.getType();
		e.sortOrder = v.getSortOrder();
		e.rows = v.getRows();
		e.columns = v.getColumns();
		e.dynamicElements = v.getDynamicElements().size();
		e.widgets = v.getCharts().stream().sorted(Comparator.comparing(s -> s.getSortOrder() == null ? 0 : s.getSortOrder())).map(DashboardWidgets::payload)
				.toList();
		return e;
	}

	/** The dashboard View of this id, 404 when it is not one of the dashboard's (or is its filter View, with {@code chartOnly}). */
	public static DashboardView requireView(Dashboard d, Long viewId, boolean chartOnly) {
		DashboardView v = d.getViews().stream().filter(x -> x.getId().equals(viewId)).findFirst().orElse(null);
		if (v == null || chartOnly && DashboardViewType.FILTER.equals(v.getViewType())) {
			throw OlapApiException.notFound("View of dashboard " + d.getId(), viewId);
		}
		return v;
	}

	// --- the dashboard ---------------------------------------------------------

	/** A new dashboard with its filter View, as KJUB's "new dashboard". */
	public Dashboard create(DashboardPayload r) {
		support.requireCreate();
		if (r == null) {
			throw OlapApiException.badRequest("body required");
		}
		refuseSharing(r);
		Project project = support.requireReadable(Project.class, r.projectId, "Project");
		Connection connection = support.requireReadable(Connection.class, r.connectionId, "Connection");
		if (!connection.isOlap() || !Objects.equals(OlapRestSupport.idOf(connection.getProject()), project.getId())) {
			throw OlapApiException.badRequest("Connection " + connection.getId() + " is not an OLAP connection of project " + project.getId());
		}
		Dashboard d = new Dashboard();
		d.setProject(project);
		d.setConnection(connection);
		d.setName(r.name == null ? null : r.name.trim());
		OlapRestSupport.check(NamingRules.dashboardName(support.em(), connection.getId(), d.getName(), null), "Dashboard");
		applyFields(d, r);
		support.stamp(d);
		support.em().persist(d);
		support.em().persist(d.ensureFilters());
		support.em().flush();
		UndoRecorder.created(d);
		return d;
	}

	/** Name, description, tags, number format, language, sort order, active. */
	public void applySettings(Dashboard d, DashboardPayload r) {
		if (r == null) {
			throw OlapApiException.badRequest("body required");
		}
		refuseSharing(r);
		if (r.projectId != null && !r.projectId.equals(OlapRestSupport.idOf(d.getProject())) || r.connectionId != null
				&& !r.connectionId.equals(OlapRestSupport.idOf(d.getConnection()))) {
			throw OlapApiException.badRequest("projectId and connectionId cannot be changed (a copy goes with the connection)");
		}
		if (r.name != null) {
			OlapRestSupport.check(NamingRules.dashboardName(support.em(), d.getConnection().getId(), r.name, d.getId()), "Dashboard");
			d.setName(r.name.trim());
		}
		applyFields(d, r);
		touch(support, d);
	}

	private static void refuseSharing(DashboardPayload r) {
		if (r.viewerGroups != null || r.groupResolver != null) {
			throw OlapApiException.badRequest("viewerGroups and groupResolver are set with /api/olap/dashboards/{id}/access");
		}
		if (r.audience != null || r.portalPage != null) {
			throw OlapApiException.badRequest("audience and portalPage are set in KJUB");
		}
		if (r.views != null || r.filterViewId != null) {
			throw OlapApiException.badRequest("views are changed with /api/olap/dashboards/{id}/views, /widgets and /order");
		}
	}

	private static void applyFields(Dashboard d, DashboardPayload r) {
		if (r.description != null) {
			d.setDescription(OlapRestSupport.blankToNull(r.description));
		}
		if (r.tags != null) {
			d.setTags(OlapDtoMapper.storedTags(r.tags));
		}
		if (r.numberFormat != null) {
			if (r.numberFormat.isBlank()) {
				throw OlapApiException.badRequest("numberFormat must not be empty");
			}
			d.setNumberFormat(r.numberFormat);
		}
		if (r.language != null) {
			d.setLanguage(r.language.isBlank() ? new Dashboard().getLanguage() : r.language.trim());
		}
		if (r.sortOrder != null) {
			d.setSortOrder(r.sortOrder);
		}
		if (r.active != null) {
			d.setActive(r.active);
		}
	}

	/** A copy with its Views, widgets and their dynamic elements, as the editor's clone; without the access unless kept. */
	public Dashboard copy(Dashboard source, CopyRequest r) {
		support.requireCreate();
		if (r == null || r.name == null || r.name.isBlank()) {
			throw OlapApiException.badRequest("name required");
		}
		EntityManager em = support.em();
		OlapRestSupport.check(NamingRules.dashboardName(em, source.getConnection().getId(), r.name, null), "Dashboard");
		em.refresh(source);
		source.setViews(null);
		Dashboard copy = source.copyOf();
		copy.setName(r.name.trim());
		copy.setId(null);
		if (!Boolean.TRUE.equals(r.keepAccess)) {
			copy.getViewerGroups().clear();
			copy.setStakeholderFilter(null);
			copy.setGroupPage(PortalVisibility.NONE);
		}
		support.stamp(copy);
		copy.preparePersist(em);
		em.flush();
		DashboardRules.numberViews(copy.getId(), chartViews(copy));
		em.flush();
		UndoRecorder.created(copy);
		return copy;
	}

	/** Deletes the dashboard with its Views, as DELETE /api/olap/dashboards/{id}; the caller checks the right (the undo of a creation: manage). */
	public static void remove(EntityManager em, ColibriUser user, Dashboard dashboard) {
		SyncUtil sync = new SyncUtil(em, user);
		Long id = dashboard.getId();
		for (DashboardView view : dashboard.getViews()) {
			sync.preRemoveComponent(view, false);
			em.createNativeQuery("delete from component where id = :id").setParameter("id", view.getId()).executeUpdate();
		}
		sync.preRemoveComponent(dashboard, false);
		em.flush();
		em.clear();
		em.remove(em.find(Dashboard.class, id));
	}

	// --- Views -------------------------------------------------------------------

	/** Adds a View with one widget at the position: a copy of a saved View, or a new one from cube and layout. */
	public DashboardView addView(Dashboard d, AddViewRequest r) {
		if (r == null) {
			throw OlapApiException.badRequest("body required");
		}
		if ((r.viewId == null) == (r.cube == null || r.cube.isBlank())) {
			throw OlapApiException.badRequest("give viewId (a View to copy) or cube and layout");
		}
		EntityManager em = support.em();
		DashboardView v;
		if (r.viewId != null) {
			View source = support.requireReadable(View.class, r.viewId, "View");
			if (!Objects.equals(OlapRestSupport.idOf(source.getConnection()), OlapRestSupport.idOf(d.getConnection()))) {
				throw OlapApiException.badRequest("View " + r.viewId + " is of another connection than dashboard " + d.getId());
			}
			if (source instanceof DashboardView dv && DashboardViewType.FILTER.equals(dv.getViewType())) {
				throw OlapApiException.badRequest("View " + r.viewId + " is a dashboard's filter View");
			}
			v = source.copyOf(new DashboardView());
			v.getCharts().clear(); // a dashboard View's copy: its widgets are not taken along, the request's one is
			v.setDashboard(d);
			v.setViewType(DashboardViewType.NORMAL);
			v.setName("D" + d.getId() + "C" + d.getViews().size());
			v = (DashboardView) v.preparePersist(em, true);
		} else {
			if (r.layout == null) {
				throw OlapApiException.badRequest("layout required with cube");
			}
			ICube cube = ViewLayouts.requireCube(d.getConnection(), r.cube);
			v = new DashboardView();
			v.setDashboard(d);
			v.setProject(d.getProject());
			v.setConnection(d.getConnection());
			v.setType(cube.getName());
			v.setViewType(DashboardViewType.NORMAL);
			v.setName("D" + d.getId() + "C" + d.getViews().size());
			support.stamp(v);
			em.persist(v);
			views.applyLayout(v, r.layout, cube, Set.of());
		}
		ChartViewSetting widget = new ChartViewSetting();
		widget.setChartType(ChartType.TABLE.getIndex());
		DashboardRules.addWidget(v, widget);
		if (r.widget != null) {
			DashboardWidgets.apply(widget, r.widget);
		}
		em.persist(widget);
		List<DashboardView> ordered = new ArrayList<>(chartViews(d));
		ordered.remove(v);
		int at = r.position == null ? ordered.size() : Math.max(0, Math.min(r.position, ordered.size()));
		ordered.add(at, v);
		d.getViews().add(v);
		DashboardRules.numberViews(d.getId(), ordered);
		touch(support, d);
		em.flush();
		return v;
	}

	/**
	 * Removes a View with its widgets and own dynamic elements, as the editor when its last widget goes; refused while it
	 * holds the last selection widget others depend on. The persistence context is cleared: the answer reads the dashboard again.
	 */
	public Dashboard removeView(Dashboard d, DashboardView v) {
		for (ChartViewSetting s : v.getCharts()) {
			String problem = DashboardRules.removalProblem(s, chartViews(d));
			if (problem != null) {
				throw OlapApiException.badRequest("View " + v.getId() + ": " + problem);
			}
		}
		Long id = d.getId();
		List<DashboardView> ordered = new ArrayList<>(chartViews(d));
		ordered.remove(v);
		DashboardRules.numberViews(id, ordered);
		touch(support, d);
		EntityManager em = support.em();
		em.flush();
		new SyncUtil(em, support.currentUser()).preRemoveComponent(v, true);
		em.createNativeQuery("delete from component where id = :id").setParameter("id", v.getId()).executeUpdate();
		em.flush();
		em.clear();
		return em.find(Dashboard.class, id);
	}

	/** A removed View back from its XML (the undo), with new ids, at the position. */
	public DashboardView restoreView(Dashboard d, String xml, int position) {
		EntityManager em = support.em();
		Element element = parse(xml);
		DashboardView v = new DashboardView();
		v.setDashboard(d);
		v.setProject(d.getProject());
		v.setConnection(d.getConnection());
		v.setName(element.getAttributeValue("name"));
		support.stamp(v);
		em.persist(v);
		try {
			v.fromXml(element, em);
		} catch (Exception e) {
			throw OlapApiException.badRequest("The View could not be restored: " + e.getMessage());
		}
		v.setViewType(DashboardViewType.NORMAL);
		// the Views are read by a query, which may already find the new one: put it in once, at its place
		List<DashboardView> ordered = new ArrayList<>(chartViews(d).stream().filter(x -> x != v).toList());
		ordered.add(Math.max(0, Math.min(position, ordered.size())), v);
		if (!d.getViews().contains(v)) {
			d.getViews().add(v);
		}
		DashboardRules.numberViews(d.getId(), ordered);
		touch(support, d);
		em.flush();
		return v;
	}

	/** The order of the Views and of the widgets within them; each list complete. */
	public void order(Dashboard d, OrderRequest r) {
		if (r == null || r.views == null && r.widgets == null) {
			throw OlapApiException.badRequest("give views, widgets or both");
		}
		List<DashboardView> current = chartViews(d);
		if (r.views != null) {
			Set<Long> given = new HashSet<>(r.views);
			Set<Long> ids = new HashSet<>(current.stream().map(DashboardView::getId).toList());
			if (given.size() != r.views.size() || !given.equals(ids)) {
				throw OlapApiException.badRequest("views: every View id of the dashboard once, " + current.stream().map(DashboardView::getId).toList());
			}
			DashboardRules.numberViews(d.getId(), r.views.stream().map(id -> requireView(d, id, true)).toList());
		}
		if (r.widgets != null) {
			for (Map.Entry<Long, List<Long>> e : r.widgets.entrySet()) {
				DashboardView v = requireView(d, e.getKey(), true);
				Set<Long> given = new HashSet<>(e.getValue());
				Set<Long> ids = new HashSet<>(v.getCharts().stream().map(ChartViewSetting::getId).toList());
				if (given.size() != e.getValue().size() || !given.equals(ids)) {
					throw OlapApiException.badRequest("widgets of View " + v.getId() + ": each of its widget ids once, "
							+ v.getCharts().stream().map(ChartViewSetting::getId).toList());
				}
				List<ChartViewSetting> ordered = e.getValue().stream().map(id -> v.getCharts().stream().filter(s -> s.getId().equals(id)).findFirst().get()).toList();
				v.getCharts().clear();
				v.getCharts().addAll(ordered);
				DashboardRules.numberWidgets(v);
			}
		}
		touch(support, d);
	}

	// --- widgets -----------------------------------------------------------------

	/** A widget added at the View's end; its type and properties as given (default: a table, or bars where the View has one). */
	public ChartViewSetting addWidget(Dashboard d, DashboardView v, WidgetPayload r) {
		if (!DashboardRules.canAddWidget(v)) {
			throw OlapApiException.badRequest("View " + v.getId() + " holds a SELECTION or PDF widget, which is alone in its View");
		}
		ChartViewSetting s = new ChartViewSetting();
		s.setChartType(ChartType.TABLE.getIndex());
		DashboardRules.addWidget(v, s); // a table where the View has one becomes bars, as in the editor
		if (r != null) {
			DashboardWidgets.apply(s, r);
		}
		support.em().persist(s);
		touch(support, d);
		support.em().flush();
		return s;
	}

	/** Removes the widget; its View too when it was the last one. Returns the dashboard read again when the View went. */
	public Dashboard removeWidget(Dashboard d, ChartViewSetting s) {
		String problem = DashboardRules.removalProblem(s, chartViews(d));
		if (problem != null) {
			throw OlapApiException.badRequest("Widget " + s.getId() + ": " + problem);
		}
		DashboardView v = s.getView();
		if (v.getCharts().size() <= 1) {
			return removeView(d, v);
		}
		v.getCharts().remove(s); // orphanRemoval deletes it
		DashboardRules.numberWidgets(v);
		touch(support, d);
		support.em().flush();
		return d;
	}

	/** A removed widget back from its XML (the undo), with a new id, at the position within its View. */
	public ChartViewSetting restoreWidget(Dashboard d, DashboardView v, String xml, int position) {
		ChartViewSetting s = new ChartViewSetting();
		s.setView(v);
		support.em().persist(s);
		readWidget(s, xml);
		int at = Math.max(0, Math.min(position, v.getCharts().size()));
		v.getCharts().add(at, s);
		DashboardRules.numberWidgets(v);
		touch(support, d);
		support.em().flush();
		return s;
	}

	/** The widget's properties as in the XML (the undo of a change); its id, View and place stay. */
	public void restoreWidgetState(Dashboard d, ChartViewSetting s, String xml) {
		Integer sortOrder = s.getSortOrder();
		readWidget(s, xml);
		s.setSortOrder(sortOrder);
		s.setChart(null);
		touch(support, d);
		support.em().flush();
	}

	private void readWidget(ChartViewSetting s, String xml) {
		try {
			s.fromXml(parse(xml), support.em());
		} catch (Exception e) {
			throw OlapApiException.badRequest("The widget could not be restored: " + e.getMessage());
		}
	}

	private static Element parse(String xml) {
		try {
			return XMLUtil.stringTojdom(xml);
		} catch (Exception e) {
			throw OlapApiException.badRequest("unreadable XML: " + e.getMessage());
		}
	}

	/** The XML of a View or widget, kept by the MCP tools to undo its removal or change. */
	public static String xml(com.proclos.colibriweb.entity.ITransferable object) {
		try {
			return XMLUtil.jdomToString(object.toXml());
		} catch (Exception e) {
			throw new IllegalStateException("Could not write " + object + " as XML: " + e.getMessage(), e);
		}
	}
}
