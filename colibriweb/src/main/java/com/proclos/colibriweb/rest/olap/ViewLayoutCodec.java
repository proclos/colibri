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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.json.JSONException;
import org.json.JSONObject;

import com.proclos.colibriweb.olap.LayoutConversion;
import com.proclos.colibriweb.olap.LayoutOpenings;
import com.proclos.colibriweb.olap.LayoutRepair;
import com.proclos.colibriweb.olap.PaloLibUtil;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.AxisDimension;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.SelectedElement;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.Sort;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;
import com.proclos.etl.core.util.DimensionMetadataUtil;

/**
 * Converts between the REST {@link ViewLayout} and the {@code <view>} XML stored in a View's
 * {@code Component.xml}. The XML side must stay byte-for-byte compatible with what
 * {@code LayoutDetail.saveAsXML()/saveXMLDimension()} writes and {@code ViewLoader} /
 * {@code DynamicDimension.initFromConfig()} read, so a View built here opens in the JSF editor
 * exactly like a hand-built one:
 * <ul>
 * <li>{@code <e>} text is the backslash-joined element path ({@link PaloLibUtil#pathArrayToString});
 * the loader resolves the element by the <i>last</i> segment, the rest is parent path.</li>
 * <li>Layout version 2 ({@code <view layout="2">}, resource/doc-internal/plans/view-layout-storage.md §5.2):
 * a dynamic element is referenced by its tree name, the first path segment with its prefix ({@code ·} the
 * view's own, {@code *} global); no {@code dynId}. An entry with {@code open="children"} stands for the
 * element and its current children, generated on load ({@code LayoutOpenings}); their sections are in
 * {@code <expansions><open path>}. Version 1 layouts (no attribute) read the same, without openings.</li>
 * <li>{@code <expansions>} gets an {@code <expansion name=...>} per selected element that has sections,
 * an empty section last (the loader of builds before 2026-11-22 dropped the sections after an empty one).</li>
 * <li>Sort keys use the JSON form the grid produces ({@code LazyOlapViewModel.getSortKey}):
 * {@code {"type":0,"dim":{dim:path}}} or {@code {"type":1,"dim":{dim:attributeIndex}}};
 * {@code reverseOrder=true} sorts descending.</li>
 * </ul>
 * Pure (no persistence, no OLAP access) -- anything needing the database goes through
 * {@link Resolver}.
 */
public final class ViewLayoutCodec {

    public static final String SORT_BY_COLUMN = "column";
    public static final String SORT_BY_ROW = "row";
    public static final String SORT_BY_RAW = "raw";

    private static final String MEASUREFORMAT = DimensionMetadataUtil.ATT_MEASUREFORMAT.getName();

    /** Lookups the XML needs from outside the layout itself. */
    public interface Resolver {
        /** OLAP database name, written as the informational {@code database} attribute (may be null). */
        String databaseName();

        /** ManagedAttribute id when the attribute is a synthetic attribute of the dimension, else null. */
        Long syntheticAttributeId(String dimension, String attribute);
    }

    private ViewLayoutCodec() {
    }

    // --- JSON -> XML -------------------------------------------------------

    public static Element toXml(ViewLayout layout, Resolver resolver) {
        Element view = new Element("view");
        view.setAttribute("layout", LayoutConversion.VERSION);
        Element filters = new Element("filters");
        Element passive = new Element("passive");
        Element columns = new Element("columns");
        Element rows = new Element("rows");
        view.addContent(filters);
        view.addContent(passive);
        view.addContent(columns);
        view.addContent(rows);

        Set<String> seen = new HashSet<>();
        writeAxis(filters, layout.filters, "filters", seen, resolver);
        writeAxis(passive, layout.unused, "unused", seen, resolver);
        writeAxis(columns, layout.columns, "columns", seen, resolver);
        writeAxis(rows, layout.rows, "rows", seen, resolver);

        if (layout.sort != null) {
            columns.setAttribute("sortColumn", sortKey(layout.sort, names(layout.columns), names(layout.rows)));
            columns.setAttribute("reverseOrder", String.valueOf(Boolean.TRUE.equals(layout.sort.descending)));
        }
        // stored as the editor stores it: one active entry per dimension, only the expansions the loader reads
        LayoutRepair.repair(view, null);
        return view;
    }

