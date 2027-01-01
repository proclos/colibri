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

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

public final class CellFormatPayloads {

    private CellFormatPayloads() {
    }

    @Schema(name = "OlapCellFormat", description = "A number format selectable as a View's numberFormat. Custom formats are stored "
            + "globally (not per project); built-in formats have no id.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CellFormatPayload {
        public Long id;
        @Schema(description = "Generic pattern -- the value to use as a View's numberFormat.")
        public String pattern;
        @Schema(description = "Sample number used to preview the format.")
        public Double label;
        @Schema(description = "The sample number rendered with this format (default locale).")
        public String preview;
        public Boolean groupingUsed;
        public Boolean percentUsed;
        public Boolean currencyUsed;
        public Integer minimumIntegerDigits;
        public Integer minimumFractionDigits;
        public Integer maximumFractionDigits;
        public Boolean builtIn;
    }

    @Schema(name = "OlapCreateCellFormat")
    public static class CreateCellFormatRequest {
        @Schema(description = "java.text.DecimalFormat pattern, e.g. '#,##0.0' or '#0.00 %'; currency formats use the placeholder '\u00a4', e.g. '\u00a4 #,##0.00'.", required = true)
        public String pattern;
        @Schema(description = "Sample number for previews (defaults to 1234.56).")
        public Double label;
    }
}
