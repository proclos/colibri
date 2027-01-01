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

import java.util.ArrayList;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.proclos.colibriweb.system.SystemStatus;
import com.proclos.colibriweb.system.TaskController;

/**
 * The status answer of the ETL and OLAP APIs ({@code GET /api/etl/status}, {@code /api/olap/status}; a private part's
 * API may use it too): the server answers, its version and build, and, where the caller is authenticated, the
 * caller with its roles; the OLAP API adds the scope's write permissions, the ETL API's {@code /status/details} the
 * server's state.
 */
@Schema(name = "ApiStatus", description = "The server answers: version and build; for an authenticated call the caller and its roles.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiStatus {

    public String status;
    @Schema(description = "Application version, e.g. 42.1.0: the Maven version it was built with")
    public String version;
    @Schema(description = "Build: the abbreviated git commit the server was built from (empty without build information)")
    public String build;
    @Schema(description = "Time of that commit, dd.MM.yyyy HH:mm, as the build wrote it")
    public String buildTime;
    @Schema(description = "The caller (not in the public ETL status)")
    public String user;
    @Schema(description = "The caller's roles, sorted")
    public List<String> roles;
    @Schema(description = "OLAP API only: write permissions held in the OLAP scope: edit (update), manage (create), admin (delete)")
    public List<String> permissions;

    /** Fills the public part: status, version, build. */
    public ApiStatus server() {
        status = "ok";
        version = SystemStatus.applicationVersion();
        build = TaskController.instance().getVersion();
        buildTime = TaskController.instance().getVersionDate();
        return this;
    }

    /** Fills the public part and the caller (synced as every API call does) with its roles. */
    public ApiStatus caller(ApiSupport support) {
        server();
        user = support.currentUser().getUsername();
        roles = new ArrayList<>(support.identity().getRoles());
        roles.sort(null);
        return this;
    }

    public static ApiStatus of(ApiSupport support) {
        return new ApiStatus().caller(support);
    }
}
