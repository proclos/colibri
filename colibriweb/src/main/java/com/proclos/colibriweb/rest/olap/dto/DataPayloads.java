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

import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.colibriweb.rest.olap.dto.ViewPayloads.ViewLayout;

/** Requests and results of the OLAP data API (/api/olap/data). */
public final class DataPayloads {

    private DataPayloads() {
    }

    @Schema(description = "Runs a saved view.")
    public static class ViewDataRequest {
        @Schema(description = "Portal role (company group) to query as: group id or name; left out, the read runs as the caller with their "
                + "dimension access rules, as KJUB shows it. Must be one of the groups the caller may select in the portal (the KJUB admin role: any); "
                + "drives the dimension restrictions.")
        public String portalRole;
        @Schema(description = "Filter overrides: dimension -> element name, *[dd.MM.yyyy-dd.MM.yyyy] (time span of a time dimension) or *[a|b|c] (sum of elements)")
        public Map<String, String> filters;
        @Schema(description = "Row limit, the page size (capped at colibri.api.limits.viewRows, 10000); default: the view's own")
        public Integer maxRows;
        @Schema(description = "Data rows to skip, for paging a view larger than the cap: read on with offset + count while truncated is true. "
                + "Default 0. The skipped rows are still computed: a later page takes longer than the first.")
        public Integer offset;
        @Schema(description = "grid (default) or records (one object per row, keyed by the row headers and per column its headers joined with ' / ', 'Rechnung / Anzahl'; a key used twice gets ' (2)')")
        public String format;
    }

    @Schema(description = "Computes a dashboard as a reader sees it, optionally after a selection.")
    public static class DashboardDataRequest {
        @Schema(description = "Selection widget clicks: row dimension -> element names (the element's name, e.g. P-1001, not its "
                + "attribute label), as clicking those rows does; several elements are aggregated as the selection widget does. "
                + "Left out: no selection, a selection widget's preselection is named (preselects), not applied.")
        public Map<String, List<String>> selections;
        @Schema(description = "Rows and labels per widget (default 20, at most 500)")
        public Integer rows;
    }

    @Schema(description = "Runs an ad-hoc view: the same layout as a saved view, not stored.")
    public static class QueryRequest extends ViewDataRequest {
        public Long connectionId;
        @Schema(description = "Optional: a saved view on the same connection whose own dynamic elements (tree names starting with "
                + "\u0387, e.g. \u0387Frei) the layout may use, besides the global ones; the caller must be able to read that view. "
                + "Its layout and settings are not used: change one of its selections ad hoc without saving it.")
        public Long viewId;
        public String cube;
        public ViewLayout layout;
        @Schema(description = "Number format pattern; default: the application default")
        public String numberFormat;
        @Schema(description = "Language tag for formatting, e.g. de-AT")
        public String language;
        public ZeroSupMode zeroSupMode;
    }

    public static class MemberResult {
        public String dimension;
        public String name;
        @Schema(description = "As the view displays it (attribute value when the view shows an attribute); on every row, also where the view "
                + "shows a repeated outer member only once")
        public String label;
        public Long id;
        public int level;
        public boolean leaf;
    }

    public static class CellResult {
        @Schema(description = "Raw numeric value, null for empty or text cells")
        public Double value;
        public String formatted;
    }

    public static class RowResult {
        public List<MemberResult> members;
        public List<CellResult> cells;
    }

    public static class DataResult {
        public String cube;
        public List<String> rowDimensions;
        @Schema(description = "Labels of the row header columns (dimension names, or attribute names for multi-column attributes)")
        public List<String> rowHeaders;
        public List<String> columnDimensions;
        @Schema(description = "Per data column: its header per column dimension, each column its whole tuple (a merged header cell of the view repeated)")
        public List<List<String>> columns;
        @Schema(description = "grid format only")
        public List<RowResult> rows;
        @Schema(description = "records format only")
        public List<Map<String, Object>> records;
        @Schema(description = "Rows returned")
        public int count;
        @Schema(description = "Data rows skipped before these (the request's offset)")
        public int offset;
        @Schema(description = "More rows follow: read on with offset + count")
        public boolean truncated;
    }

