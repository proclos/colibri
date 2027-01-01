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

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.TransferableContext;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.ChartViewSetting;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.olap.PortalGroupResolver;
import com.proclos.colibriweb.rest.Page;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.olap.dto.AccessPayload;
import com.proclos.colibriweb.rest.olap.dto.WidgetPayload;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.AddViewRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.CopyRequest;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardPayload;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.DashboardViewEntry;
import com.proclos.colibriweb.rest.olap.dto.DashboardPayloads.OrderRequest;
import jakarta.ws.rs.HeaderParam;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.UndoRecorder;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.PUT;

/**
 * Dashboards, as the XML the dashboard list's export/import writes and reads ({@link Dashboard#toXml()},
 * {@link Dashboard#fromXml}): a dashboard is its own views (copies of Views, plus the common-filter view) with their
 * chart settings, so the entity's own transfer format is the one complete, tested representation. List, export,
 * and import into a project + connection (create, or update the project's dashboard of that name), the same steps
 * as the list's import ({@code ModuleList.importSingleElement}).
 */
@Transactional
@Path("/api/olap/dashboards")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP dashboards", description = "Dashboards: list, create, read and change their structure (settings, Views, widgets, order), copy, "
        + "export and import as XML, delete. Every change raises the dashboard's version; give the version read back (body version, "
        + "?version= or If-Match): 409 when it changed meanwhile. Selection: SELECTION widgets stand in a column of their own, in the dashboard's order; each one's selection filters every other widget and the SELECTION widgets after it, never one before it. "
        + "A dashboard View's layout and the filter bar (filterViewId) change with PUT /api/olap/views/{id}.")
public class DashboardResource {

    public record DashboardSummary(Long id, String name, List<String> tags, String description, Long projectId, Long connectionId,
            String portalPage, Integer charts) {
    }

    @Inject
    OlapRestSupport support;

    @Inject
    OlapAccess access;

    @Inject
    DashboardEdits edits;

    @GET
    @Operation(summary = "List dashboards the caller can access", description = "Filters: projectId or project (name), name (exact). "
            + "Paged: offset, limit (default 100, at most 1000).")
    public Page<DashboardSummary> listDashboards(@QueryParam("projectId") Long projectId, @QueryParam("project") String projectName,
            @QueryParam("name") String name, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        List<Dashboard> dashboards = new ListFilter("d").eq("project.id", projectId).eq("project.name", projectName).eq("name", name)
                .list(support.em(), Dashboard.class);
        return Page.slice(support.readable(dashboards), offset, limit, DashboardResource::summary);
    }

    @GET
    @Path("/{id}/xml")
    @Produces(MediaType.APPLICATION_XML)
    @Operation(summary = "Export a dashboard as XML", description = "The dashboard list's export format.")
    public String exportDashboard(@PathParam("id") Long id) {
        Dashboard dashboard = support.requireReadable(Dashboard.class, id, "Dashboard");
        try {
            return XMLUtil.jdomToString(dashboard.toXml());
        } catch (Exception e) {
            throw OlapApiException.badRequest("Export failed: " + e.getMessage());
        }
    }

