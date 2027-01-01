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

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.rest.ApiLimits;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.ICube;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.persistence.EntityManager;

/**
 * A view layout (JSON {@link ViewLayout}) against a connection's cube: the cube lookup, validation and the
 * view XML the JSF editor and {@code ViewLoader} read. Shared by saved views ({@link ViewResource}) and
 * ad-hoc queries ({@link DataResource}), which have no view id -- view-local dynamic elements are refused there.
 */
public final class ViewLayouts {

    private ViewLayouts() {
    }

    public static ICube requireCube(Connection connection, String cubeName) {
        if (cubeName == null || cubeName.isBlank()) {
            // a filter view has no cube (before 2026-11-19 this ended in a NullPointerException, answered as 502)
            throw OlapApiException.badRequest("No cube given (a filter view has none)");
        }
        ICube cube;
        try {
            cube = requireDatabase(connection).getCubeByName(cubeName);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP server not reachable for connection " + connection.getName() + ": " + e.getMessage(), e);
        }
        if (cube == null) {
            throw OlapApiException.badRequest("Cube '" + cubeName + "' not found in database " + connection.getDatabaseName()).code("cube_not_found");
        }
        return cube;
    }

    public static IDatabase requireDatabase(Connection connection) {
        IDatabase database;
        try {
            database = connection.getDatabase();
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP server not reachable for connection " + connection.getName() + ": " + e.getMessage(), e);
        }
        if (database == null) {
            throw OlapApiException.olapUnavailable("OLAP database of connection " + connection.getName() + " not available", null);
        }
        return database;
    }

    /**
     * Checks the dynamic elements a layout names (layout version 2: by tree name, the first path segment with its
     * prefix; no ids): each must be one of the view's own dynamic elements ({@code ·}) or a global one of the dimension
     * ({@code *}). An ad-hoc query ({@code viewId} null) refuses a name nothing matches (400): it has no view, so only
     * global ones exist for it. A view's write keeps such a name, as the editor's own files have them (the loader skips
     * what it can't resolve).
     */
    public static void checkDynamicElementNames(ViewLayout layout, Connection connection, Long viewId) {
        List<String[]> unknown = unknownDynamicElementNames(layout, connection, viewId);
        if (!unknown.isEmpty() && viewId == null) {
            throw OlapApiException.badRequest("Dynamic element '" + unknown.get(0)[1] + "' not found in dimension '" + unknown.get(0)[0]
                    + "' (an ad-hoc query can use the global ones only)");
        }
    }

    /**
     * The dynamic element names of {@code layout} that are neither the view's own nor global ones, as {dimension, name}.
     * Each found name is set to the element's tree name as the view XML needs it: a view-local name typed with U+00B7
     * matches the check (NFC) but not the query, which then left the element out and showed the dimension's total
     * instead, without an error (MCP, 2026-12-05).
     */
    public static List<String[]> unknownDynamicElementNames(ViewLayout layout, Connection connection, Long viewId) {
        List<String[]> unknown = new ArrayList<>();
        if (layout == null || connection == null) {
            return unknown;
        }
        for (AxisDimension ad : dimensions(layout)) {
            if (ad == null || ad.dimension == null || ad.selectedElements == null) {
                continue;
            }
            ManagedDimension md = null;
            List<DynamicElement> candidates = null;
            for (SelectedElement se : ad.selectedElements) {
                if (se == null || se.path == null || se.path.isEmpty() || !isDynamicName(se.path.get(0))) {
                    continue;
                }
                if (md == null) {
                    md = connection.getDimensionByName(ad.dimension, false);
                    candidates = new ArrayList<>();
                    if (md != null) {
                        candidates.addAll(viewId == null ? List.of() : md.getLocalDynamicElements(viewId));
                        candidates.addAll(md.getGlobalDynamicElements());
                    }
                }
                String treeName = normalized(se.path.get(0).strip());
                Optional<DynamicElement> found = candidates.stream().filter(d -> treeName.equals(normalized(d.getTreeName()))).findFirst();
                if (found.isPresent()) {
                    se.path.set(0, found.get().getTreeName());
                } else {
                    unknown.add(new String[] { ad.dimension, se.path.get(0) });
                }
            }
        }
        return unknown;
    }