    @Schema(description = "Ad-hoc cube read (KJUB admin role only): a cube extract's query, filters per dimension in the extract notation; "
            + "no view semantics or restrictions. Options given here win over the query's attributes.")
    public static class CubeQueryRequest {
        public Long connectionId;
        @Schema(description = "Default: the query's <cube name>")
        public String cube;
        @Schema(description = "XML of a cube extract: the whole <extract>, its <query>, or <dimension name=\"...\"> elements with <condition>s or "
                + "<conditions> blocks (as in a dimension extract; not the operator script). A dimension listed without conditions: all its elements. "
                + "Example: <dimension name=\"Event\"><condition type=\"accept\" operator=\"equal\" value=\"e9-101\" mode=\"rootToBases\"/></dimension>")
        public String query;
        @Schema(description = "Besides or instead of query: dimension -> filter XML (<condition>s or <conditions> blocks)")
        public Map<String, String> filters;
        @Schema(description = "Dimensions without a filter: onlyBases (default, as a cube extract), onlyRoots, rootToBases")
        public String defaultMode;
        @Schema(description = "Default false, as a cube extract")
        public Boolean useRules;
        @Schema(description = "Default true")
        public Boolean ignoreEmptyCells;
        @Schema(description = "BOTH (default), ONLY_NUMERIC, ONLY_STRING")
        public String cellType;
        @Schema(description = "Most cells (default all); truncated tells whether more existed")
        public Integer limit;
    }

    @Schema(description = "Raw cell read (KJUB admin role only): the cartesian product of the given elements per dimension, no view semantics or restrictions.")
    public static class CellsRequest {
        public Long connectionId;
        public String cube;
        @Schema(description = "dimension -> element names; every cube dimension must be given")
        public Map<String, List<String>> area;
        @Schema(description = "Most cells (default all); truncated tells whether more existed")
        public Integer limit;
        @Schema(description = "Leave out empty cells (default true)")
        public Boolean skipEmpty;
    }

    @Schema(description = "Ranks the elements below an element of one dimension by a value.")
    public static class RankRequest {
        public Long connectionId;
        public String cube;
        @Schema(description = "The dimension whose elements are ranked")
        public String dimension;
        @Schema(description = "The element to rank below; default: the dimension's single top element")
        public String parent;
        @Schema(description = "The element of the MEASURE dimension to rank by; left out for a cube without one")
        public String measure;
        @Schema(description = "dimension -> element for the other dimensions; default: their single top element")
        public Map<String, String> select;
        @Schema(description = "How many (default 10, at most 1000)")
        public Integer limit;
        @Schema(description = "The smallest first (default false)")
        public Boolean smallest;
        @Schema(description = "Levels below the parent: 1 its children (default), 0 all its base elements. A branch that ends earlier contributes its base element.")
        public Integer depth;
    }

    @Schema(description = "Reads the cells of chosen elements.")
    public static class ValuesRequest {
        public Long connectionId;
        public String cube;
        @Schema(description = "dimension -> element names; a dimension left out: its single top element. At most 100,000 cells")
        public Map<String, List<String>> select;
    }

    @Schema(description = "Which attribute values to read; everything optional.")
    public static class AttributeValuesRequest {
        @Schema(description = "OLAP or composite attributes; default: every OLAP attribute")
        public List<String> attributes;
        @Schema(description = "Element names; default: see parent")
        public List<String> elements;
        @Schema(description = "An element whose children to read; without elements and parent: the dimension from the top down")
        public String parent;
        @Schema(description = "Elements at most (default 1000, at most 10,000)")
        public Integer limit;
    }
}
