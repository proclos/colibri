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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;

import com.fasterxml.jackson.core.JsonGenerator;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CellsRequest;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads.CubeQueryRequest;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition.FilterModes;
import com.proclos.etl.components.extract.CubeFilter;
import com.proclos.joc.ICell;
import com.proclos.joc.ICellsExporter;
import com.proclos.joc.ICube;
import com.proclos.joc.ICube.CellsExportType;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.core.CellExportContext;
import com.proclos.joc.ReadControl;

/**
 * The ad-hoc cube read of the OLAP API ({@code POST /api/olap/data/cube-query}): a cube extract's {@code <query>} without an ETL
 * project. The filters per dimension, the default for dimensions without one and the options are a cube extract's
 * ({@code CubeExtractConfigurator}), and the cells are selected by the same {@link CubeFilter}; so a query copied from an
 * extract reads the cells the extract reads. The cells are written as they come. The raw cell read ({@code /data/cells}) is the
 * same read on an explicit area ({@link #cells}).
 */
final class CubeQuery {

    /**
     * What to read: the configured filter (cube query) or an explicit area (elements per dimension in cube order, raw cell
     * read), and the options of the cell export.
     */
    record Plan(ICube cube, CubeFilter filter, IElement[][] area, boolean useRules, boolean ignoreEmptyCells, CellsExportType cellType, Integer limit) {
    }

    private static final int BULK_SIZE = 10000;

    private CubeQuery() {
    }

    /**
     * The {@code <query>} element of a request: a whole cube extract (its query), a {@code <query>} element, or
     * {@code <dimension>} elements (wrapped). Empty: a query without filters.
     */
    static Element query(String xml) {
        if (xml == null || xml.isBlank()) {
            return new Element("query");
        }
        String text = xml.trim();
        if (text.startsWith("<?xml")) {
            int end = text.indexOf("?>");
            text = end < 0 ? text : text.substring(end + 2).trim();
        }
        boolean whole = text.startsWith("<extract") || text.startsWith("<query");
        Element root = DimensionQuery.parseXml(whole ? text : "<query>" + text + "</query>", "query");
        if ("extract".equals(root.getName())) {
            Element query = root.getChild("query");
            if (query == null) {
                throw OlapApiException.badRequest("query: the extract has no <query>");
            }
            return query.detach();
        }
        if (!"query".equals(root.getName())) {
            throw OlapApiException.badRequest("query: expected <extract>, <query> or <dimension> elements, not <" + root.getName() + ">");
        }
        for (Element child : root.getChildren()) {
            if (!QUERY_CHILDREN.contains(child.getName())) {
                throw OlapApiException.badRequest("query: unexpected element <" + child.getName() + ">; a cube extract's query has <cube> and <dimensions>/<dimension>");
            }
        }
        return root;
    }

    /** What a cube extract's query may hold ({@code blocksize} is accepted and not used: the read is streamed). */
    private static final Set<String> QUERY_CHILDREN = Set.of("cube", "dimensions", "dimension", "blocksize");

    /** The cube to read: the request's, else the query's {@code <cube name>}; 400 without either. */
    static String cubeName(CubeQueryRequest request, Element query) {
        if (request.cube != null && !request.cube.isBlank()) {
            return request.cube.trim();
        }
        Element cube = query.getChild("cube");
        if (cube != null && cube.getAttributeValue("name") != null && !cube.getAttributeValue("name").isBlank()) {
            return cube.getAttributeValue("name").trim();
        }
        throw OlapApiException.badRequest("cube is required (or <cube name> in the query)");
    }

