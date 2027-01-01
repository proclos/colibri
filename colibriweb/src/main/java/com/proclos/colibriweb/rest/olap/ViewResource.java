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

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.output.Format;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.olap.LayoutConversionRun;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.DynamicElementPayload;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewPayload;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewSummary;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.ICube;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import com.proclos.colibriweb.rest.olap.dto.AccessPayload;
import com.proclos.colibriweb.system.Security;
import jakarta.ws.rs.PATCH;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.undo.UndoRecorder;

/**
 * Views: scalar settings plus the axis layout, which is stored as {@code <view>} XML in
 * {@code Component.xml} (see {@link ViewLayoutCodec}). {@code View} shares Component's table but
 * is not an ETL component -- no ConfigManager involvement.
 * <p>
 * Writes that carry a layout (and every create, for the cube) are validated against the OLAP
 * server: cube exists, layout dimensions belong to it, selected elements exist. The JSF loader
 * would otherwise silently drop anything it can't resolve. OLAP unreachable -> 502.
 */
@Transactional
@Path("/api/olap/views")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP views", description = "Views: settings and row/column/filter layout")
public class ViewResource {

    @Inject
    OlapRestSupport support;

    @Inject
    OlapAccess access;

    @Inject
    DynamicElementResource dynamicElements;

    @Inject
    LayoutConversionRun layoutConversion;

    @POST
    @Path("/layouts/conversion")
    @Operation(summary = "Convert the stored layouts to version 2 (admin)", description = "Every View and dashboard view, or those of "
            + "projectId; dryRun counts without writing. Runs in the background (202), the state at GET on the same path; 409 while one runs. "
            + "Needs the OLAP databases: a layout whose dimensions can't be loaded stays as it is and is listed. Changes nothing a second time.")
    public Response startLayoutConversion(@QueryParam("projectId") Long projectId, @QueryParam("dryRun") boolean dryRun) {
        support.requirePermission(Security.ADMIN);
        if (!layoutConversion.start(projectId, dryRun, support.currentUser().getUsername())) {
            throw OlapApiException.conflict("A layout conversion is running");
        }
        return Response.accepted(java.util.Map.of("status", "started", "dryRun", dryRun)).build();
    }

    @GET
    @Path("/{id}/layout/unresolved")
    @Operation(summary = "What no longer resolves in a view's layout", description = "The dry run of DELETE on the same path: the "
            + "dimensions the cube no longer has and the selected elements its dimensions no longer have, in the same form, without "
            + "removing anything. 409 when a dimension of the layout that the cube has can't be loaded.")
    public java.util.Map<String, Object> listUnresolved(@PathParam("id") Long id) {
        View view = support.requireReadable(View.class, id, "View");
        List<String> unresolved;
        try {
            unresolved = layoutConversion.removeUnresolved(view, true);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Layout of view " + id + " could not be checked: " + e.getMessage(), e);
        }
        if (unresolved == null) {
            throw OlapApiException.conflict("A dimension of view " + id + " can't be loaded");
        }
        return java.util.Map.of("unresolved", unresolved, "version", view.getVersion());
    }

    @DELETE
    @Path("/{id}/layout/unresolved")
    @Operation(summary = "Remove the dimensions and selected elements that no longer resolve", description = "Dimensions the view's layout "
            + "names but its cube no longer has, then elements the layout selects but its dimensions no longer have (the loader skips both; "
            + "the conversion run lists the elements). Answers what was removed, as 'dimension <name> (<section>): not in the cube' and "
            + "'dimension: path', and the view's version (raised when something was removed); 409 when a dimension of the layout that the cube has can't be loaded. Nothing is removed by itself: an "
            + "element may come back with the next load.")
    public java.util.Map<String, Object> removeUnresolved(@PathParam("id") Long id) {
        View view = support.requireEditable(View.class, id, "View");
        List<String> removed;
        try {
            removed = layoutConversion.removeUnresolved(view);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Layout of view " + id + " could not be checked: " + e.getMessage(), e);
        }
        if (removed == null) {
            throw OlapApiException.conflict("A dimension of view " + id + " can't be loaded: nothing removed");
        }
        return java.util.Map.of("removed", removed, "version", view.getVersion());
    }

