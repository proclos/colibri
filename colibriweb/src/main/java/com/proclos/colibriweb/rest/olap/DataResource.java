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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.extension.PortalGroups;
import com.proclos.colibriweb.olap.ApiReads;
import com.proclos.colibriweb.olap.OlapQueryService;
import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CellResult;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CellsRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CubeQueryRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.DashboardDataRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.DataResult;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.MemberResult;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.QueryRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.RankRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.RowResult;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.ValuesRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.ViewDataRequest;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ICube;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * OLAP data reads. The query language is the view definition: a saved view ({@code /views/{id}}) or an
 * ad-hoc layout of the same shape ({@code /query}), run through {@link ViewReads} and {@link OlapQueryService}, i.e.
 * exactly like the JSF view editor and like the client API and the MCP server. Behind the API's door (a KJUB role, application.properties). Without a portal role a read runs
 * as the caller: the view or connection readable in KJUB, the caller's dimension access rules applied (ViewLoader),
 * as KJUB shows it. With one, it must be a group the caller may select in the portal
 * ({@link PortalGroups#availableGroups}), drives the restrictions, and only views and connections of dashboards that
 * portal role sees are allowed. The raw reads ({@code /cells}, {@code /cube-query}) bypass all view semantics and
 * restrictions and need the KJUB admin role.
 * <p>
 * Deliberately not {@code @Transactional}: it only reads, and {@code ViewLoader} loads dimensions on the IO pool,
 * whose threads lazy-load entity relations -- impossible from a session bound to this thread's transaction
 * ("Enlisted connection used without active transaction"). Outside a transaction it works like the JSF editor.
 */
@Path("/api/olap/data")
@Tag(name = "OLAP data")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class DataResource {

    private static final Logger log = LogManager.getLogger(DataResource.class);

    @Inject
    OlapRestSupport support;

    @Inject
    PortalGroups portalAccess;

    @Inject
    ViewReads viewReads;

    @Inject
    ApiReads apiReads;

    @Inject
    ElementRanking ranking;

    @Inject
    CubeReads reads;

    @POST
    @Path("/views/{id}")
    @Operation(summary = "Run a saved view", description = "Optionally with filter overrides, a row limit and an offset (paging: while truncated, read on with offset + count). Without portalRole it runs as "
            + "the caller, with their dimension access rules, as KJUB shows it; with portalRole as that portal group (its dashboards' views).")
    public DataResult runView(@PathParam("id") Long id, ViewDataRequest request) {
        ViewDataRequest r = request != null ? request : new ViewDataRequest();
        ColibriGroup role = actAs(r.portalRole);
        View view = support.find(View.class, id, "View");
        if (role == null || isAdmin()) {
            if (!support.canRead(view)) {
                throw OlapApiException.forbidden("Not authorized for View " + id);
            }
        } else if (!(view instanceof DashboardView dv) || dv.getDashboard() == null || !portalDashboards(role).contains(dv.getDashboard())) {
            throw OlapApiException.forbidden("View " + id + " is not part of a dashboard portal role '" + role.getName() + "' sees");
        }
        return payload(viewReads.view(new ViewReads.Caller(OlapReadRegistry.Source.REST, support.currentUser(), role), view, options(r)), r);
    }

    @POST
    @Path("/dashboards/{id}")
    @Operation(summary = "Compute a dashboard", description = "Every widget as a reader sees it: the filter bar's defaults and, with "
            + "selections, the clicks on selection widgets (dimension -> element names), as the dashboard applies them (each selection "
            + "filters the other widgets and the selection widgets after it). Per widget what it draws: a chart's labels and series "
            + "(the Rest and the compression included), a table's rows, KPI cards, ranking and event list entries, or no data; plus "
            + "warnings (a widget hidden by minRows, two selection widgets on one dimension). Runs as the caller, with their "
            + "dimension access rules.")
    public DashboardData.Result runDashboard(@PathParam("id") Long id, DashboardDataRequest request) {
        DashboardDataRequest r = request != null ? request : new DashboardDataRequest();
        Dashboard d = support.find(Dashboard.class, id, "Dashboard");
        if (!support.canRead(d)) {
            throw OlapApiException.forbidden("Not authorized for Dashboard " + id);
        }
        int rows = r.rows == null || r.rows <= 0 ? 20 : Math.min(r.rows, 500);
        return viewReads.dashboard(new ViewReads.Caller(OlapReadRegistry.Source.REST, support.currentUser()), d, r.selections, rows);
    }

    @POST
    @Path("/query")
    @Operation(summary = "Run an ad-hoc view", description = "connectionId, cube and layout (the layout schema of a saved view) required; "
            + "the layout must place every cube dimension; with viewId it may use that view's own dynamic elements too. Without portalRole it runs as the caller "
            + "(the connection's project readable, their dimension access rules); with portalRole as that portal group.")
    public DataResult query(QueryRequest request) {
        if (request == null || request.layout == null || request.cube == null || request.cube.isBlank()) {
            throw OlapApiException.badRequest("connectionId, cube and layout are required");
        }
        ColibriGroup role = actAs(request.portalRole);
        Connection connection = support.find(Connection.class, request.connectionId, "Connection");
        if (!connection.isOlap()) {
            throw OlapApiException.badRequest("Connection " + connection.getId() + " is not an OLAP connection");
        }
        if (role == null || isAdmin()) {
            if (!support.canRead(connection)) {
                throw OlapApiException.forbidden("Not authorized for Connection " + connection.getId());
            }
        } else if (portalDashboards(role).stream().flatMap(d -> d.getViews().stream())
                .noneMatch(v -> Objects.equals(OlapRestSupport.idOf(v.getConnection()), connection.getId()))) {
            throw OlapApiException.forbidden("Connection " + connection.getId() + " is not used by a dashboard portal role '" + role.getName() + "' sees");
        }
        View localsOf = localDynamicElementsView(request, connection, role);
        return payload(viewReads.layout(new ViewReads.Caller(OlapReadRegistry.Source.REST, support.currentUser(), role), connection, request.cube, request.layout,
                localsOf, request.numberFormat, request.language, request.zeroSupMode, options(request)), request);
    }

    /**
     * The view whose own dynamic elements an ad-hoc layout may use ({@code viewId}): on the query's connection and readable
     * by the caller (as a portal role: part of one of its dashboards); null without one.
     */
    private View localDynamicElementsView(QueryRequest request, Connection connection, ColibriGroup role) {
        if (request.viewId == null) {
            return null;
        }
        View view = support.find(View.class, request.viewId, "View");
        if (!Objects.equals(OlapRestSupport.idOf(view.getConnection()), connection.getId())) {
            throw OlapApiException.badRequest("View " + view.getId() + " is not on connection " + connection.getId() + ": its dynamic elements don't apply");
        }
        if (role == null || isAdmin()) {
            if (!support.canRead(view)) {
                throw OlapApiException.forbidden("Not authorized for View " + view.getId());
            }
        } else if (!(view instanceof DashboardView dv) || dv.getDashboard() == null || !portalDashboards(role).contains(dv.getDashboard())) {
            throw OlapApiException.forbidden("View " + view.getId() + " is not part of a dashboard portal role '" + role.getName() + "' sees");
        }
        return view;
    }

    @POST
    @Path("/rank")
    @Operation(summary = "Rank elements by a value", description = "The largest (or smallest) elements below a parent, for one slice of the cube, in one read: "
            + "connectionId, cube and dimension required, measure for a cube with a dimension of type MEASURE. Runs as the caller, with their dimension "
            + "access rules. The same ranking as the KJUB MCP server's rank_elements.")
    public ElementRanking.Result rank(RankRequest request) {
        if (request == null || request.cube == null || request.cube.isBlank() || request.dimension == null || request.dimension.isBlank()) {
            throw OlapApiException.badRequest("connectionId, cube and dimension are required");
        }
        int limit = request.limit == null ? 10 : request.limit;
        if (limit < 1 || limit > MAX_RANKED) {
            throw OlapApiException.badRequest("limit must be from 1 to " + MAX_RANKED);
        }
        return ranking.rank(OlapReadRegistry.Source.REST, "/data/rank", support.currentUser(), activeConnection(request.connectionId),
                new ElementRanking.Request(request.cube, request.dimension, request.parent, request.measure, request.select, limit,
                        Boolean.TRUE.equals(request.smallest), request.depth == null ? 1 : request.depth));
    }

    private static final int MAX_RANKED = 1000;

    @POST
    @Path("/values")
    @Operation(summary = "Read values of chosen elements", description = "Every combination of the elements in select (dimension -> element names) is one cell; a dimension left out takes its "
            + "single top element. As the caller, with their dimension access rules and as KJUB computes them (dynamic elements too), unlike the raw cells. The same as the KJUB MCP server's query_cells.")
    public CubeReads.Cells values(ValuesRequest request) {
        if (request == null || request.cube == null || request.cube.isBlank()) {
            throw OlapApiException.badRequest("connectionId and cube are required");
        }
        Connection connection = activeConnection(request.connectionId);
        return reads.cells(OlapReadRegistry.Source.REST, "/data/values", support.currentUser(), connection, request.cube,
                request.select == null ? Map.of() : request.select, MAX_VALUES);
    }

    private static final int MAX_VALUES = 100_000;

    @POST
    @Path("/cells")
    @Operation(summary = "Read raw cells (KJUB admin role)", description = "The cartesian product of the given elements per dimension (every dimension "
            + "given); consolidated elements are aggregated by the OLAP engine, rules apply. No view semantics, no portal restrictions. "
            + "The same streamed answer as the cube query: cube, dimensions, cells (path, value), count and truncated last; limit optional.")
    public Response cells(CellsRequest request) {
        if (!isAdmin()) {
            throw OlapApiException.forbidden("Raw cell reads need the role " + support.scope().getAdminRole());
        }
        if (request == null || request.area == null || request.cube == null || request.cube.isBlank()) {
            throw OlapApiException.badRequest("connectionId, cube and area are required");
        }
        Connection connection = activeConnection(request.connectionId);
        ICube cube = ViewLayouts.requireCube(connection, request.cube);
        CubeQuery.Plan plan;
        try {
            plan = CubeQuery.cells(cube, request);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Cell read failed: " + e.getMessage(), e);
        }
        return stream(connection, plan, "/data/cells");
    }

    @POST
    @Path("/cube-query")
    @Operation(summary = "Ad-hoc cube read with extract filters (KJUB admin role)", description = "A cube extract's query without an ETL project: "
            + "'query' is the XML of a cube extract (the whole extract, its <query>, or <dimension> elements with conditions in the dimension "
            + "extract notation), 'filters' adds dimension -> filter XML. Dimensions without a filter follow defaultMode (onlyBases by default: "
            + "base cells only, as an extract). Options: useRules, ignoreEmptyCells, cellType, limit; they win over the query's attributes. "
            + "The same CubeFilter as the cube extract selects the cells; they are streamed (path, value), count and truncated last. "
            + "No view semantics, no portal restrictions. Within the API read limit; cancellable in the OLAP explorer.")
    public Response cubeQuery(CubeQueryRequest request) {
        if (!isAdmin()) {
            throw OlapApiException.forbidden("Ad-hoc cube reads need the role " + support.scope().getAdminRole());
        }
        if (request == null) {
            throw OlapApiException.badRequest("connectionId is required");
        }
        Connection connection = activeConnection(request.connectionId);
        org.jdom2.Element query = CubeQuery.query(request.query);
        ICube cube = ViewLayouts.requireCube(connection, CubeQuery.cubeName(request, query));
        CubeQuery.Plan plan;
        try {
            plan = CubeQuery.plan(cube, query, request);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Cube read failed: " + e.getMessage(), e);
        }
        return stream(connection, plan, "/data/cube-query");
    }

    /**
     * A connection the caller may read, of an active project: a deactivated project's connections aren't loaded (before
     * 2026-11-20 a cube read on one answered 502 "OLAP server not reachable … Project … not found").
     */
    private Connection activeConnection(Long id) {
        if (id == null) {
            throw OlapApiException.badRequest("connectionId is required");
        }
        Connection connection = support.requireReadable(Connection.class, id, "Connection");
        ViewReads.requireActiveProject(connection.getProject(), "Connection " + id);
        return connection;
    }

    /** The cells of a plan, streamed within the API read limit and cancellable in the OLAP explorer. */
    private Response stream(Connection connection, CubeQuery.Plan plan, String target) {
        ICube cube = plan.cube();
        String user = support.currentUser().getUsername();
        String project = connection.getProject() != null ? connection.getProject().getName() : null;
        com.proclos.colibriweb.olap.transfer.OlapTransferTarget.noteAccess(cube);
        StreamingOutput body = out -> {
            try (com.fasterxml.jackson.core.JsonGenerator json = JSON.createGenerator(out)) {
                apiReads.run(OlapReadRegistry.Source.REST, user, project, target, cube.getName(), control -> {
                    CubeQuery.write(json, plan, control);
                    return null;
                });
            } catch (OlapReadCancelledException e) {
                log.info("Cube read " + target + " of " + cube.getName() + " stopped: " + ApiReads.message(e));
                throw new java.io.IOException(ApiReads.message(e), e);
            } catch (java.io.IOException e) {
                throw e;
            } catch (Exception e) {
                throw new java.io.IOException("Cube read failed: " + e.getMessage(), e);
            }
        };
        return Response.ok(body, MediaType.APPLICATION_JSON).build();
    }

    private static final com.fasterxml.jackson.core.JsonFactory JSON = new com.fasterxml.jackson.core.JsonFactory();

    private static ViewReads.Options options(ViewDataRequest r) {
        return new ViewReads.Options(r.filters, r.maxRows, r.offset);
    }

    /**
     * The KJUB scope's admin role ({@code viewadmin}; until 2026-12-03 the API's own role {@code olapadmin}): raw reads,
     * any portal group. A KJUB admin sees every object and can change every access rule, so raw reads give it nothing new.
     */
    private boolean isAdmin() {
        return support.currentUser().hasRole(support.scope().getAdminRole());
    }

    /**
     * The portal role the query runs as (handed to the query for the restrictions), by group id or name; null for none:
     * then it runs as the caller, with their dimension access rules (ViewLoader), as KJUB does. A named group must be one
     * the caller may select in the portal; a KJUB admin may name any active group.
     */
    private ColibriGroup actAs(String portalRole) {
        ColibriUser user = support.currentUser();
        if (portalRole == null || portalRole.isBlank()) {
            return null;
        }
        List<ColibriGroup> allowed = isAdmin() ? portalAccess.availableGroups(user, true) : portalAccess.availableGroups(user);
        ColibriGroup group = allowed.stream().filter(g -> portalRole.equals(String.valueOf(g.getId())) || portalRole.equalsIgnoreCase(g.getName()))
                .findFirst().orElseThrow(() -> OlapApiException.forbidden("Portal role '" + portalRole + "' is not available to " + user.getUsername()));
        group.initialize(0); // reads the members' ids, which the calculation threads use
        return group;
    }

    private List<Dashboard> portalDashboards(ColibriGroup role) {
        return portalAccess.dashboards(role);
    }

    private static DataResult payload(ViewReads.Answer answer, ViewDataRequest request) {
        DataResult out = toPayload(answer.cube().getName(), answer.result(), "records".equalsIgnoreCase(request.format));
        out.offset = answer.offset();
        return out;
    }

    static DataResult toPayload(String cube, OlapQueryService.Result result, boolean records) {
        DataResult out = new DataResult();
        out.cube = cube;
        out.rowDimensions = result.rowDimensions();
        out.rowHeaders = result.rowHeaders();
        out.columnDimensions = result.columnDimensions();
        // filled: the blanks of merged header cells and of repeated row members are display only; with them, records of
        // a layout with two column dimensions had colliding keys (" / Anzahl" for every Anzahl column, the last one won)
        out.columns = result.filledColumnHeaders();
        List<OlapQueryService.Row> rows = result.filledRows();
        out.truncated = result.truncated();
        out.count = rows.size();
        if (records) {
            List<String> keys = recordKeys(out.rowHeaders, out.columns);
            out.records = new ArrayList<>();
            for (OlapQueryService.Row row : rows) {
                Map<String, Object> record = new LinkedHashMap<>();
                for (int i = 0; i < row.members().size() && i < out.rowHeaders.size(); i++) {
                    record.put(keys.get(i), row.members().get(i).label());
                }
                for (int i = 0; i < row.cells().size() && i < out.columns.size(); i++) {
                    OlapQueryService.Cell c = row.cells().get(i);
                    record.put(keys.get(out.rowHeaders.size() + i), c.value() != null ? c.value() : c.formatted());
                }
                out.records.add(record);
            }
        } else {
            out.rows = new ArrayList<>();
            for (OlapQueryService.Row row : rows) {
                RowResult r = new RowResult();
                r.members = row.members().stream().map(m -> {
                    MemberResult mr = new MemberResult();
                    mr.dimension = m.dimension();
                    mr.name = m.name();
                    mr.label = m.label();
                    mr.id = m.id();
                    mr.level = m.level();
                    mr.leaf = m.leaf();
                    return mr;
                }).toList();
                r.cells = row.cells().stream().map(c -> {
                    CellResult cr = new CellResult();
                    cr.value = c.value();
                    cr.formatted = c.formatted();
                    return cr;
                }).toList();
                out.rows.add(r);
            }
        }
        return out;
    }

    /**
     * The keys of a record: the row headers, then per column its headers joined with " / ". A key used before (a column
     * header equal to a row header, or the same tuple twice) gets " (2)", " (3)" …, so that no value overwrites another.
     */
    static List<String> recordKeys(List<String> rowHeaders, List<List<String>> columns) {
        List<String> keys = new ArrayList<>();
        java.util.Set<String> used = new java.util.HashSet<>();
        java.util.stream.Stream.concat(rowHeaders.stream(), columns.stream().map(h -> String.join(" / ", h))).forEach(key -> {
            String unique = key;
            for (int n = 2; !used.add(unique); n++) {
                unique = key + " (" + n + ")";
            }
            keys.add(unique);
        });
        return keys;
    }
}