    @POST
    @Path("/xml")
    @Consumes({ MediaType.APPLICATION_XML, MediaType.TEXT_XML, MediaType.TEXT_PLAIN })
    @Operation(summary = "Import a dashboard from XML into a project + connection", description = "Creates the dashboard, or updates the "
            + "project's dashboard of the XML's name. Views and charts are replaced by the XML's; its project/connection attributes are "
            + "ignored in favour of projectId/connectionId. Without a filter view (a view with viewType FILTER) the dashboard gets an empty one.")
    public Response importDashboard(@QueryParam("projectId") Long projectId, @QueryParam("connectionId") Long connectionId, String xml) {
        Project project = support.requireEditable(Project.class, projectId, "Project");
        Connection connection = support.find(Connection.class, connectionId, "Connection");
        if (connection.getProject() == null || !connection.getProject().getId().equals(project.getId())) {
            throw OlapApiException.badRequest("Connection " + connectionId + " does not belong to project " + projectId);
        }
        if (xml == null || xml.isBlank()) {
            throw OlapApiException.badRequest("XML body required");
        }
        Element element;
        try {
            element = XMLUtil.stringTojdom(xml);
        } catch (Exception e) {
            throw OlapApiException.badRequest("Invalid XML: " + e.getMessage());
        }
        String name = element.getAttributeValue("name");
        if (name == null || name.isBlank()) {
            throw OlapApiException.badRequest("The dashboard element needs a name attribute");
        }
        String resolverProblem = PortalGroupResolver.problem(element.getAttributeValue("stakeholderFilter"));
        if (resolverProblem != null) { // as the dashboard editor refuses it (security audit F5)
            throw OlapApiException.badRequest("stakeholderFilter (group resolver) refused: " + resolverProblem);
        }
        Dashboard dashboard = support.em()
                .createQuery("from Dashboard d where d.project.id = :projectId and d.name = :name", Dashboard.class)
                .setParameter("projectId", project.getId()).setParameter("name", name).getResultStream().findFirst().orElse(null);
        boolean created = dashboard == null;
        if (created) {
            support.requireCreate();
            dashboard = new Dashboard();
            dashboard.setName(name);
            support.stamp(dashboard);
            support.em().persist(dashboard);
        } else {
            dashboard = support.requireEditable(Dashboard.class, dashboard.getId(), "Dashboard");
            support.stamp(dashboard);
        }
        TransferableContext context = new TransferableContext();
        context.setProject(project);
        context.setConnection(connection);
        dashboard.applyImportContext(context);
        try {
            dashboard.fromXml(element, support.em());
        } catch (Exception e) {
            throw OlapApiException.badRequest("Import failed: " + e.getMessage());
        }
        support.em().flush();
        if (created) {
            UndoRecorder.created(dashboard);
        }
        return Response.status(created ? Response.Status.CREATED : Response.Status.OK).entity(summary(dashboard)).build();
    }

    @GET
    @Path("/{id}/widgets")
    @Operation(summary = "List a dashboard's widgets", description = "Every widget with its properties, as the dashboard editor's widget "
            + "properties show them, View by View, left to right; each with its id and version for PATCH.")
    public List<WidgetPayload> listWidgets(@PathParam("id") Long id) {
        return DashboardWidgets.list(support.requireReadable(Dashboard.class, id, "Dashboard"));
    }

