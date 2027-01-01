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

package com.proclos.colibriweb.rest.olap.dto;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Project / connection / dimension / synthetic-attribute payloads. Projects and OLAP connections
 * can be created (projects also updated); dimensions and synthetic attributes are read-only.
 * Nested lists are only filled on single-resource GETs and omitted from list responses.
 */
public final class LookupPayloads {

    private LookupPayloads() {
    }

    @Schema(name = "OlapProject", description = "On POST, name is required (unique, no .&<>\"' characters -- it is also the ETL "
            + "project locator). On PUT, omitted fields are left unchanged; the name cannot be changed.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ProjectPayload {
        public Long id;
        @Schema(description = "The version (changes with every save): give it back on PUT (field version or If-Match) to be refused with 409 when the "
                + "project was changed meanwhile; left out, the change is made regardless.")
        public Integer version;
        public String name;
        @Schema(description = "Tags of the project (read only).", readOnly = true)
        public List<String> tags;
        public String description;
        public Boolean active;
        @Schema(description = "Names of the groups whose members may see the project and its views (besides its creator). On PUT, "
                + "a given list replaces the current one.")
        public List<String> viewerGroups;
        @Schema(description = "Number of OLAP connections in the project.")
        public Integer olapConnectionCount;
        @Schema(description = "Number of Views in the project.")
        public Integer viewCount;
        @Schema(description = "OLAP connections (single-project GET only).")
        public List<ConnectionPayload> connections;
        @Schema(description = "Views (single-project GET only).")
        public List<ViewPayloads.ViewSummary> views;
    }

    @Schema(name = "OlapConnection", description = "On POST, projectId, name and database are required. The connection uses the "
            + "server of the global OLAP connection; its managed dimensions are created from the database's dimensions.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ConnectionPayload {
        public Long id;
        public Long projectId;
        public String projectName;
        public String name;
        public String description;
        @Schema(description = "OLAP database name from the connection's configuration.")
        public String database;
        public Boolean active;
        @Schema(description = "Managed dimensions (single-connection GET only).")
        public List<DimensionPayload> dimensions;
    }

    @Schema(name = "OlapDimension", description = "A ManagedDimension: colibri's metadata wrapper around one OLAP dimension of a connection. "
            + "PUT changes friendlyName and description only.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DimensionPayload {
        public Long id;
        public Long connectionId;
        @Schema(description = "OLAP dimension name -- what View layouts reference.")
        public String name;
        public String friendlyName;
        public String description;
        public Integer sortOrder;
        public Boolean active;
        public Boolean immutable;
        @Schema(description = "Global dynamic elements (not bound to a view).")
        public Integer globalDynamicElementCount;
        public Integer syntheticAttributeCount;
    }

    @Schema(name = "OlapSyntheticAttribute")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SyntheticAttributePayload {
        public Long id;
        public Long dimensionId;
        public String name;
        @Schema(description = "The attribute's tag (one at most), as a list. Replaces the former label.", readOnly = true)
        public List<String> tags;
        public String description;
        public Integer sortOrder;
        public Boolean active;
        @Schema(description = "One label of all pieces (false) or a column per piece (true).")
        public Boolean multiColumn;
        @Schema(description = "Between the pieces of a one-label attribute, at most 5 characters.")
        public String delimiter;
        @Schema(description = "The pieces in order; PUT replaces them all.")
        public List<AttributePiecePayload> pieces;
    }

    @Schema(name = "OlapSyntheticAttributePiece", description = "One piece of a synthetic attribute: an OLAP attribute's value, or the element's name.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AttributePiecePayload {
        @Schema(description = "The OLAP attribute; left out for the element's own name.")
        public String attribute;
        @Schema(description = "Column header of a multi-column attribute.")
        public String label;
        @Schema(description = "SimpleDateFormat pattern the value is read with (default yyyy-MM-dd).")
        public String dateInputFormat;
        @Schema(description = "SimpleDateFormat pattern the value is shown with, e.g. dd.MM.yyyy.")
        public String dateOutputFormat;
    }

    @Schema(name = "OlapElement", description = "One OLAP dimension element. 'path' is what a View layout's selectedElements[].path takes.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ElementPayload {
        public String name;
        @Schema(description = "The element's id in the OLAP database, as drill-through tables with ids store it.")
        public Long id;
        public List<String> path;
        @Schema(description = "palojlib element type, e.g. ELEMENT_NUMERIC (leaf), ELEMENT_CONSOLIDATED, ELEMENT_STRING.")
        public String type;
        public Integer childCount;
        @Schema(description = "Value of the requested ?attribute= (e.g. Name), if any; of a multi-column synthetic attribute its "
                + "columns' values joined by \" | \".")
        public String attributeValue;
        @Schema(description = "A multi-column synthetic attribute's values, one per column (\"\" where the element has none).")
        public List<String> attributeValues;
        @Schema(description = "Filled while depth allows.")
        public List<ElementPayload> children;
        @Schema(description = "True when children were cut off at ?limit.")
        public Boolean truncated;
    }

    @Schema(name = "DimensionQuery", description = "Selects a dimension's elements with a filter in the notation of a dimension extract.")
    public static class DimensionQueryRequest {
        @Schema(description = "XML as under a dimension extract's <query>: a <dimension> element, <conditions> blocks or bare <condition> "
                + "elements (one block). Each condition: type accept|deny|restrict, operator (equal, like, contains, between, inRange, "
                + "alpha_range, inAlphaRange, isEmpty, inLevelRange; not script), value, mode (onlyNodes default, onlyBases, onlyRoots, "
                + "nodesToBases, rootToBases, rootToNodes, rootToConsolidates), optional attribute and ignoreCase. Blocks are united. "
                + "Empty: every element. Example: <condition type=\"accept\" operator=\"like\" value=\"^Alle\" mode=\"rootToBases\"/>")
        public String filter;
        @Schema(description = "tree (default): the selected elements nested below their selected parents, complete; flat: one entry per "
                + "element with its selected parents, pageable with offset/limit")
        public String format;
        @Schema(description = "Attribute names to include; [\"*\"] for all; none by default")
        public List<String> attributes;
        @Schema(description = "Only the number of selected elements")
        public Boolean countOnly;
        @Schema(description = "flat only: first entry (default 0)")
        public Integer offset;
        @Schema(description = "flat only: most entries (default all)")
        public Integer limit;
    }

    @Schema(description = "A project's guide for interpreting its data")
    public record GuidePayload(String project, String guide) {
    }
}