    /**
     * Refuses a layout that is run and not stored when it names a dynamic element that is neither the view's own ({@code
     * viewId}, or null for none) nor one of its dimension's global ones, and names those there are. The View loader would
     * skip it and show the dimension's total in its place: a wrong answer without an error (2026-12-05).
     */
    public static void requireKnownDynamicElements(ViewLayout layout, Connection connection, Long viewId) {
        List<String[]> unknown = unknownDynamicElementNames(layout, connection, viewId);
        if (unknown.isEmpty()) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (String[] u : unknown) {
            out.append(out.isEmpty() ? "" : " ").append("Dynamic element '").append(u[1]).append("' not found in dimension '").append(u[0]).append("'.");
        }
        for (String dimension : unknown.stream().map(u -> u[0]).distinct().toList()) {
            ManagedDimension md = connection.getDimensionByName(dimension, false);
            List<String> names = new ArrayList<>();
            if (md != null) {
                if (viewId != null) {
                    md.getLocalDynamicElements(viewId).stream().map(DynamicElement::getTreeName).sorted().forEach(names::add);
                }
                md.getGlobalDynamicElements().stream().map(DynamicElement::getTreeName).sorted().forEach(names::add);
            }
            out.append(" ").append(dimension).append(names.isEmpty() ? " has none" : " has: " + String.join(", ", names.subList(0, Math.min(names.size(), 40)))
                    + (names.size() > 40 ? ", …" : "")).append('.');
        }
        out.append(viewId == null ? " A View's own elements (·name) need that View given with the layout; without one only the global ones (*name) can be used."
                : " Copy the names exactly as the View's layout has them.");
        throw OlapApiException.badRequest(out.toString());
    }

    /**
     * Whether the element name is a dynamic element's tree name (global {@code *}, view-local {@code ·}). The view-local
     * prefix is U+0387; stored layouts also hold it as U+00B7, its canonical (NFC) form, so both count.
     */
    public static boolean isDynamicName(String name) {
        return name != null && (name.startsWith(DimensionMetadataUtil.DYNPREFIX) || normalized(name).startsWith(normalized(DimensionMetadataUtil.SYNPREFIX)));
    }

    /** NFC: U+0387 (the view-local prefix) and U+00B7 compare equal. */
    private static String normalized(String name) {
        return name == null ? null : Normalizer.normalize(name, Normalizer.Form.NFC);
    }

    /** The view XML for {@code layout}; {@code viewId} is the view it belongs to, null for an ad-hoc query. */
    public static Element toXml(ViewLayout layout, Connection connection, Long viewId, EntityManager em) {
        ViewLayoutCodec.Resolver resolver = new ViewLayoutCodec.Resolver() {
            @Override
            public String databaseName() {
                return connection.getDatabaseName();
            }

            @Override
            public Long syntheticAttributeId(String dimension, String attribute) {
                ManagedDimension md = connection.getDimensionByName(dimension, false);
                if (md == null) {
                    return null;
                }
                return md.getSyntheticAttributes().stream().filter(a -> attribute.equals(a.getName())).map(ManagedAttribute::getId).findFirst()
                        .orElse(null);
            }
        };
        return ViewLayoutCodec.toXml(layout, resolver);
    }

