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
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.etl.core.node.tree.ITreeManager.ElementExpansion;
import com.proclos.joc.IElement.ElementOperation;

public final class DynamicElementPayloads {

    private DynamicElementPayloads() {
    }

    @Schema(name = "OlapDynamicElement", description = "A dynamic element of a dimension: global when viewId is null, otherwise local "
            + "to that view. On POST, dimensionId and name are required. On PUT, omitted (null) fields are left unchanged and a given "
            + "'filters' list replaces all filter rows; dimensionId and viewId cannot be changed.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DynamicElementPayload {
        public Long id;
        @Schema(description = "The version (changes with every save): give it back on PUT (field version or If-Match) to be refused with 409 "
                + "when the element was changed meanwhile; left out, the change is made regardless.")
        public Integer version;
        public Long dimensionId;
        @Schema(readOnly = true)
        public String dimensionName;
        @Schema(description = "Set for a view-local element, null for a global one.")
        public Long viewId;
        public String name;
        @Schema(description = "Tags: words of the global tag list, stored on the object as text. Replaces the former label.")
        public List<String> tags;
        public String description;
        @Schema(description = "FILTER: rule rows in 'filters'. EXPLICIT: explicit element selection (filters with operator=equal). "
                + "TIME: calendar script in 'script'. COMPOSITION / ALL_THE_REST: combine other dynamic elements -- each filter row "
                + "references one by tree name in 'value' or by id in 'attribute'. RANKING: elements ranked by a value of the cube "
                + "(ABC classes, top N, top share, condition), configured in 'script', no filter rows.")
        public DynamicType type;
        @Schema(description = "Consolidation operation; SCRIPT only for EXPLICIT. Defaults to SUM.")
        public ElementOperation operation;
        public ElementExpansion expansion;
        public Boolean visible;
        public Integer levelOpen;
        public String orderProperty;
        public Boolean orderMode;
        public Boolean calcConsolidates;
        public Boolean showSingleRoot;
        public Boolean active;
        @Schema(description = "TIME: calendar XML; EXPLICIT+SCRIPT: the formula, e.g. return Employees ? Total_Pay / Employees : 0 "
                + "(+ - * / % **, comparisons, && || !, condition ? a : b, abs min max round; an element by its name with _ for spaces, or as it is in "
                + "square brackets; 400 for a formula that can't be calculated or names an element not in 'filters'); RANKING: its configuration, e.g. "
                + "<ranking method=\"abc\" base=\"Alle Kunden\" thresholds=\"80,95\" classes=\"A,B,C\"><value dimension=\"Kennzahl\" element=\"Umsatz\"/></ranking> "
                + "(method abc|top|share|condition, order top|bottom, members leaves|children, count, share, condition, rest).")
        public String script;
        @Schema(description = "Name of the element this produces in the dimension tree ('*' prefix global, '·' prefix view-local).", readOnly = true)
        public String treeName;
        public List<ElementFilterPayload> filters;
    }

    @Schema(name = "OlapElementFilter", description = "One rule row (ElementAccess) of a dynamic element. Rows apply in sortOrder.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ElementFilterPayload {
        public Long id;
        @Schema(description = "Defaults to list position on create.")
        public Integer sortOrder;
        @Schema(description = "accept (default): add what the rule finds; deny: remove it; restrict: keep only it (\"keep only\" in the UI).")
        public ElementAccess.Logic accept;
        @Schema(description = "Defaults to equal.")
        public ElementAccess.Operator operator;
        @Schema(description = "Defaults to rootToBases.")
        public ElementAccess.Mode mode;
        public String value;
        @Schema(description = "Attribute to match on (null = element name); for COMPOSITION/ALL_THE_REST the referenced dynamic element id.")
        public String attribute;
        public Boolean ignoreCase;
        public Double weight;
        @Schema(description = "Block of rules, counted from 0 (default; returned as null). The rules of a block apply in sortOrder; an element is selected if "
                + "any block selects it.")
        public Integer block;
        public Boolean active;
    }
}
