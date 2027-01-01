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
package com.proclos.colibriweb.rest;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The error answer of the ETL, OLAP and PAD APIs. */
@Schema(name = "ApiError", description = "An error of the ETL, OLAP or PAD API")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiError {

    @Schema(description = "The HTTP status")
    public int status;

    public String error;

    @Schema(description = "The single problems, if there are several (a validation's messages)")
    public List<String> problems;

    public ApiError() {
    }

    public ApiError(int status, String error, List<String> problems) {
        this.status = status;
        this.error = error;
        this.problems = problems == null || problems.isEmpty() ? null : problems;
    }
}