    @PATCH
    @Path("/{id}/widgets/{widgetId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change a widget's properties", description = "The fields given change, omitted ones (or null) stay; \"\" clears a "
            + "text (title, label, description, noDataTitle, noDataText, bottomTitle, bottomDescription). The dashboard keeps its Views and widget ids, "
            + "unlike the XML import. type, widgetType and the selection and PDF settings follow the dashboard's rules: one table per View, "
            + "a SELECTION or PDF widget is a table and alone in its View (400 otherwise). version (or If-Match): the widget's version read, "
            + "409 when it changed meanwhile; the answer's dashboardVersion is the dashboard's after it. Needs the right to edit the dashboard.")
    public WidgetPayload changeWidget(@PathParam("id") Long id, @PathParam("widgetId") Long widgetId, @HeaderParam("If-Match") String ifMatch,
            WidgetPayload request) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ChartViewSetting widget = DashboardWidgets.find(dashboard, widgetId);
        if (widget == null) {
            throw OlapApiException.notFound("Widget of dashboard " + id, String.valueOf(widgetId));
        }
        ApiSupport.requireVersion(widget, ApiSupport.expectedVersion(request.version, ifMatch), "Widget " + widgetId);
        DashboardWidgets.apply(widget, request);
        support.stamp(widget);
        DashboardEdits.touch(support, dashboard);
        support.em().flush();
        WidgetPayload answer = DashboardWidgets.payload(widget);
        answer.dashboardVersion = dashboard.getVersion();
        return answer;
    }

    @POST
    @Path("/{id}/views/{viewId}/widgets")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Add a widget to a dashboard View", description = "At the View's end, with the properties given (as PATCH); without "
            + "type a table, or bars where the View has a table. 400 for a second table, for a SELECTION or PDF widget beside others, and in a "
            + "View holding one. dashboardVersion: the dashboard's version read (409). 201 with the widget and the dashboard's new version.")
    public Response addWidget(@PathParam("id") Long id, @PathParam("viewId") Long viewId, @HeaderParam("If-Match") String ifMatch, WidgetPayload request) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(request == null ? null : request.dashboardVersion, ifMatch));
        if (request != null && request.version != null) {
            throw OlapApiException.badRequest("version is a widget's; give the dashboard's version as dashboardVersion");
        }
        ChartViewSetting widget = edits.addWidget(dashboard, DashboardEdits.requireView(dashboard, viewId, true), request);
        support.stamp(widget);
        support.em().flush();
        WidgetPayload answer = DashboardWidgets.payload(widget);
        answer.dashboardVersion = dashboard.getVersion();
        return Response.status(Response.Status.CREATED).entity(answer).build();
    }

    @DELETE
    @Path("/{id}/widgets/{widgetId}")
    @Operation(summary = "Remove a widget", description = "Its View goes too when it was the last widget there (with the View's own dynamic "
            + "elements). 400 for the last selection widget while other widgets depend on it. ?version= or If-Match: the dashboard's version "
            + "read (409). Answers the dashboard as it is now. Needs the right to edit the dashboard.")
    public DashboardPayload removeWidget(@PathParam("id") Long id, @PathParam("widgetId") Long widgetId, @QueryParam("version") Integer version,
            @HeaderParam("If-Match") String ifMatch) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(version, ifMatch));
        ChartViewSetting widget = DashboardWidgets.find(dashboard, widgetId);
        if (widget == null) {
            throw OlapApiException.notFound("Widget of dashboard " + id, String.valueOf(widgetId));
        }
        return edits.payload(edits.removeWidget(dashboard, widget));
    }

    // --- the dashboard's structure -------------------------------------------

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a dashboard", description = "name, projectId and connectionId (an OLAP connection of the project) required; "
            + "description, tags, numberFormat, language, sortOrder, active optional. Empty, with its filter bar's View; add Views with "
            + "POST /{id}/views. Who sees it: the project's users, until /{id}/access sets viewer groups. 201.")
    public Response createDashboard(DashboardPayload request) {
        support.requireCreate();
        if (request != null) { // as the import: the project must be one the caller may edit
            support.requireEditable(Project.class, request.projectId, "Project");
        }
        Dashboard d = edits.create(request);
        return Response.status(Response.Status.CREATED).entity(edits.payload(d)).build();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a dashboard's structure", description = "Settings, version, the filter bar's View, and the Views top to bottom "
            + "with their widgets left to right.")
    public DashboardPayload getDashboard(@PathParam("id") Long id) {
        return edits.payload(support.requireReadable(Dashboard.class, id, "Dashboard"));
    }

    @PATCH
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change a dashboard's settings", description = "name, description, tags, numberFormat, language, sortOrder, active; "
            + "omitted ones stay, \"\" clears the description (language: the default). Viewer groups and group resolver: /{id}/access; "
            + "audience and portal page: in KJUB. version or If-Match (409).")
    public DashboardPayload changeDashboard(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, DashboardPayload request) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(request == null ? null : request.version, ifMatch));
        edits.applySettings(dashboard, request);
        return edits.payload(dashboard);
    }

    @POST
    @Path("/{id}/copy")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Copy a dashboard", description = "With its Views, widgets and their own dynamic elements, under a new name. Without "
            + "keepAccess the copy has no viewer groups, no group resolver and no portal page: the project's users see it. 201 with the copy.")
    public Response copyDashboard(@PathParam("id") Long id, CopyRequest request) {
        support.requireCreate();
        Dashboard source = support.requireReadable(Dashboard.class, id, "Dashboard");
        Dashboard copy = edits.copy(source, request);
        return Response.status(Response.Status.CREATED).entity(edits.payload(copy)).build();
    }

    @POST
    @Path("/{id}/views")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Add a View to a dashboard", description = "viewId: a copy of a View of the dashboard's connection (its layout, "
            + "settings and own dynamic elements); or cube and layout (as GET /api/olap/views/{id}) for a new one. position: its place, 0 = top "
            + "(default: the bottom). One widget: widget's properties, default a table. version or If-Match: the dashboard's (409). 201 with "
            + "the View and the dashboard's new version.")
    public Response addView(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, AddViewRequest request) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(request == null ? null : request.version, ifMatch));
        DashboardView view = edits.addView(dashboard, request);
        DashboardViewEntry answer = DashboardEdits.entry(view);
        answer.dashboardVersion = dashboard.getVersion();
        return Response.status(Response.Status.CREATED).entity(answer).build();
    }

    @DELETE
    @Path("/{id}/views/{viewId}")
    @Operation(summary = "Remove a View from a dashboard", description = "With its widgets and own dynamic elements; not the filter bar's View. "
            + "400 while it holds the last selection widget others depend on. ?version= or If-Match: the dashboard's (409). Answers the "
            + "dashboard as it is now.")
    public DashboardPayload removeView(@PathParam("id") Long id, @PathParam("viewId") Long viewId, @QueryParam("version") Integer version,
            @HeaderParam("If-Match") String ifMatch) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(version, ifMatch));
        return edits.payload(edits.removeView(dashboard, DashboardEdits.requireView(dashboard, viewId, true)));
    }

    @PUT
    @Path("/{id}/order")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Order a dashboard's Views and widgets", description = "views: every View id, top to bottom; widgets: per View id all "
            + "its widget ids, left to right. Among SELECTION widgets the order is the wiring: each filters the ones after it, never one before it. version or If-Match (409).")
    public DashboardPayload orderDashboard(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, OrderRequest request) {
        Dashboard dashboard = support.requireEditable(Dashboard.class, id, "Dashboard");
        DashboardEdits.requireVersion(dashboard, ApiSupport.expectedVersion(request == null ? null : request.version, ifMatch));
        edits.order(dashboard, request);
        return edits.payload(dashboard);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a dashboard", description = "With its chart views and their local dynamic elements, like deleting it in the "
            + "dashboard list. 204.")
    public Response deleteDashboard(@PathParam("id") Long id) {
        Dashboard dashboard = support.requireDeletable(Dashboard.class, id, "Dashboard");
        // same cleanup as DashboardModule.DashboardList.preRemove: each chart view's dependants and the view, then the dashboard's
        DashboardEdits.remove(support.em(), support.currentUser(), dashboard);
        return Response.noContent().build();
    }

    private static DashboardSummary summary(Dashboard d) {
        return new DashboardSummary(d.getId(), d.getName(), OlapDtoMapper.tags(d.getTags()), d.getDescription(), OlapRestSupport.idOf(d.getProject()),
                OlapRestSupport.idOf(d.getConnection()), d.getGroupPage() != null ? d.getGroupPage().name() : null, d.getChartQuantity());
    }

    @GET
    @Path("/{id}/access")
    @Operation(summary = "Get the access of a dashboard", description = "Its viewer groups, its group resolver and the active groups the resolver matches.")
    public AccessPayload getAccess(@PathParam("id") Long id) {
        Dashboard entity = support.requireReadable(Dashboard.class, id, "Dashboard");
        return access.read(entity);
    }

    @PUT
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Set the access of a dashboard", description = "viewerGroups replaces the list (active groups by exact name; 400 names "
            + "every unknown one); groupResolver replaces the resolver (\"\" removes it, a broken one is refused); omitted fields unchanged. "
            + "Needs the manage permission in the OLAP scope, as the KJUB settings panel.")
    public AccessPayload setAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.MANAGE);
        Dashboard entity = support.requireReadable(Dashboard.class, id, "Dashboard");
        return access.replace(entity, request, "dashboard");
    }

    @PATCH
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change the access of a dashboard", description = "addGroups and removeGroups change the viewer groups"
            + "; groupResolver replaces the resolver. Needs the manage permission, as PUT.")
    public AccessPayload changeAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.MANAGE);
        Dashboard entity = support.requireReadable(Dashboard.class, id, "Dashboard");
        return access.patch(entity, request, "dashboard");
    }
}
