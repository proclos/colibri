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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DashboardView;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;

/**
 * Moves a View to another OLAP connection of its project (PUT /api/olap/views/{id} with connectionId): its own dynamic
 * elements go to the same-named dimensions of the new connection, and its layout is made one of the new connection.
 * Before 2026-12-15 the connection could not be changed: moving the price Views to Auslastung313 needed copies.
 */
final class ViewMove {

    private final OlapRestSupport support;
    private final View view;
    private final Connection source;
    private final Connection target;
    private final ICube cube;
    private final List<String> notes = new ArrayList<>();

    ViewMove(OlapRestSupport support, View view, Long connectionId) {
        this.support = support;
        this.view = view;
        if (view instanceof DashboardView) {
            throw OlapApiException.badRequest("View " + view.getId() + " belongs to a dashboard: it moves with its dashboard (POST "
                    + "/api/olap/dashboards/xml with the dashboard's XML, its project and the new connectionId)");
        }
        this.source = view.getConnection();
        this.target = support.requireReadable(Connection.class, connectionId, "Connection");
        if (!target.isOlap() || !Objects.equals(OlapRestSupport.idOf(target.getProject()), OlapRestSupport.idOf(view.getProject()))) {
            throw OlapApiException.badRequest("Connection " + connectionId + " is not an OLAP connection of the View's project "
                    + OlapRestSupport.idOf(view.getProject()));
        }
        this.cube = view.getType() != null ? ViewLayouts.requireCube(target, view.getType()) : null;
    }

    /** What the move left out, for the answer. */
    List<String> notes() {
        return notes.isEmpty() ? null : notes;
    }

    /**
     * Moves the View and returns {@code layout} made for the new connection (null stays null): the dimensions the new
     * cube lacks are left out, synthetic attributes are found again by name.
     */
    ViewLayout apply(ViewLayout layout) {
        Set<String> dimensions = dimensionNames();
        if (layout != null) {
            leaveOut(layout, dimensions, where(), notes);
            List<String> attributes = missingSyntheticAttributes(layout, source, target);
            if (!attributes.isEmpty()) {
                throw OlapApiException.badRequest("Connection " + target.getName() + " lacks the synthetic attributes the layout shows: "
                        + String.join(", ", attributes) + " (POST /api/olap/connections/{id}/clone copies a connection with them, or "
                        + "create them with POST /api/olap/dimensions/{id}/synthetic-attributes)");
            }
            List<String> elements = missingGlobalDynamicElements(layout, source, target, view.getId());
            if (!elements.isEmpty()) {
                throw OlapApiException.badRequest("Connection " + target.getName() + " lacks the global dynamic elements the layout selects: "
                        + String.join(", ", elements) + " (POST /api/olap/connections/{id}/clone copies a connection with them, or "
                        + "create them with POST /api/olap/dynamic-elements)");
            }
        }
        moveDynamicElements(dimensions);
        view.setConnection(target);
        return layout;
    }

    private String where() {
        return cube != null ? "cube " + cube.getName() + " of connection " + target.getName() : "database " + target.getDatabaseName();
    }

    private Set<String> dimensionNames() {
        try {
            IDimension[] dims = cube != null ? cube.getDimensions() : ViewLayouts.requireDatabase(target).getDimensions(false);
            Set<String> names = new HashSet<>();
            for (IDimension d : dims) {
                names.add(d.getName());
            }
            return names;
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP server not reachable for connection " + target.getName() + ": " + e.getMessage(), e);
        }
    }

    /** Takes the dimensions out of the layout that are not in {@code dimensions}, each noted. */
    static void leaveOut(ViewLayout layout, Set<String> dimensions, String where, List<String> notes) {
        for (List<AxisDimension> axis : Arrays.asList(layout.rows, layout.columns, layout.filters, layout.unused)) {
            if (axis != null) {
                axis.removeIf(ad -> {
                    boolean gone = ad != null && !dimensions.contains(ad.dimension);
                    if (gone) {
                        notes.add("dimension " + ad.dimension + ": not in " + where + ", left out");
                    }
                    return gone;
                });
            }
        }
    }

