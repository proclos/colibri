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
import java.util.List;
import java.util.function.Function;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.ApiException;
import com.proclos.colibriweb.rest.NameSuggestions;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;

import jakarta.persistence.EntityManager;

/**
 * Connections, Views, dashboards, cubes and dimensions by name or id, as a user may read them in KJUB: the lookups of the
 * client API and the KJUB MCP server (the OLAP API's own resources take ids). What the user may not read is answered like
 * what doesn't exist (404, with the closest readable names); a name several objects have is refused (400).
 * <p>
 * As in KJUB, a connection of a deactivated project is not listed (its OLAP connection isn't loaded: 409 when it is named),
 * and an inactive View or dashboard can be opened, though the lists of Views leave it out.
 */
public final class OlapLookup {

    private final EntityManager em;
    private final ColibriUser user;
    private final ColibriScope scope;

    public OlapLookup(EntityManager em, ColibriUser user, ColibriScope scope) {
        this.em = em;
        this.user = user;
        this.scope = scope;
    }

    /** "project/connection": unique where connection names repeat across projects. */
    public static String qualifiedName(Connection c) {
        return (c.getProject() != null ? c.getProject().getName() + "/" : "") + c.getName();
    }

    /** The active OLAP connections of active projects the user may read. */
    public List<Connection> connections() {
        return allConnections().stream().filter(c -> !ViewReads.isDeactivated(c.getProject())).toList();
    }

    private List<Connection> allConnections() {
        return em.createQuery("from Connection c where c.type in :types and c.active = true order by lower(c.name)", Connection.class)
                .setParameter("types", Connection.olapTypes()).getResultList().stream().filter(c -> AccessUtil.hasAccess(user, c, scope)).toList();
    }

    /** A readable connection by id, "project/connection", or its name alone where only one has it. */
    public Connection connection(String ref) {
        List<Connection> all = allConnections();
        List<Connection> readable = all.stream().filter(c -> !ViewReads.isDeactivated(c.getProject())).toList();
        List<Connection> found = connections(readable, ref);
        if (found.isEmpty()) {
            connections(all, ref).stream().findFirst().ifPresent(c -> ViewReads.requireActiveProject(c.getProject(), "Connection '" + qualifiedName(c) + "'"));
            throw OlapApiException.notFound("Connection", "'" + ref + "'",
                    NameSuggestions.didYouMean(ref, readable.stream().map(OlapLookup::qualifiedName).toList())).code("database_not_found");
        }
        if (found.size() > 1) {
            throw OlapApiException.badRequest("'" + ref + "' names several connections ("
                    + String.join(", ", found.stream().map(OlapLookup::qualifiedName).toList()) + "): use project/connection").code("database_ambiguous");
        }
        return found.get(0);
    }

    private static List<Connection> connections(List<Connection> connections, String ref) {
        List<Connection> found = by(connections, ref, c -> String.valueOf(c.getId()));
        if (found.isEmpty()) {
            found = by(connections, ref, OlapLookup::qualifiedName);
        }
        return found.isEmpty() ? by(connections, ref, Connection::getName) : found;
    }

    /** The active standalone Views (not dashboards') of a connection the user may open, by name. */
    public List<View> views(Connection c) {
        return allViews(c).stream().filter(v -> !Boolean.FALSE.equals(v.getActive())).toList();
    }

    private List<View> allViews(Connection c) {
        return em.createQuery("from View v where type(v) = View and v.connection.id = :c order by lower(v.name)", View.class)
                .setParameter("c", c.getId()).getResultList().stream().filter(v -> AccessUtil.hasAccess(user, v, scope)).toList();
    }

    /**
     * A standalone View by id or name (of several with the name the active one), with {@code dashboardViews} also a
     * dashboard's View by its id (its name is generated), readable where its dashboard is.
     */
    public View view(Connection c, String ref, boolean dashboardViews) {
        List<View> all = allViews(c);
        List<View> found = by(all, ref, v -> String.valueOf(v.getId()));
        if (found.isEmpty()) {
            found = by(all, ref, View::getName);
            List<View> active = found.stream().filter(v -> !Boolean.FALSE.equals(v.getActive())).toList();
            found = active.isEmpty() ? found : active;
        }
        if (found.isEmpty() && dashboardViews) {
            DashboardView dv = dashboardView(c, ref);
            if (dv != null) {
                return dv;
            }
        }
        if (found.isEmpty()) {
            throw OlapApiException.notFound("View", "'" + ref + "' of " + qualifiedName(c), NameSuggestions.didYouMean(ref, all.stream().map(View::getName).toList()))
                    .code("view_not_found");
        }
        if (found.size() > 1) {
            throw several("View", ref, found.stream().map(v -> String.valueOf(v.getId())).toList()).code("view_ambiguous");
        }
        return found.get(0);
    }