    /**
     * The read: the query's dimension filters and the request's {@code filters}, the options of the request, else of the
     * query, else a cube extract's defaults (onlyBases for dimensions without a filter, no rules, no empty cells, both cell
     * types). 400 for an unknown dimension, a dimension filtered twice, or a filter or option that is not valid.
     */
    static Plan plan(ICube cube, Element query, CubeQueryRequest request) {
        Set<String> cubeDimensions = new HashSet<>();
        for (IDimension d : cube.getDimensions()) {
            cubeDimensions.add(d.getName());
        }
        List<DimensionFilterDefinition> definitions = new ArrayList<>();
        Set<String> filtered = new HashSet<>();
        for (Element dimension : dimensionElements(query)) {
            String name = dimension.getAttributeValue("name");
            requireDimension(cube, cubeDimensions, filtered, name);
            definitions.add(withAcceptAll(dimension.clone()));
        }
        if (request.filters != null) {
            for (Map.Entry<String, String> f : request.filters.entrySet()) {
                requireDimension(cube, cubeDimensions, filtered, f.getKey());
                DimensionFilterDefinition d = DimensionQuery.definition(f.getKey(), f.getValue());
                definitions.add(d.getAllConditions().isEmpty() ? withAcceptAll(new Element("dimension").setAttribute("name", f.getKey())) : d);
            }
        }
        FilterModes defaultMode = option(request.defaultMode, query.getAttributeValue("defaultMode"), "onlyBases", "defaultMode",
                s -> FilterModes.valueOf(s));
        if (defaultMode != FilterModes.onlyBases && defaultMode != FilterModes.onlyRoots && defaultMode != FilterModes.rootToBases) {
            throw OlapApiException.badRequest("defaultMode: onlyBases, onlyRoots or rootToBases");
        }
        boolean useRules = request.useRules != null ? request.useRules : Boolean.parseBoolean(query.getAttributeValue("useRules", "false"));
        boolean ignoreEmpty = request.ignoreEmptyCells != null ? request.ignoreEmptyCells
                : Boolean.parseBoolean(query.getAttributeValue("ignoreEmptyCells", "true"));
        CellsExportType cellType = option(request.cellType, query.getAttributeValue("celltype"), "BOTH", "cellType",
                s -> CellsExportType.valueOf(s.toUpperCase()));
        if (request.limit != null && request.limit < 0) {
            throw OlapApiException.badRequest("limit must not be negative");
        }
        CubeFilter filter = new CubeFilter(cube);
        try {
            filter.configure(definitions, defaultMode);
        } catch (OlapApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw OlapApiException.badRequest("query: " + DimensionQuery.message(e));
        }
        return new Plan(cube, filter, null, useRules, ignoreEmpty, cellType, request.limit != null && request.limit > 0 ? request.limit : null);
    }

    /**
     * The raw cell read ({@code POST /data/cells}): the cartesian product of the given elements per dimension, every
     * dimension given; consolidated elements are aggregated by the engine, rules apply. 400 for a missing or unknown
     * dimension or element.
     */
    static Plan cells(ICube cube, CellsRequest request) throws Exception {
        if (request.limit != null && request.limit < 0) {
            throw OlapApiException.badRequest("limit must not be negative");
        }
        IDimension[] dimensions = cube.getDimensions();
        for (String given : request.area.keySet()) {
            if (Arrays.stream(dimensions).noneMatch(d -> d.getName().equals(given))) {
                throw OlapApiException.badRequest("Dimension '" + given + "' is not part of cube '" + cube.getName() + "'");
            }
        }
        IElement[][] area = new IElement[dimensions.length][];
        for (int d = 0; d < dimensions.length; d++) {
            List<String> names = request.area.get(dimensions[d].getName());
            if (names == null || names.isEmpty()) {
                throw OlapApiException.badRequest("area needs elements for every dimension of cube '" + cube.getName() + "', missing: "
                        + dimensions[d].getName());
            }
            area[d] = new IElement[names.size()];
            for (int i = 0; i < names.size(); i++) {
                area[d][i] = dimensions[d].getElementByName(names.get(i));
                if (area[d][i] == null) {
                    throw OlapApiException.badRequest("Element '" + names.get(i) + "' not found in dimension '" + dimensions[d].getName() + "'");
                }
            }
        }
        return new Plan(cube, null, area, true, !Boolean.FALSE.equals(request.skipEmpty), CellsExportType.BOTH,
                request.limit != null && request.limit > 0 ? request.limit : null);
    }

    /** A query's dimension filters: in {@code <dimensions>} (as the extract editor writes them), else directly in the query. */
    private static List<Element> dimensionElements(Element query) {
        Element manager = query.getChild("dimensions");
        return new ArrayList<>(manager != null ? manager.getChildren("dimension") : query.getChildren("dimension"));
    }