    private static void writeAxis(Element holder, List<AxisDimension> axis, String axisName, Set<String> seen, Resolver resolver) {
        if (axis == null) {
            return;
        }
        for (AxisDimension ad : axis) {
            if (ad == null || ad.dimension == null || ad.dimension.isBlank()) {
                throw OlapApiException.badRequest("layout." + axisName + ": every entry needs a 'dimension'");
            }
            if (!seen.add(ad.dimension)) {
                throw OlapApiException.badRequest("layout: dimension '" + ad.dimension + "' is used more than once");
            }
            holder.addContent(writeDimension(ad, resolver));
        }
    }

    private static Element writeDimension(AxisDimension ad, Resolver resolver) {
        Element d = new Element("dimension");
        d.setAttribute("name", ad.dimension);
        String database = resolver.databaseName();
        if (database != null) {
            d.setAttribute("database", database);
        }
        if (ad.attribute != null && !ad.attribute.isBlank()) {
            d.setAttribute("attribute", ad.attribute);
            Long attributeId = ad.attributeId != null ? ad.attributeId : resolver.syntheticAttributeId(ad.dimension, ad.attribute);
            if (attributeId != null) {
                d.setAttribute("attributeId", String.valueOf(attributeId));
            }
        }

        List<String> expansionNames = new ArrayList<>();
        List<List<List<String>>> expansionSections = new ArrayList<>();
        Map<String, List<List<String>>> openSections = new LinkedHashMap<>();
        if (ad.selectedElements != null) {
            for (SelectedElement se : ad.selectedElements) {
                if (se == null) {
                    throw OlapApiException.badRequest("dimension '" + ad.dimension + "': null selected element");
                }
                Element e = new Element("e");
                String[] path = checkPath(ad.dimension, se.path);
                String name = path[path.length - 1];
                String text = PaloLibUtil.pathArrayToString(path);
                e.setText(text);
                if (Boolean.TRUE.equals(se.active)) {
                    // normally one per dimension; of several (older editor-written views), LayoutRepair keeps the last, as the loader does
                    e.setAttribute("active", "true");
                }
                if (Boolean.TRUE.equals(se.open)) {
                    e.setAttribute(LayoutOpenings.OPEN, LayoutOpenings.CHILDREN);
                    if (se.openSections != null && !se.openSections.isEmpty()) {
                        openSections.put(text, se.openSections);
                    }
                }
                d.addContent(e);
                expansionNames.add(name);
                expansionSections.add(se.sections);
            }
        }

        Element expansions = new Element("expansions");
        d.addContent(expansions);
        for (int i = 0; i < expansionNames.size(); i++) {
            if (expansionSections.get(i) != null) {
                expansions.addContent(sections(new Element("expansion").setAttribute("name", expansionNames.get(i)), expansionSections.get(i)));
            }
        }
        for (Map.Entry<String, List<List<String>>> o : openSections.entrySet()) {
            expansions.addContent(sections(new Element(LayoutOpenings.OPEN).setAttribute("path", o.getKey()), o.getValue()));
        }

        if (ad.measureFormats != null) {
            for (Map.Entry<String, String> mf : ad.measureFormats.entrySet()) {
                if (mf.getKey() == null || mf.getValue() == null) { // empty values are kept: the editor writes them too
                    continue;
                }
                Element a = new Element("a");
                a.setAttribute("name", MEASUREFORMAT);
                a.setAttribute("element", mf.getKey());
                a.setAttribute("value", mf.getValue());
                d.addContent(a);
            }
        }
        return d;
    }

