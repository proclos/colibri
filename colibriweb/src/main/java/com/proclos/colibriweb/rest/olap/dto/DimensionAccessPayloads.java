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
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.ElementFilterPayload;

public final class DimensionAccessPayloads {

    private DimensionAccessPayloads() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "OlapDimensionAccess", description = "An access rule (dimension restriction): the members of its group see only the elements "
            + "its filter rows select in its dimension. A user in several groups with rules on the dimension sees what any of them selects; "
            + "without such a rule, the whole dimension. A rule without a working row (active, with a value) allows nothing. The rows work as a dynamic element's.")
    public static class DimensionAccessPayload {
        public Long id;
        @Schema(description = "The version (changes with every save): give it back on PUT (field version or If-Match) to be refused with 409 "
                + "when the rule was changed meanwhile; left out, the change is made regardless.")
        public Integer version;
        @Schema(description = "The managed dimension; required on create, can't be changed.")
        public Long dimensionId;
        @Schema(readOnly = true)
        public String dimensionName;
        @Schema(readOnly = true)
        public Long connectionId;
        public String name;
        public String description;
        @Schema(description = "The group (name) whose members the rule restricts; required on create. Without the KJUB admin role only one of "
                + "the caller's own groups, as in KJUB.")
        public String group;
        @Schema(description = "The filter rows, in order. Given on an update: replaces all rows.")
        public List<ElementFilterPayload> filters;
    }

    @Schema(name = "OlapDimensionAccessElements", description = "The elements a rule lets its group see.")
    public static class DimensionAccessElements {
        public long count;
        @Schema(description = "Their names, at most 'limit' of them, in the dimension's order.")
        public List<String> names;
        public boolean truncated;
    }
}