    /**
     * The layout the View editor starts a new View with ({@code LayoutDetail.createInitialLayout}): every dimension but
     * the last two as a filter, the second to last on the rows, the last on the columns, each with its root elements.
     * Stored when a View is created through the API without a layout, so that it can be read at once.
     */
    public static ViewLayout defaultLayout(ICube cube) {
        ViewLayout layout = new ViewLayout();
        layout.rows = new ArrayList<>();
        layout.columns = new ArrayList<>();
        layout.filters = new ArrayList<>();
        layout.unused = new ArrayList<>();
        try {
            IDimension[] dims = cube.getDimensions();
            for (int i = 0; i < dims.length; i++) {
                AxisDimension ad = new AxisDimension();
                ad.dimension = dims[i].getName();
                (i == dims.length - 1 ? layout.columns : i == dims.length - 2 ? layout.rows : layout.filters).add(ad);
            }
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed while building the default layout: " + e.getMessage(), e);
        }
        return layout;
    }

    /**
     * An ad-hoc layout must place every cube dimension. There's no safe default for the others: a dimension missing
     * from the view XML isn't loaded at all, and an unselected filter reads the first element of the default
     * selection, which is the dimension's total only if it has a total root (see TotalRoot).
     */
    public static void requireAllDimensions(ViewLayout layout, ICube cube) {
        List<String> placed = new ArrayList<>();
        for (List<AxisDimension> axis : Arrays.asList(layout.rows, layout.columns, layout.filters, layout.unused)) {
            if (axis != null) {
                axis.stream().filter(Objects::nonNull).forEach(ad -> placed.add(ad.dimension));
            }
        }
        try {
            List<String> missing = Arrays.stream(cube.getDimensions()).map(IDimension::getName).filter(n -> !placed.contains(n)).toList();
            if (!missing.isEmpty()) {
                throw OlapApiException.badRequest("The layout must place every dimension of cube '" + cube.getName()
                        + "' (rows, columns, filters or unused, with the element to filter on); missing: " + String.join(", ", missing));
            }
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed while checking the layout: " + e.getMessage(), e);
        }
    }

    /** At most this many selected elements in one layout submitted through the API: {@link ApiLimits#selectedElements()}. */
    public static int maxSelectedElements() {
        return ApiLimits.selectedElements();
    }

    /** 400 when the layout selects more elements than the limit, naming the largest dimensions. */
    public static void requireSelectionLimit(List<AxisDimension> dimensions, int limit) {
        int total = dimensions.stream().mapToInt(ViewLayouts::selectedCount).sum();
        if (total > limit) {
            List<String> largest = dimensions.stream().filter(d -> selectedCount(d) > 0)
                    .sorted(Comparator.comparingInt(ViewLayouts::selectedCount).reversed()).limit(3).map(d -> d.dimension + " " + selectedCount(d)).toList();
            throw OlapApiException.badRequest("The layout selects " + total + " elements, at most " + limit + " are allowed (" + ApiLimits.SELECTED_ELEMENTS + "); "
                    + "largest: " + String.join(", ", largest) + ". Select a consolidated or dynamic element instead of its children.");
        }
    }

    private static int selectedCount(AxisDimension d) {
        return d.selectedElements != null ? d.selectedElements.size() : 0;
    }

    /** The layout's dimensions of all axes (rows, columns, filters, unused). */
    public static List<AxisDimension> dimensions(ViewLayout layout) {
        List<AxisDimension> all = new ArrayList<>();
        for (List<AxisDimension> axis : Arrays.asList(layout.rows, layout.columns, layout.filters, layout.unused)) {
            if (axis != null) {
                all.addAll(axis);
            }
        }
        return all;
    }

    /** Cube membership of layout dimensions and existence of selected (non-dynamic) elements. */
    public static void validateAgainstCube(ViewLayout layout, ICube cube) {
        validateAgainstCube(layout, cube, Set.of());
    }

    /**
     * As {@link #validateAgainstCube(ViewLayout, ICube)}; {@code kept} ({@link #selectedKeys}) are selected elements the
     * view already had: they may stay although they no longer exist (an event that left the dimension). The editor skips
     * such elements when it loads the view; refusing them made a layout that was read unwritable (2026-11-19).
     */
    public static void validateAgainstCube(ViewLayout layout, ICube cube, Set<String> kept) {
        validate(layout, cube::getDimensionByName, () -> names(cube.getDimensions()), "cube '" + cube.getName() + "'", kept);
    }