    /**
     * The synthetic attributes the layout shows that {@code target} lacks, as dimension/attribute; the layout's attribute
     * ids are cleared, to be found again by name on write (ViewLayouts.toXml).
     */
    static List<String> missingSyntheticAttributes(ViewLayout layout, Connection source, Connection target) {
        List<String> missing = new ArrayList<>();
        for (AxisDimension ad : ViewLayouts.dimensions(layout)) {
            if (ad == null || ad.attribute == null) {
                continue;
            }
            boolean synthetic = ad.attributeId != null || hasSynthetic(source, ad.dimension, ad.attribute);
            ad.attributeId = null;
            if (synthetic && !hasSynthetic(target, ad.dimension, ad.attribute)) {
                missing.add(ad.dimension + "/" + ad.attribute);
            }
        }
        return missing;
    }

    private static boolean hasSynthetic(Connection connection, String dimension, String attribute) {
        ManagedDimension md = connection.getDimensionByName(dimension, false);
        return md != null && md.getSyntheticAttributes().stream().map(ManagedAttribute::getName).anyMatch(attribute::equals);
    }

    /**
     * The global dynamic elements the layout selects that {@code source} has and {@code target} lacks, as dimension/tree
     * name; names that resolved nowhere before (stale ones, skipped by the loader) are not counted.
     */
    static List<String> missingGlobalDynamicElements(ViewLayout layout, Connection source, Connection target, Long viewId) {
        Set<String> before = new HashSet<>();
        for (String[] u : ViewLayouts.unknownDynamicElementNames(layout, source, viewId)) {
            before.add(u[0] + "/" + u[1]);
        }
        List<String> missing = new ArrayList<>();
        for (AxisDimension ad : ViewLayouts.dimensions(layout)) {
            if (ad == null || ad.selectedElements == null) {
                continue;
            }
            ManagedDimension md = target.getDimensionByName(ad.dimension, false);
            for (var se : ad.selectedElements) {
                if (se == null || se.path == null || se.path.isEmpty() || !se.path.get(0).startsWith(com.proclos.etl.core.util.DimensionMetadataUtil.DYNPREFIX)) {
                    continue; // the View's own ones go along
                }
                String name = se.path.get(0);
                boolean there = md != null && md.getGlobalDynamicElements().stream().anyMatch(d -> name.equals(d.getTreeName()));
                if (!there && !before.contains(ad.dimension + "/" + name)) {
                    missing.add(ad.dimension + "/" + name);
                }
            }
        }
        return missing.stream().distinct().toList();
    }

    /** The View's own dynamic elements go to the new connection's dimension of the same name; those of a dimension it lacks are deleted. */
    private void moveDynamicElements(Set<String> dimensions) {
        List<DynamicElement> own = support.em().createQuery("select d from DynamicElement d where d.view.id = :view", DynamicElement.class)
                .setParameter("view", view.getId()).getResultList();
        for (DynamicElement de : own) {
            ManagedDimension from = de.getDimension();
            String name = from.getName();
            ManagedDimension to = dimensions.contains(name) ? managedDimension(name) : null;
            if (to == null) {
                notes.add("dynamic element " + name + "/" + de.getName() + " of the View: its dimension is not in " + where() + ", deleted");
                DynamicElementResource.remove(support.em(), de);
                continue;
            }
            from.getDynamicElements().remove(de);
            de.setDimension(to);
            to.getDynamicElements().add(de);
        }
    }

    private ManagedDimension managedDimension(String name) {
        ManagedDimension md = target.getDimensionByName(name, false);
        if (md == null) {
            md = target.getDimensionByName(name, true);
            if (md == null) {
                return null;
            }
            support.stamp(md);
            support.em().persist(md);
            target.getDimensions().add(md);
        }
        return md;
    }
}