    private static void requireDimension(ICube cube, Set<String> cubeDimensions, Set<String> filtered, String name) {
        if (name == null || !cubeDimensions.contains(name)) {
            throw OlapApiException.badRequest("Dimension '" + name + "' is not part of cube '" + cube.getName() + "'");
        }
        if (!filtered.add(name)) {
            throw OlapApiException.badRequest("Dimension '" + name + "' is filtered twice");
        }
    }

    /** A dimension listed without conditions means all its elements, as in a cube extract. */
    private static DimensionFilterDefinition withAcceptAll(Element dimension) {
        boolean hasConditions = !dimension.getChildren("condition").isEmpty()
                || dimension.getChildren("conditions").stream().anyMatch(b -> !b.getChildren().isEmpty());
        if (!hasConditions) {
            dimension.removeChildren("conditions");
            dimension.addContent(new Element("condition").setAttribute("type", "accept").setAttribute("operator", "like").setAttribute("value", ".")
                    .setAttribute("mode", "onlyNodes"));
        }
        return DimensionQuery.definition(dimension);
    }

    private static <T> T option(String requested, String fromQuery, String fallback, String field, java.util.function.Function<String, T> parse) {
        String value = requested != null && !requested.isBlank() ? requested.trim() : fromQuery != null && !fromQuery.isBlank() ? fromQuery.trim() : fallback;
        try {
            return parse.apply(value);
        } catch (IllegalArgumentException e) {
            throw OlapApiException.badRequest(field + ": not valid: " + value);
        }
    }

    /**
     * Writes the cells: cube, dimensions and options first, then the cells (path, value; the value a number or a text), then
     * count and truncated (true when limit cut the read short).
     */
    static void write(JsonGenerator json, Plan plan, ReadControl control) throws Exception {
        ICube cube = plan.cube();
        IDimension[] dimensions = cube.getDimensions();
        json.writeStartObject();
        json.writeStringField("cube", cube.getName());
        json.writeArrayFieldStart("dimensions");
        for (IDimension d : dimensions) {
            json.writeString(d.getName());
        }
        json.writeEndArray();
        CubeFilter filter = plan.filter();
        // a filter's area is computed here, within the read's time limit; null: a filter selects nothing, so no cells
        IElement[][] basis = filter != null ? filter.getBasisElements() : plan.area();
        boolean basesOnly = filter != null && filter.isBasesOnly();
        json.writeBooleanField("baseCellsOnly", basis != null && basesOnly);
        json.writeArrayFieldStart("cells");
        long count = 0;
        boolean truncated = false;
        if (basis != null) {
            int bulk = plan.limit() != null ? Math.min(BULK_SIZE, plan.limit()) : BULK_SIZE;
            CellExportContext context = new CellExportContext(plan.cellType(), bulk, plan.useRules(), basesOnly, plan.ignoreEmptyCells());
            context.setStreaming(true);
            context.setFilterDimensionPositions(filter != null ? filter.getFilteredDimensionPositions() : new ArrayList<>());
            if (plan.limit() != null) {
                context.setLimit(plan.limit() + 1);
            }
            context.setReadControl(control);
            ICellsExporter exporter = cube.getCellsExporter(basis, context);
            try {
                while (exporter.hasNext()) {
                    ICell cell = exporter.next();
                    if (cell == null) {
                        break;
                    }
                    if (plan.limit() != null && count >= plan.limit()) {
                        truncated = true;
                        break;
                    }
                    writeCell(json, cell);
                    count++;
                }
            } finally {
                exporter.close();
            }
        }
        json.writeEndArray();
        json.writeNumberField("count", count);
        json.writeBooleanField("truncated", truncated);
        json.writeEndObject();
        json.flush();
    }

    private static void writeCell(JsonGenerator json, ICell cell) throws IOException {
        json.writeStartObject();
        json.writeArrayFieldStart("path");
        for (String p : cell.getPathNames()) {
            json.writeString(p);
        }
        json.writeEndArray();
        Object value = cell.getValue();
        if (value == null) {
            json.writeNullField("value");
        } else if (cell.getType() != ICell.CellType.CELL_STRING && value instanceof Number n) {
            json.writeNumberField("value", n.doubleValue());
        } else {
            json.writeStringField("value", value.toString());
        }
        json.writeEndObject();
    }

    /** The names of the cube's dimensions (for messages). */
    static List<String> dimensionNames(ICube cube) {
        return Arrays.stream(cube.getDimensions()).map(IDimension::getName).toList();
    }
}