    /**
     * As {@link #validateAgainstCube}, for a filter view: it has no cube, its dimensions are those of the connection's
     * database (before 2026-11-19 its update failed with a NullPointerException on the missing cube).
     */
    static void validateAgainstDatabase(ViewLayout layout, Connection connection, Set<String> kept) {
        IDatabase database = requireDatabase(connection);
        validate(layout, database::getDimensionByName, () -> names(database.getDimensions()), "database " + connection.getDatabaseName(), kept);
    }

    /** The selected elements of a layout as dimension + last path segment, for {@link #validateAgainstCube(ViewLayout, ICube, Set)}. */
    public static Set<String> selectedKeys(ViewLayout layout) {
        Set<String> keys = new HashSet<>();
        if (layout != null) {
            for (AxisDimension ad : dimensions(layout)) {
                if (ad != null && ad.selectedElements != null) {
                    for (SelectedElement se : ad.selectedElements) {
                        if (se != null && se.path != null && !se.path.isEmpty()) {
                            keys.add(key(ad.dimension, se.path.get(se.path.size() - 1)));
                        }
                    }
                }
            }
        }
        return keys;
    }

    /** "; did you mean …?" with the dimension's closest element names (not for very large dimensions), or "". */
    static String closest(IDimension dimension, String name) {
        try {
            IElement[] elements = dimension.getElements();
            if (elements.length > 200_000) {
                return "";
            }
            List<String> names = new java.util.ArrayList<>(elements.length);
            for (IElement e : elements) {
                names.add(e.getName());
            }
            return com.proclos.colibriweb.rest.NameSuggestions.didYouMean(name, names);
        } catch (Exception e) {
            return "";
        }
    }

    private static String key(String dimension, String element) {
        return dimension + '\u0000' + element;
    }

    private interface DimensionLookup {
        IDimension byName(String name) throws Exception;
    }

    /** The names of the dimensions, without the attribute and system dimensions (#_…). */
    private static List<String> names(IDimension[] dimensions) {
        List<String> names = new ArrayList<>();
        for (IDimension d : dimensions) {
            if (!d.getName().startsWith("#_")) {
                names.add(d.getName());
            }
        }
        return names;
    }

    private static void validate(ViewLayout layout, DimensionLookup lookup, java.util.function.Supplier<List<String>> dimensionNames, String container,
            Set<String> kept) {
        List<AxisDimension> all = dimensions(layout);
        requireSelectionLimit(all, maxSelectedElements());
        try {
            for (AxisDimension ad : all) {
                if (ad == null || ad.dimension == null) {
                    continue; // reported by the codec
                }
                IDimension dimension = lookup.byName(ad.dimension);
                if (dimension == null) {
                    throw OlapApiException.badRequest("Dimension '" + ad.dimension + "' is not part of " + container
                            + com.proclos.colibriweb.rest.NameSuggestions.didYouMean(ad.dimension, dimensionNames.get()));
                }
                if (ad.selectedElements == null) {
                    continue;
                }
                for (SelectedElement se : ad.selectedElements) {
                    if (se == null || se.path == null || se.path.isEmpty() || isDynamicName(se.path.get(0))) {
                        // dynamic elements are checked by checkDynamicElementNames, malformed entries by the codec
                        continue;
                    }
                    String name = se.path.get(se.path.size() - 1);
                    if (name != null && dimension.getElementByName(name) == null && !kept.contains(key(ad.dimension, name))) {
                        throw OlapApiException.badRequest("Element '" + name + "' not found in dimension '" + ad.dimension + "'" + closest(dimension, name));
                    }
                }
            }
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed while validating the layout: " + e.getMessage(), e);
        }
    }
}