    /** The sections in their order, an empty one last (older builds dropped the sections after an empty one). */
    private static Element sections(Element holder, List<List<String>> sections) {
        List<List<String>> ordered = new ArrayList<>();
        boolean empty = false;
        for (List<String> section : sections) {
            if (section == null || section.isEmpty()) {
                empty = true;
            } else {
                ordered.add(section);
            }
        }
        if (empty) {
            ordered.add(List.of());
        }
        for (List<String> section : ordered) {
            Element paths = new Element("paths");
            holder.addContent(paths);
            for (String p : section) {
                paths.addContent(new Element("p").setText(p));
            }
        }
        return holder;
    }

    private static String[] checkPath(String dimension, List<String> path) {
        if (path == null || path.isEmpty()) {
            throw OlapApiException.badRequest("dimension '" + dimension + "': a selected element needs a 'path' (a dynamic element: its tree name, "
                    + "e.g. ['*Last 12 months'])");
        }
        String separator = String.valueOf(PaloLibUtil.getPathSeparator());
        for (String segment : path) {
            if (segment == null || segment.isEmpty()) {
                throw OlapApiException.badRequest("dimension '" + dimension + "': empty segment in path " + path);
            }
            if (segment.contains(separator)) {
                throw OlapApiException.badRequest("dimension '" + dimension + "': path segment '" + segment + "' contains the path separator '"
                        + separator + "'");
            }
        }
        return path.toArray(new String[0]);
    }

    private static String sortKey(Sort sort, List<String> columnDims, List<String> rowDims) {
        String by = sort.by;
        if (SORT_BY_COLUMN.equals(by)) {
            if (sort.tuple == null || sort.tuple.isEmpty()) {
                throw OlapApiException.badRequest("sort: by=column needs a non-empty 'tuple'");
            }
            JSONObject dim = new JSONObject();
            for (Map.Entry<String, List<String>> t : sort.tuple.entrySet()) {
                if (!columnDims.contains(t.getKey())) {
                    throw OlapApiException.badRequest("sort: tuple dimension '" + t.getKey() + "' is not on the columns axis");
                }
                dim.put(t.getKey(), PaloLibUtil.pathArrayToString(checkPath(t.getKey(), t.getValue())));
            }
            return new JSONObject().put("type", 0).put("dim", dim).toString();
        } else if (SORT_BY_ROW.equals(by)) {
            if (sort.dimension == null || !rowDims.contains(sort.dimension)) {
                throw OlapApiException.badRequest("sort: by=row needs a 'dimension' that is on the rows axis");
            }
            int index = sort.attributeIndex != null ? sort.attributeIndex : 0;
            if (index < 0) {
                throw OlapApiException.badRequest("sort: attributeIndex must be >= 0");
            }
            return new JSONObject().put("type", 1).put("dim", new JSONObject().put(sort.dimension, index)).toString();
        } else if (SORT_BY_RAW.equals(by)) {
            if (sort.raw == null || sort.raw.isBlank()) {
                throw OlapApiException.badRequest("sort: by=raw needs 'raw'");
            }
            return sort.raw;
        }
        throw OlapApiException.badRequest("sort: 'by' must be one of column, row, raw");
    }

    private static List<String> names(List<AxisDimension> axis) {
        return axis == null ? List.of() : axis.stream().filter(a -> a != null).map(a -> a.dimension).toList();
    }

    /** The comma-joined display summary LayoutDetail.saveToEntity() stores in Layout.rows/columns. */
    public static String summary(List<AxisDimension> axis) {
        return names(axis).stream().collect(Collectors.joining(", "));
    }

    // --- XML -> JSON -------------------------------------------------------

    public static ViewLayout fromXml(Element view) {
        ViewLayout layout = new ViewLayout();
        layout.filters = readAxis(view.getChild("filters"));
        layout.unused = readAxis(view.getChild("passive"));
        layout.columns = readAxis(view.getChild("columns"));
        layout.rows = readAxis(view.getChild("rows"));
        Element columns = view.getChild("columns");
        if (columns != null && columns.getAttributeValue("sortColumn") != null) {
            layout.sort = readSort(columns.getAttributeValue("sortColumn"));
            layout.sort.descending = Boolean.parseBoolean(columns.getAttributeValue("reverseOrder", "false"));
        }
        return layout;
    }

