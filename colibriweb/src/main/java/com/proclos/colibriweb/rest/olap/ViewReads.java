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
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DashboardView.DashboardViewType;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.EmptyDimensionException;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapQueryService;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.OlapReadCancelledException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * The one way the APIs run Views and dashboards (since 2026-12-24): the OLAP API, the client API and the KJUB MCP server
 * look up the object and check that the caller may read it, this class does the rest: what can't be run is refused, the
 * read is registered with the API time limit ({@link ApiReads}), and every failure becomes an {@link ApiException}, which
 * each API answers in its format. The callers only turn the result into JSON or text.
 * <p>
 * Call it outside a transaction: the View loader reads the dimensions on worker threads (see {@link DataResource}).
 */
@ApplicationScoped
public class ViewReads {

    private static final Logger log = LogManager.getLogger(ViewReads.class);

    @Inject
    ApiReads apiReads;

    @Inject
    OlapQueryService queryService;

    @Inject
    EntityManager em;

    /** Who reads and through which API; {@code portalRole}: the portal group the read runs as, null for the user's own access rules. */
    public record Caller(OlapReadRegistry.Source source, ColibriUser user, ColibriGroup portalRole) {

        public Caller(OlapReadRegistry.Source source, ColibriUser user) {
            this(source, user, null);
        }
    }

    /**
     * What a read of a View may choose: filter overrides (dimension -> element name, a time span or a list, see
     * {@link OlapQueryService}), the rows of a page (null: the View's own limit) and the rows skipped before it.
     */
    public record Options(Map<String, String> filters, Integer maxRows, Integer offset) {
    }

    /** A computed View with the cube it reads. */
    public record Answer(ICube cube, OlapQueryService.Result result, int offset) {
    }

    /** Runs a saved View, standalone or a dashboard's. */
    public Answer view(Caller caller, View view, Options options) {
        String name = "View " + view.getId();
        if (view instanceof DashboardView fv && DashboardViewType.FILTER.equals(fv.getViewType())) {
            // a dashboard's filter view holds the selections the dashboard's other views take over, no data of its own
            // (before 2026-10-23 the query failed: 502 with "name is null")
            throw OlapApiException.badRequest(name + " is the filter view of dashboard '" + (fv.getDashboard() != null ? fv.getDashboard().getName() : "?")
                    + "': it has no data of its own; run the dashboard's other views (its selections apply to them)");
        }
        if (view.getComponentXML() == null || view.getComponentXML().isBlank()) {
            throw OlapApiException.badRequest(name + " has no layout yet").code("view_empty");
        }
        requireActiveProject(view.getProject(), name);
        int offset = offset(options);
        ICube cube = ViewLayouts.requireCube(view.getConnection(), view.getType());
        Element xml;
        try {
            xml = XMLUtil.stringTojdom(view.getComponentXML());
        } catch (Exception e) {
            throw OlapApiException.badRequest("Stored layout of view " + view.getId() + " is unreadable: " + e.getMessage()).code("view_unreadable");
        }
        int maxRows = options.maxRows() != null ? options.maxRows() : view.getMaxRows() != null ? view.getMaxRows() : 0;
        var settings = new OlapQueryService.Settings(view.getViewFormat(), view.getLocale(), view.getZeroSupMode(), maxRows, offset);
        return run(caller, view.getConnection(), cube, xml, view.getId(), options, settings, view.getProject(), "view " + view.getId() + " " + view.getName());
    }

