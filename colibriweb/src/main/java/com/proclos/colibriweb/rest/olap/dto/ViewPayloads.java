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
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.entity.olap.RowSumMode;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;

/**
 * View payloads. The layout part mirrors the {@code <view>} XML that
 * {@code LayoutDetail.saveAsXML()} writes into {@code Component.xml} -- see
 * {@code rest.olap.ViewLayoutCodec} for the exact mapping.
 */
public final class ViewPayloads {

    private ViewPayloads() {
    }

    @Schema(name = "OlapViewSummary")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ViewSummary {
        public Long id;
        @Schema(description = "The version (changes with every save): give it back on PUT (field version or If-Match) to be refused with 409 when the view was changed meanwhile")
        public Integer version;
        public Long projectId;
        public Long connectionId;
        public String name;
        @Schema(description = "Tags: words of the global tag list, stored on the object as text. Replaces the former label.")
        public List<String> tags;
        @Schema(description = "OLAP cube the view reads from.")
        public String cube;
        @Schema(description = "Comma-joined row dimension names (display summary, derived from the layout).", readOnly = true)
        public String rows;
        @Schema(description = "Comma-joined column dimension names (display summary, derived from the layout).", readOnly = true)
        public String columns;
        public Boolean active;
        @Schema(description = "view: a View of the KJUB view list; dashboard: a chart view inside a dashboard; dashboardFilter: a "
                + "dashboard's filter view (its selections apply to the dashboard's other views, no data of its own). Change "
                + "dashboard views only together with their dashboard.", readOnly = true, enumeration = { "view", "dashboard", "dashboardFilter" })
        public String kind;
        @Schema(description = "The dashboard a dashboard or dashboardFilter view belongs to.", readOnly = true)
        public Long dashboardId;
    }

    @Schema(name = "OlapView", description = "A View. On POST, projectId, connectionId, name and cube are required. On PUT, "
            + "omitted (null) fields are left unchanged; a given layout replaces the stored one entirely. "
            + "projectId and cube cannot be changed after creation; connectionId moves the View to another connection of its project.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ViewPayload extends ViewSummary {
        public String title;
        public String description;
        @Schema(description = "Number format pattern, e.g. '#,##0.00' -- see GET /api/olap/cell-formats?includeBuiltIn=true.")
        public String numberFormat;
        public String language;
        @Schema(description = "Zero suppression (supersedes the legacy zeroSuppression flag, which isn't exposed).")
        public ZeroSupMode zeroSupMode;
        @Schema(description = "0 = unlimited.")
        public Integer maxRows;
        public RowSumMode appendRowSum;
        public Boolean breakLines;
        public Boolean drillthroughEnabled;
        @Schema(description = "Axis layout. Omitted on POST: the view is created without layout and the JSF editor builds its "
                + "default layout on first open (same as a view created in the UI).")
        public ViewLayout layout;
        @Schema(description = "Only in the answer to a move to another connection (PUT with connectionId): what the move left out, "
                + "such as dimensions the new cube lacks.", readOnly = true)
        public List<String> notes;
    }

    @Schema(name = "OlapViewLayout", description = "Axis assignment. Each list is ordered: order is the nesting order on that axis. "
            + "Cube dimensions not mentioned anywhere are added as filters with their root elements when the view is opened.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ViewLayout {
        public List<AxisDimension> rows;
        public List<AxisDimension> columns;
        public List<AxisDimension> filters;
        @Schema(description = "Stored as <passive> in the XML (the UI calls this role 'Unused').")
        public List<AxisDimension> unused;
        public Sort sort;
    }

    @Schema(name = "OlapAxisDimension")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AxisDimension {
        @Schema(description = "OLAP dimension name.", required = true)
        public String dimension;
        @Schema(description = "Display attribute (OLAP attribute or synthetic attribute name), e.g. 'Name'.")
        public String attribute;
        @Schema(description = "ManagedAttribute id when 'attribute' is a synthetic attribute; filled in automatically on write when omitted.")
        public Long attributeId;
        @Schema(description = "Selected elements, in display order. Empty/omitted: the dimension's root elements, the total root first.")
        public List<SelectedElement> selectedElements;
        @Schema(description = "Measures/time dimensions only: per-element 'measureformat' attribute overrides (element name -> format).")
        public Map<String, String> measureFormats;
    }

    @Schema(name = "OlapSelectedElement", description = "A real element ('path') or a dynamic element ('dynamicElementId'). GET returns both for dynamic elements "
            + "(path = its tree name, or tree name + child for an element inside a dynamic element's tree). On write with "
            + "dynamicElementId, a given path is kept as-is, else the current tree name is used; a GET body can be PUT back unchanged.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SelectedElement {
        @Schema(description = "Element path from a root to the element, e.g. ['Alle Jahre', '2024']. The last entry is the element "
                + "itself; the parents disambiguate elements that occur under several parents. A dynamic element is named by its "
                + "tree name: '*' + name for a global one, '·' (U+0387) + name for one of this view, e.g. ['*Last 12 months'].")
        public List<String> path;
        @Schema(description = "Marks the element selected as the active filter value (one per dimension; if several are marked, the last one wins).")
        public Boolean active;
        @Schema(description = "Advanced, round-tripped as-is: limits this element's expansion to specific sections, each a list of "
                + "backslash-joined element paths of the outer dimensions. Omit for 'expanded everywhere'.")
        public List<List<String>> sections;
        @Schema(description = "Expanded: the element's current children follow it when the view is read (they are not listed "
                + "here unless one of them is itself open or active). A View saved in the editor stores expansions this way where "
                + "they are all of the element's children.")
        public Boolean open;
        @Schema(description = "Sections the children of an open element are shown in, as 'sections'; omit for everywhere.")
        public List<List<String>> openSections;
    }

    @Schema(name = "OlapViewSort", description = "Grid sort. by=column: sort rows by the value column identified by 'tuple' "
            + "(column dimension name -> element path). by=row: sort by a row dimension's attribute column. "
            + "by=raw: an unrecognized legacy key, round-tripped as-is in 'raw'.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Sort {
        @Schema(enumeration = { "column", "row", "raw" }, required = true)
        public String by;
        public Map<String, List<String>> tuple;
        public String dimension;
        @Schema(description = "by=row: index into the row dimension's displayed attribute columns (0 = first).")
        public Integer attributeIndex;
        public String raw;
        public Boolean descending;
    }
}