    @GET
    @Path("/layouts/conversion")
    @Operation(summary = "The state of the last layout conversion (admin)", description = "Counts so far, running, and the layouts kept or failed with the reason; 404 before the first run.")
    public LayoutConversionRun.State layoutConversionState() {
        support.requirePermission(Security.ADMIN); // it names every layout's View
        LayoutConversionRun.State state = layoutConversion.state();
        if (state == null) {
            throw OlapApiException.notFound("Layout conversion", "none since the start");
        }
        return state;
    }

    @GET
    @Operation(summary = "List views", description = "Filters: projectId or project (name), connectionId, name (exact), kind: view "
            + "(default: the Views of KJUB's view list), dashboard (the views inside dashboards, chart and filter views, each with its "
            + "dashboardId) or all. Paged: offset, limit (default 100, at most 1000).")
    public Page<ViewSummary> list(@QueryParam("projectId") Long projectId, @QueryParam("project") String projectName,
            @QueryParam("connectionId") Long connectionId, @QueryParam("name") String name, @QueryParam("kind") String kind,
            @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        ListFilter filter = new ListFilter("v").eq("project.id", projectId).eq("project.name", projectName).eq("connection.id", connectionId)
                .eq("name", name);
        switch (kind == null || kind.isBlank() ? "view" : kind.trim()) {
            case "view" -> filter.where("type(v) = View", java.util.Map.of());
            case "dashboard" -> filter.where("type(v) = DashboardView", java.util.Map.of());
            case "all" -> { }
            default -> throw OlapApiException.badRequest("kind must be view, dashboard or all, not '" + kind + "'");
        }
        List<View> views = filter.list(support.em(), View.class);
        return Page.slice(support.readable(views), offset, limit, v -> OlapDtoMapper.viewSummary(v, new ViewSummary()));
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a view including its layout")
    public ViewPayload get(@PathParam("id") Long id) {
        return OlapDtoMapper.view(support.requireReadable(View.class, id, "View"));
    }

    @POST
    @Operation(summary = "Create a view", description = "projectId, connectionId, name and cube required. Without layout the editor's "
            + "default is stored: every dimension but the last two as filters, the second to last on the rows, the last on the columns, each with its root elements.")
    public Response create(ViewPayload request) {
        support.requireCreate();
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        Project project = support.requireReadable(Project.class, request.projectId, "Project");
        Connection connection = support.requireReadable(Connection.class, request.connectionId, "Connection");
        if (!connection.isOlap() || !Objects.equals(OlapRestSupport.idOf(connection.getProject()), project.getId())) {
            throw OlapApiException.badRequest("Connection " + connection.getId() + " is not an OLAP connection of project " + project.getId());
        }
        if (request.cube == null || request.cube.isBlank()) {
            throw OlapApiException.badRequest("cube is required");
        }
        View view = new View();
        view.setProject(project);
        view.setConnection(connection);
        view.setType(request.cube);
        applyFields(view, request);
        checkName(view);
        ICube cube = ViewLayouts.requireCube(connection, request.cube);
        // without a layout the editor's default one, stored, so that the View can be read at once (before 2026-11-16 it
        // had none until saved in the UI: "has no layout yet")
        applyLayout(view, request.layout != null ? request.layout : ViewLayouts.defaultLayout(cube), cube, Set.of());
        support.stamp(view);
        support.em().persist(view);
        support.em().flush();
        UndoRecorder.created(view);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.view(view)).build();
    }