    /**
     * Runs a layout that is not saved. It must place every dimension of the cube; {@code localsOf}: the View (readable by the
     * caller) whose own dynamic elements it may use too, or null. Number format, language and zero suppression: null for the defaults.
     */
    public Answer layout(Caller caller, Connection connection, String cubeName, ViewLayout layout, View localsOf, String numberFormat, String language,
            ZeroSupMode zeroSupMode, Options options) {
        // before any work on the OLAP engine: such a query ran dev out of memory
        ViewLayouts.requireSelectionLimit(ViewLayouts.dimensions(layout), ViewLayouts.maxSelectedElements());
        requireActiveProject(connection.getProject(), "Connection " + connection.getId());
        int offset = offset(options);
        ICube cube = ViewLayouts.requireCube(connection, cubeName);
        Long viewId = localsOf != null ? localsOf.getId() : null;
        ViewLayouts.requireKnownDynamicElements(layout, connection, viewId);
        ViewLayouts.validateAgainstCube(layout, cube);
        ViewLayouts.requireAllDimensions(layout, cube);
        Element xml = ViewLayouts.toXml(layout, connection, viewId, em);
        var settings = new OlapQueryService.Settings(ViewFormats.getInstance().getCellFormat(numberFormat), LocaleUtil.getInstance().getLocale(language),
                zeroSupMode != null ? zeroSupMode : ZeroSupMode.NONE, options.maxRows() != null ? options.maxRows() : 0, offset);
        return run(caller, connection, cube, xml, viewId, options, settings, connection.getProject(), "unsaved view");
    }

    /**
     * Computes a dashboard ({@link DashboardData}): {@code selections} are the clicks on its selection widgets, {@code rows}
     * the rows and labels per widget. One read for all widgets: they share its time limit, and cancelling it stops them.
     */
    public DashboardData.Result dashboard(Caller caller, Dashboard d, Map<String, List<String>> selections, int rows) {
        requireActiveProject(d.getProject(), "Dashboard " + d.getId());
        if (d.getConnection() == null) {
            throw OlapApiException.badRequest("Dashboard " + d.getId() + " has no connection");
        }
        return read(caller, d.getProject(), "dashboard " + d.getId() + " " + d.getName(), null,
                control -> DashboardData.compute(d, caller.user(), selections, rows, control));
    }

    private Answer run(Caller caller, Connection connection, ICube cube, Element xml, Long viewId, Options options, OlapQueryService.Settings settings,
            Project project, String target) {
        OlapQueryService.Result result = read(caller, project, target, cube.getName(),
                control -> queryService.run(connection, cube, xml, viewId, caller.user(), caller.portalRole(), options.filters(), settings, control));
        return new Answer(cube, result, settings.offset());
    }

    /** A registered read ({@link ApiReads#run}) with its failures as API errors. */
    private <T> T read(Caller caller, Project project, String target, String cube, ApiReads.Work<T, Exception> work) {
        try {
            return apiReads.run(caller.source(), caller.user().getUsername(), project != null ? project.getName() : null, target, cube, work);
        } catch (OlapReadCancelledException e) {
            throw OlapApiException.readStopped(ApiReads.message(e));
        } catch (ComponentRuntimeException | EmptyDimensionException e) {
            // EmptyDimension: the caller's access rules may leave nothing of a filter dimension
            throw OlapApiException.badRequest(e.getMessage()).code("view_failed");
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error(caller.source().getLabel() + ": " + target + " failed: " + Errors.describe(e), e);
            throw OlapApiException.olapUnavailable("The read of " + target + " failed: " + Errors.describe(e), e);
        }
    }

    private static int offset(Options options) {
        if (options.offset() != null && options.offset() < 0) {
            throw OlapApiException.badRequest("offset must be at least 0");
        }
        return options.offset() != null ? options.offset() : 0;
    }

    public static boolean isDeactivated(Project project) {
        return project != null && Boolean.FALSE.equals(project.getActive());
    }

    /**
     * 409 for an object of a deactivated project: its connections aren't loaded (until 2026-11-17 this was a 502 "OLAP server
     * not reachable for connection …: Project … not found").
     */
    public static void requireActiveProject(Project project, String what) {
        if (isDeactivated(project)) {
            throw OlapApiException.conflict(what + " belongs to project '" + project.getName() + "', which is deactivated").code("project_deactivated");
        }
    }
}