    private static List<List<String>> readSections(Element holder) {
        List<List<String>> list = new ArrayList<>();
        for (Element paths : holder.getChildren("paths")) {
            List<String> section = new ArrayList<>();
            for (Element p : paths.getChildren("p")) {
                section.add(p.getText());
            }
            list.add(section);
        }
        return list;
    }

    private static List<AxisDimension> readAxis(Element holder) {
        List<AxisDimension> result = new ArrayList<>();
        if (holder == null) {
            return result;
        }
        for (Element d : holder.getChildren("dimension")) {
            AxisDimension ad = new AxisDimension();
            ad.dimension = d.getAttributeValue("name");
            ad.attribute = d.getAttributeValue("attribute");
            ad.attributeId = parseLong(d.getAttributeValue("attributeId"));

            Map<String, List<List<String>>> sections = new LinkedHashMap<>();
            Map<String, List<List<String>>> opened = new LinkedHashMap<>();
            Element exps = d.getChild("expansions");
            if (exps != null) {
                for (Element exp : exps.getChildren(LayoutOpenings.OPEN)) {
                    opened.put(exp.getAttributeValue("path"), readSections(exp));
                }
                for (Element exp : exps.getChildren("expansion")) {
                    List<List<String>> list = new ArrayList<>();
                    for (Element paths : exp.getChildren("paths")) {
                        List<String> section = new ArrayList<>();
                        for (Element p : paths.getChildren("p")) {
                            section.add(p.getText());
                        }
                        list.add(section);
                    }
                    if (!list.isEmpty()) {
                        sections.put(exp.getAttributeValue("name"), list);
                    }
                }
            }

            ad.selectedElements = new ArrayList<>();
            for (Element e : d.getChildren("e")) {
                SelectedElement se = new SelectedElement();
                String[] path = PaloLibUtil.stringPathToStringArray(e.getText());
                se.path = new ArrayList<>(Arrays.asList(path));
                if ("true".equalsIgnoreCase(e.getAttributeValue("active"))) {
                    se.active = true;
                }
                if (LayoutOpenings.CHILDREN.equals(e.getAttributeValue(LayoutOpenings.OPEN))) {
                    se.open = true;
                    List<List<String>> os = opened.get(e.getText());
                    se.openSections = os != null && !os.isEmpty() ? os : null;
                }
                se.sections = sections.get(path[path.length - 1]);
                ad.selectedElements.add(se);
            }

            for (Element a : d.getChildren("a")) {
                if (MEASUREFORMAT.equals(a.getAttributeValue("name"))) {
                    if (ad.measureFormats == null) {
                        ad.measureFormats = new LinkedHashMap<>();
                    }
                    ad.measureFormats.put(a.getAttributeValue("element"), a.getAttributeValue("value"));
                }
            }
            result.add(ad);
        }
        return result;
    }

    private static Sort readSort(String key) {
        Sort sort = new Sort();
        try {
            JSONObject json = new JSONObject(key);
            JSONObject dim = json.optJSONObject("dim");
            int type = json.optInt("type", -1);
            if (dim != null && type == 0) {
                sort.by = SORT_BY_COLUMN;
                sort.tuple = new LinkedHashMap<>();
                for (String name : dim.keySet()) {
                    sort.tuple.put(name, Arrays.asList(PaloLibUtil.stringPathToStringArray(dim.getString(name))));
                }
                return sort;
            } else if (dim != null && type == 1 && dim.length() == 1) {
                sort.by = SORT_BY_ROW;
                sort.dimension = dim.keySet().iterator().next();
                sort.attributeIndex = dim.getInt(sort.dimension);
                return sort;
            }
        } catch (JSONException notJson) {
            // legacy "col.x.y" / "row.x.y" keys -- handled by ViewLoader on load, passed through here
        }
        sort.by = SORT_BY_RAW;
        sort.raw = key;
        return sort;
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
