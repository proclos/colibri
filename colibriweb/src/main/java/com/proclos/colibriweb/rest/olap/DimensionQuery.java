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

import com.proclos.etl.core.util.XMLUtil;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.jdom2.Element;

import com.fasterxml.jackson.core.JsonGenerator;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.extract.DimensionFilter;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.source.filter.RowFilter;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 * The dimension query of the OLAP API ({@code POST /api/olap/dimensions/{id}/query}): selects elements with a filter in the
 * notation of a dimension extract's {@code <query><dimension>} and writes them as a tree or a flat list. The filter runs
 * through the same {@link DimensionFilter} as the extracts and KJUB's rules, so a filter copied from an extract selects the
 * same elements.
 */
final class DimensionQuery {

    /** Output formats. */
    enum Format {
        /** The selected elements as nested trees: roots are the selected elements without a selected parent. */
        TREE,
        /** One entry per selected element with its selected parents and their weights. */
        FLAT
    }

    private DimensionQuery() {
    }

    /**
     * The filter definition of a request's filter XML: a {@code <dimension>} element, one or more {@code <conditions>}
     * blocks, or bare {@code <condition>} elements (one block, as directly under an extract's dimension). Null or blank: no
     * filter (every element). Script conditions are refused: they need an ETL project's scripts.
     */
    static DimensionFilterDefinition definition(String dimensionName, String filterXml) {
        Element dimension = new Element("dimension");
        dimension.setAttribute("name", dimensionName);
        if (filterXml != null && !filterXml.isBlank()) {
            Element parsed = parse(filterXml);
            List<Element> parts = new ArrayList<>(parsed.getChildren()); // of <dimension>, or of the wrapper around a fragment
            for (Element part : parts) {
                part.detach();
                if (!"conditions".equals(part.getName()) && !"condition".equals(part.getName())) {
                    throw OlapApiException.badRequest("filter: unexpected element <" + part.getName() + ">; expected <conditions> or <condition>");
                }
                dimension.addContent(part);
            }
        }
        return definition(dimension);
    }

    /**
     * The filter definition of one {@code <dimension>} element of a query (its {@code name} attribute set): conditions in the
     * older notation converted, script conditions refused (400).
     */
    static DimensionFilterDefinition definition(Element dimension) {
        ConfigConverter.wrapFilterConditions(dimension);
        for (Element child : dimension.getChildren()) {
            if (!DimensionFilterDefinition.BLOCK.equals(child.getName())) {
                throw OlapApiException.badRequest("filter of " + dimension.getAttributeValue("name") + ": unexpected element <" + child.getName()
                        + ">; expected <conditions> or <condition>");
            }
        }
        for (Element block : dimension.getChildren(DimensionFilterDefinition.BLOCK)) {
            for (Element condition : block.getChildren()) {
                if (!"condition".equals(condition.getName())) {
                    throw OlapApiException.badRequest("filter: unexpected element <" + condition.getName() + "> in <conditions>");
                }
                if (RowFilter.Operators.script.name().equals(condition.getAttributeValue("operator"))) {
                    throw OlapApiException.badRequest("filter: the operator script is not available here (it needs an ETL project's scripts)");
                }
            }
            ConfigConverter.convertFilterCondition(block);
        }
        try {
            return new DimensionFilterDefinition(null, dimension, null);
        } catch (Exception e) {
            throw OlapApiException.badRequest("filter: " + message(e));
        }
    }

    /** Parses the filter; the outer element is a {@code <dimension>} or a wrapper around the given fragment. No DTDs. */
    private static Element parse(String filterXml) {
        String xml = filterXml.trim();
        if (xml.startsWith("<?xml")) {
            int end = xml.indexOf("?>");
            xml = end < 0 ? xml : xml.substring(end + 2).trim();
        }
        if (!xml.startsWith("<dimension")) {
            xml = "<filter>" + xml + "</filter>";
        }
        return parseXml(xml, "filter");
    }

    /** Parses an XML document of a request, without DTDs or entities (400 when it is not well-formed, naming {@code field}). */
    static Element parseXml(String xml, String field) {
        try {
            return XMLUtil.saxBuilder().build(new StringReader(xml)).getRootElement();
        } catch (Exception e) {
            throw OlapApiException.badRequest(field + ": not well-formed XML: " + message(e));
        }
    }

    /** The selected elements in the dimension's order; every element without conditions. */
    static List<IElement> select(IDimension dimension, DimensionFilterDefinition definition) {
        if (definition.getAllConditions().isEmpty()) {
            return Arrays.asList(dimension.getElements());
        }
        try {
            DimensionFilter filter = new DimensionFilter(dimension, definition);
            filter.configure();
            return new ArrayList<>(filter.getElementSet());
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.badRequest("filter: " + message(e));
        }
    }

    /** The attributes to write: none for null or empty, all for {@code ["*"]}, else the named ones (400 for an unknown name). */
    static List<IAttribute> attributes(IDimension dimension, List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        if (names.size() == 1 && "*".equals(names.get(0))) {
            return Arrays.asList(dimension.getAttributes());
        }
        List<IAttribute> result = new ArrayList<>();
        for (String name : names) {
            IAttribute a = dimension.getAttributeByName(name);
            if (a == null) {
                throw OlapApiException.badRequest("Dimension " + dimension.getName() + " has no attribute '" + name + "'");
            }
            result.add(a);
        }
        return result;
    }

    /** The selected elements without a selected parent, in the dimension's order. */
    static List<IElement> roots(Collection<IElement> selected) {
        Set<IElement> set = new LinkedHashSet<>(selected);
        List<IElement> roots = new ArrayList<>();
        for (IElement e : set) {
            boolean hasSelectedParent = false;
            for (IElement p : parents(e)) {
                if (set.contains(p)) {
                    hasSelectedParent = true;
                    break;
                }
            }
            if (!hasSelectedParent) {
                roots.add(e);
            }
        }
        return roots;
    }