    private DashboardView dashboardView(Connection c, String ref) {
        if (ref == null || !ref.trim().matches("\\d{1,18}")) {
            return null;
        }
        DashboardView dv = em.find(DashboardView.class, Long.valueOf(ref.trim()));
        return dv != null && dv.getConnection() != null && c.getId().equals(dv.getConnection().getId()) && dv.getDashboard() != null
                && AccessUtil.hasAccess(user, dv.getDashboard(), scope) ? dv : null;
    }

    /** The dashboards of a connection the user may open, inactive ones included, by name. */
    public List<Dashboard> dashboards(Connection c) {
        return em.createQuery("from Dashboard d where d.connection.id = :c order by lower(d.name)", Dashboard.class).setParameter("c", c.getId())
                .getResultList().stream().filter(d -> AccessUtil.hasAccess(user, d, scope)).toList();
    }

    /** A dashboard by id or name. */
    public Dashboard dashboard(Connection c, String ref) {
        List<Dashboard> all = dashboards(c);
        List<Dashboard> found = by(all, ref, d -> String.valueOf(d.getId()));
        if (found.isEmpty()) {
            found = by(all, ref, Dashboard::getName);
        }
        if (found.isEmpty()) {
            throw OlapApiException.notFound("Dashboard", "'" + ref + "' of " + qualifiedName(c),
                    NameSuggestions.didYouMean(ref, all.stream().map(Dashboard::getName).toList())).code("dashboard_not_found");
        }
        if (found.size() > 1) {
            throw several("Dashboard", ref, found.stream().map(d -> String.valueOf(d.getId())).toList()).code("dashboard_ambiguous");
        }
        return found.get(0);
    }

    /** A normal cube (no attribute or system cube) by id or name. */
    public static ICube cube(IDatabase database, String ref) {
        List<ICube> cubes = cubes(database);
        List<ICube> found = by(cubes, ref, ICube::getName);
        if (found.isEmpty()) {
            found = by(cubes, ref, k -> String.valueOf(k.getId()));
        }
        if (found.isEmpty()) {
            throw OlapApiException.notFound("Cube", "'" + ref + "'", "; the cubes: " + String.join(", ", cubes.stream().map(ICube::getName).toList()))
                    .code("cube_not_found");
        }
        return found.get(0);
    }

    public static List<ICube> cubes(IDatabase database) {
        List<ICube> cubes = new ArrayList<>();
        for (ICube k : database.getCubes()) {
            if (ICube.CubeType.CUBE_NORMAL.equals(k.getType())) {
                cubes.add(k);
            }
        }
        return cubes;
    }

    /** A normal dimension (no attribute or system dimension) by id or name. */
    public static IDimension dimension(IDatabase database, String ref) {
        List<IDimension> dimensions = new ArrayList<>();
        for (IDimension d : database.getDimensions()) {
            if (IDimension.DimensionType.DIMENSION_NORMAL.equals(d.getType())) {
                dimensions.add(d);
            }
        }
        List<IDimension> found = by(dimensions, ref, IDimension::getName);
        if (found.isEmpty()) {
            found = by(dimensions, ref, d -> String.valueOf(d.getId()));
        }
        if (found.isEmpty()) {
            throw OlapApiException.notFound("Dimension", "'" + ref + "'",
                    NameSuggestions.didYouMean(ref, dimensions.stream().map(IDimension::getName).toList())).code("dimension_not_found");
        }
        return found.get(0);
    }

    private static ApiException several(String what, String ref, List<String> ids) {
        return OlapApiException.badRequest(what + " name '" + ref + "' is used several times (ids " + String.join(", ", ids) + "): use the id");
    }

    private static <T> List<T> by(List<T> all, String ref, Function<T, String> key) {
        return ref == null ? List.of() : all.stream().filter(t -> ref.equals(key.apply(t)) || ref.trim().equals(key.apply(t))).toList();
    }
}