    @PUT
    @Path("/{id}")
    @Operation(summary = "Update a view", description = "Omitted fields unchanged; \"\" clears title, description and language (maxRows 0: no limit); "
            + "a given layout replaces the stored one entirely. "
            + "connectionId moves a View (not a dashboard's: it moves with its dashboard) to another OLAP connection of its project whose "
            + "database has its cube: its own dynamic elements go along, its layout (the given one, else the stored one) is read on "
            + "the new connection, and the dimensions the new cube lacks are left out (with the View's dynamic elements on them; "
            + "the answer's notes list them). 400 when the layout uses a synthetic attribute or a global dynamic element the new "
            + "connection lacks (POST /api/olap/connections/{id}/clone copies them). Selected elements the new database lacks stay "
            + "as with any write: GET /api/olap/views/{id}/layout/unresolved lists them. "
            + "version (or If-Match) with the version read: 409 when the view was changed meanwhile (in KJUB, by another call).")
    public ViewPayload update(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, ViewPayload request) {
        View view = support.requireEditable(View.class, id, "View");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ApiSupport.requireVersion(view, ApiSupport.expectedVersion(request.version, ifMatch), "View " + id);
        if (request.projectId != null && !request.projectId.equals(OlapRestSupport.idOf(view.getProject()))) {
            throw OlapApiException.badRequest("projectId cannot be changed");
        }
        if (request.cube != null && !request.cube.equals(view.getType())) {
            throw OlapApiException.badRequest("cube cannot be changed");
        }
        // what the view selected so far may stay even where it no longer exists (see ViewLayouts.selectedKeys)
        ViewLayout stored = OlapDtoMapper.view(view).layout;
        Set<String> kept = ViewLayouts.selectedKeys(stored);
        ViewLayout layout = request.layout;
        List<String> notes = null;
        if (request.connectionId != null && !request.connectionId.equals(OlapRestSupport.idOf(view.getConnection()))) {
            ViewMove move = new ViewMove(support, view, request.connectionId);
            layout = move.apply(layout != null ? layout : stored);
            notes = move.notes();
        }
        applyFields(view, request);
        checkName(view);
        if (layout != null) {
            // a filter view has no cube: its layout is checked against the database
            applyLayout(view, layout, view.getType() != null ? ViewLayouts.requireCube(view.getConnection(), view.getType()) : null, kept);
        }
        support.stamp(view);
        if (view instanceof DashboardView dv && dv.getDashboard() != null) {
            DashboardEdits.touch(support, dv.getDashboard()); // an open dashboard editor would overwrite it: it checks the dashboard's version
        }
        support.em().flush();
        ViewPayload answer = OlapDtoMapper.view(view);
        answer.notes = notes;
        return answer;
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a view", description = "Also deletes its view-local dynamic elements, like deleting it in the UI.")
    public Response delete(@PathParam("id") Long id) {
        remove(support.em(), support.currentUser(), support.requireDeletable(View.class, id, "View"));
        return Response.noContent().build();
    }

    /**
     * Deletes the view, with the same cleanup as ViewModule's list delete: local dynamic elements, chart settings, group
     * links. The caller checks the right to delete (the MCP undo of a view the user created needs only manage).
     */
    public static void remove(EntityManager em, ColibriUser user, View view) {
        new SyncUtil(em, user).preRemoveComponent(view, false);
        em.remove(view);
    }

    // --- view-local dynamic elements ---------------------------------------

    @GET
    @Path("/{id}/dynamic-elements")
    @Operation(summary = "List the view's local dynamic elements")
    public List<DynamicElementPayload> listDynamicElements(@PathParam("id") Long id) {
        View view = support.requireReadable(View.class, id, "View");
        return view.getDynamicElements().stream().sorted().map(OlapDtoMapper::dynamicElement).toList();
    }

    @POST
    @Path("/{id}/dynamic-elements")
    @Operation(summary = "Create a view-local dynamic element", description = "Same body as POST /api/olap/dynamic-elements; viewId is taken from the path.")
    public Response createDynamicElement(@PathParam("id") Long id, DynamicElementPayload request) {
        support.requireCreate();
        View view = support.requireReadable(View.class, id, "View");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        DynamicElement de = dynamicElements.createDynamicElement(request, view);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.dynamicElement(de)).build();
    }

    // --- helpers -----------------------------------------------------------