    /**
     * Writes the body: dimension, format, count, attributes and the elements (as {@code roots} for a tree, as {@code elements}
     * for a flat list, the latter from {@code offset}, at most {@code limit}); nothing but the count with {@code countOnly}.
     * {@code ids}: see {@link #databaseIds}.
     */
    static void write(JsonGenerator json, IDimension dimension, List<IElement> selected, Function<IElement, Long> ids, List<IAttribute> attributes,
            Format format, boolean countOnly, int offset, Integer limit) throws IOException {
        json.writeStartObject();
        json.writeStringField("dimension", dimension.getName());
        json.writeStringField("format", format.name().toLowerCase());
        json.writeNumberField("count", selected.size());
        if (!countOnly) {
            json.writeArrayFieldStart("attributes");
            for (IAttribute a : attributes) {
                json.writeString(a.getName());
            }
            json.writeEndArray();
            Set<IElement> set = new LinkedHashSet<>(selected);
            if (format == Format.TREE) {
                json.writeArrayFieldStart("roots");
                for (IElement root : roots(selected)) {
                    writeNode(json, root, null, set, ids, attributes);
                }
                json.writeEndArray();
            } else {
                int end = limit == null ? selected.size() : (int) Math.min(selected.size(), (long) offset + limit);
                json.writeArrayFieldStart("elements");
                for (int i = offset; i < end; i++) {
                    writeFlat(json, selected.get(i), set, ids, attributes);
                }
                json.writeEndArray();
                json.writeBooleanField("truncated", end < selected.size());
            }
        }
        json.writeEndObject();
        json.flush();
    }

    private static void writeNode(JsonGenerator json, IElement e, IElement parent, Set<IElement> selected, Function<IElement, Long> ids,
            List<IAttribute> attributes) throws IOException {
        json.writeStartObject();
        json.writeStringField("name", e.getName());
        writeId(json, ids.apply(e));
        json.writeStringField("type", type(e));
        if (parent != null) {
            writeWeight(json, e, parent);
        }
        writeAttributes(json, e, attributes);
        List<IElement> children = selectedChildren(e, selected);
        if (!children.isEmpty()) {
            json.writeArrayFieldStart("children");
            for (IElement c : children) {
                writeNode(json, c, e, selected, ids, attributes);
            }
            json.writeEndArray();
        }
        json.writeEndObject();
    }

    private static void writeFlat(JsonGenerator json, IElement e, Set<IElement> selected, Function<IElement, Long> ids, List<IAttribute> attributes)
            throws IOException {
        json.writeStartObject();
        json.writeStringField("name", e.getName());
        writeId(json, ids.apply(e));
        json.writeStringField("type", type(e));
        json.writeArrayFieldStart("parents");
        for (IElement p : parents(e)) {
            if (selected.contains(p)) {
                json.writeStartObject();
                json.writeStringField("name", p.getName());
                writeWeight(json, e, p);
                json.writeEndObject();
            }
        }
        json.writeEndArray();
        json.writeNumberField("childCount", selectedChildren(e, selected).size());
        writeAttributes(json, e, attributes);
        json.writeEndObject();
    }

    /**
     * The id of an element in the OLAP database, by its name in the database's own dimension; null for an element only colibri
     * has. Not the element's own {@code getId()}: the tree of a user with access restrictions numbers its elements itself.
     */
    static Function<IElement, Long> databaseIds(IDimension database) {
        return e -> {
            IElement stored = database.getElementByName(e.getName());
            return stored == null ? null : stored.getId();
        };
    }

    private static void writeId(JsonGenerator json, Long id) throws IOException {
        if (id != null) {
            json.writeNumberField("id", id);
        }
    }

    private static void writeWeight(JsonGenerator json, IElement e, IElement parent) throws IOException {
        Double weight = null;
        try {
            weight = e.getWeight(parent);
        } catch (Exception notAvailable) {
            // no weight from this driver
        }
        if (weight != null) {
            json.writeNumberField("weight", weight);
        }
    }

    static void writeAttributes(JsonGenerator json, IElement e, List<IAttribute> attributes) throws IOException {
        if (attributes.isEmpty()) {
            return;
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (IAttribute a : attributes) {
            String v = "";
            try {
                v = a.evaluate(e, false).toString(); // as a View shows it (IAttribute.text)
            } catch (Exception notSet) {
                // no value on this element
            }
            if (!v.isEmpty()) {
                values.put(a.getName(), v);
            }
        }
        json.writeObjectFieldStart("attributes");
        for (Map.Entry<String, String> v : values.entrySet()) {
            json.writeStringField(v.getKey(), v.getValue());
        }
        json.writeEndObject();
    }

    private static List<IElement> selectedChildren(IElement e, Set<IElement> selected) {
        List<IElement> result = new ArrayList<>();
        try {
            for (IElement c : e.getChildren()) {
                if (selected.contains(c)) {
                    result.add(c);
                }
            }
        } catch (Exception e1) {
            throw new IllegalStateException("children of " + e.getName() + ": " + message(e1), e1);
        }
        return result;
    }

    private static IElement[] parents(IElement e) {
        try {
            IElement[] parents = e.getParents();
            return parents != null ? parents : new IElement[0];
        } catch (Exception e1) {
            throw new IllegalStateException("parents of " + e.getName() + ": " + message(e1), e1);
        }
    }

    private static String type(IElement e) {
        return e.getType() != null ? e.getType().name() : null;
    }

    static String message(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }
}
