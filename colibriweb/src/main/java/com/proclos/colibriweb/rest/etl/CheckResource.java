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

package com.proclos.colibriweb.rest.etl;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * Checks and descriptions for the design of a project ({@link EtlChecks}), the same as the ETL MCP server's tools. Nothing is
 * written. Not {@code @Transactional}, as {@link DataResource}.
 */
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "ETL checks")
public class CheckResource {

    @Inject
    EtlRestSupport support;

    @Inject
    EtlChecks checks;

    @POST
    @Path("/{scope}/{name}/profile")
    @Operation(summary = "Profile a component's data", description = "Of an extract or transform: per column its type, empty and distinct values, range, and the "
            + "values of columns with few of them; between columns, which value determines which (levels of a hierarchy). The body is optional; "
            + "xml, connection and query are for adhoc/profile. variables need the manage permission.")
    public EtlPayloads.Profile profile(@PathParam("project") String project, @PathParam("scope") String scope, @PathParam("name") String name,
            EtlPayloads.ProfileRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.ProfileRequest request = body != null ? body : new EtlPayloads.ProfileRequest();
        if (request.xml != null || request.query != null) {
            throw EtlApiException.badRequest("xml and query are for adhoc/profile");
        }
        return checks.profile(project, scope, name, request);
    }

    @POST
    @Path("/adhoc/profile")
    @Operation(summary = "Profile data that is not stored", description = "As a component's profile, of xml (an extract or a transform), or of connection and query (one "
            + "statement that only reads). Needs the manage permission, as adhoc/data.")
    public EtlPayloads.Profile adhocProfile(@PathParam("project") String project, EtlPayloads.ProfileRequest body) throws Exception {
        support.requirePermission(Security.MANAGE);
        return checks.profile(project, null, null, body != null ? body : new EtlPayloads.ProfileRequest());
    }

    @POST
    @Path("/loads/{name}/check")
    @Operation(summary = "Dry run of a cube load", description = "Reads the load's source and compares it with the OLAP database as the load would, without writing: values that "
            + "are no elements or consolidated ones, whether the cube exists with these dimensions, rows sharing a cell. ok: no problems; complete: every row was read. "
            + "With sourceXml another source, not stored (needs manage, as variables).")
    public EtlPayloads.LoadCheck load(@PathParam("project") String project, @PathParam("name") String name, EtlPayloads.LoadCheckRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.LoadCheckRequest request = body != null ? body : new EtlPayloads.LoadCheckRequest();
        if (request.xml != null) {
            throw EtlApiException.badRequest("xml is for adhoc/check");
        }
        return checks.load(project, name, request);
    }

    @POST
    @Path("/adhoc/check")
    @Operation(summary = "Dry run of a cube load that is not stored", description = "As a stored load's check, of the Cube load in xml. Needs the manage permission.")
    public EtlPayloads.LoadCheck adhocLoad(@PathParam("project") String project, EtlPayloads.LoadCheckRequest body) throws Exception {
        support.requirePermission(Security.MANAGE);
        if (body == null || body.xml == null || body.xml.isBlank()) {
            throw EtlApiException.badRequest("xml is required");
        }
        return checks.load(project, null, body);
    }

    @GET
    @Path("/jobs/{name}/check")
    @Operation(summary = "Check a job without running it", description = "How it runs, sub-jobs expanded, and the problems: a cube load before the loads of its dimensions, "
            + "parallel steps writing the same object, cycles, loads that are not run. 404 if the project has no active job of that name.")
    public EtlPayloads.JobCheckResult job(@PathParam("project") String project, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        EtlPayloads.JobCheckResult result = checks.job(project, name);
        if (!result.exists) {
            throw EtlApiException.notFound("Active job", name);
        }
        return result;
    }

    @GET
    @Path("/olap")
    @Operation(summary = "The OLAP databases a project reaches", description = "Through its active OLAP connections (or one, connection): each database once, with its cubes and dimensions.")
    public List<EtlPayloads.OlapDatabase> olap(@PathParam("project") String project, @QueryParam("connection") String connection) {
        support.requirePermission(Security.VIEW);
        return checks.olap(project, connection == null || connection.isBlank() ? null : connection);
    }

    @GET
    @Path("/connections/{name}/selectors")
    @Operation(summary = "What a connection's metadata can list", description = "The selectors (tables, columns, keys, worksheets, cubes, ...) with the filters each takes: "
            + "the settings of the connection's metadata read (selector and filters).")
    public EtlPayloads.ConnectionMetadata selectors(@PathParam("project") String project, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        return checks.selectors(project, name);
    }
}