    private static void applyFields(View view, ViewPayload r) {
        if (r.name != null) {
            view.setName(r.name.trim());
        }
        if (r.tags != null) {
            view.setTags(OlapDtoMapper.storedTags(r.tags));
        }
        if (r.title != null) {
            view.setTitle(OlapRestSupport.blankToNull(r.title)); // "" clears, as everywhere in the OLAP API; null leaves it
        }
        if (r.description != null) {
            view.setDescription(OlapRestSupport.blankToNull(r.description));
        }
        if (r.numberFormat != null) {
            view.setNumberFormat(r.numberFormat);
        }
        if (r.language != null) {
            view.setLanguage(OlapRestSupport.blankToNull(r.language));
        }
        if (r.zeroSupMode != null) {
            view.setZeroSupMode(r.zeroSupMode);
        }
        if (r.maxRows != null) {
            if (r.maxRows < 0) {
                throw OlapApiException.badRequest("maxRows must be >= 0");
            }
            view.setMaxRows(r.maxRows);
        }
        if (r.appendRowSum != null) {
            view.setAppendRowSum(r.appendRowSum);
        }
        if (r.breakLines != null) {
            view.setBreakLines(r.breakLines);
        }
        if (r.drillthroughEnabled != null) {
            view.setDrillthroughEnabled(r.drillthroughEnabled);
        }
        if (r.active != null) {
            view.setActive(r.active);
        }
    }

    /** Shared with ViewSettingsEditor.validateName via NamingRules. */
    private void checkName(View view) {
        OlapRestSupport.check(NamingRules.viewName(support.em(), view.getProject().getId(), view.getConnection().getId(), view.getName(), view.getId()),
                "View");
    }

    /** {@code cube} null for a filter view; {@code kept}: the elements the stored layout selected (update). */
    void applyLayout(View view, ViewLayout layout, ICube cube, Set<String> kept) {
        ViewLayouts.checkDynamicElementNames(layout, view.getConnection(), view.getId());
        if (cube != null) {
            ViewLayouts.validateAgainstCube(layout, cube, kept);
        } else {
            ViewLayouts.validateAgainstDatabase(layout, view.getConnection(), kept);
        }
        try {
            view.setComponentXML(XMLUtil.jdomToString(ViewLayouts.toXml(layout, view.getConnection(), view.getId(), support.em()),
                    Format.getPrettyFormat().setOmitDeclaration(true)));
        } catch (IOException e) {
            throw new OlapApiException(Response.Status.INTERNAL_SERVER_ERROR, "Could not serialize layout: " + e.getMessage(), e);
        }
        view.setRows(ViewLayoutCodec.summary(layout.rows));
        view.setColumns(ViewLayoutCodec.summary(layout.columns));
    }

    @GET
    @Path("/{id}/access")
    @Operation(summary = "Get the access of a view", description = "Its viewer groups.")
    public AccessPayload getAccess(@PathParam("id") Long id) {
        View entity = support.requireReadable(View.class, id, "View");
        if (entity instanceof DashboardView) {
            throw OlapApiException.badRequest("View " + id + " is a dashboard widget: who sees it is the dashboard's access (/api/olap/dashboards/{id}/access)");
        }
        return access.read(entity);
    }

    @PUT
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Set the access of a view", description = "viewerGroups replaces the list (active groups by exact name; 400 names "
            + "every unknown one); omitted fields unchanged. "
            + "Needs the manage permission in the OLAP scope, as the KJUB settings panel.")
    public AccessPayload setAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.MANAGE);
        View entity = support.requireReadable(View.class, id, "View");
        if (entity instanceof DashboardView) {
            throw OlapApiException.badRequest("View " + id + " is a dashboard widget: who sees it is the dashboard's access (/api/olap/dashboards/{id}/access)");
        }
        return access.replace(entity, request, "view");
    }

    @PATCH
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change the access of a view", description = "addGroups and removeGroups change the viewer groups"
            + ". Needs the manage permission, as PUT.")
    public AccessPayload changeAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.MANAGE);
        View entity = support.requireReadable(View.class, id, "View");
        if (entity instanceof DashboardView) {
            throw OlapApiException.badRequest("View " + id + " is a dashboard widget: who sees it is the dashboard's access (/api/olap/dashboards/{id}/access)");
        }
        return access.patch(entity, request, "view");
    }
}
