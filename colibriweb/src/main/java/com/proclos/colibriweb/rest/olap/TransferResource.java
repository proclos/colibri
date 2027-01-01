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

import java.io.File;
import java.net.InetAddress;
import java.nio.file.Files;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.olap.transfer.OlapTransfer;
import com.proclos.colibriweb.olap.transfer.OlapTransferService;
import com.proclos.colibriweb.olap.transfer.OlapTransferTarget;
import com.proclos.colibriweb.olap.transfer.TransferClient.SourceException;
import com.proclos.colibriweb.olap.transfer.OlapTransferService.TransferRefusedException;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.util.Downloads;
import com.proclos.etl.core.config.Settings;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * OLAP database transfers (plan {@code olap-transfer.md}). The source side: the catalog of this installation's shareable own
 * databases, one database's modification time and state, and its export; another installation calls them, with the shared
 * Keycloak client and a user that has the OLAP scope's admin permission here. The target side: the configured source's databases
 * with what this installation has of them, its copies, transfer (or refresh) and detach.
 */
@Transactional
@Path("/api/olap/transfer")
@Tag(name = "OLAP transfer")
public class TransferResource {

    /** Response headers of an export. */
    public static final String SHA256_HEADER = "X-Colibri-Sha256";
    public static final String MODIFIED_HEADER = "X-Colibri-Modified";

    @Inject
    OlapRestSupport support;

    @Inject
    OlapTransferService transfers;

    @Inject
    OlapTransferTarget target;

    /** A copy taken from the source, as the target lists it. */
    public record CopyInfo(String name, String source, Long sourceModified, String transferredAt, String checkedAt, Long size, String state, String error,
            Integer cooldownMinutes, boolean transferring) {

        static CopyInfo of(OlapTransfer t, boolean transferring) {
            return new CopyInfo(t.getDatabaseName(), t.getSource(), t.getSourceModified(), t.getTransferredAt() != null ? t.getTransferredAt().toString() : null,
                    t.getCheckedAt() != null ? t.getCheckedAt().toString() : null, t.getSize(), t.getState() != null ? t.getState().name().toLowerCase() : null,
                    t.getError(), t.getCooldownMinutes(), transferring);
        }
    }

    /** A database of the source and what this installation has of it ({@code here}: copy, own database of this name, not here). */
    public record SourceDatabaseInfo(String name, boolean loaded, Long cells, String here, CopyInfo copy, String lastFailure) {
    }

    public record SourceInfo(String source, String url, List<SourceDatabaseInfo> databases) {
    }

    public record Catalog(String installation, List<OlapTransferService.CatalogEntry> databases) {
    }

    /** This installation's name in catalogs: {@code colibri.olap.transfer.name}, else the host name. */
    static String installationName() {
        String name = Settings.getInstance().getExternalProperties().getProperty("colibri.olap.transfer.name", "");
        if (!name.isBlank()) {
            return name;
        }
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "colibri";
        }
    }

    /** Copies are part of the subscription: 501 where this installation's engine is not the embedded one. */
    static void requireAvailable() {
        if (!OlapTransferService.available()) {
            throw new OlapApiException(Status.NOT_IMPLEMENTED, OlapTransferService.NEEDS_EMBEDDED);
        }
    }

    @GET
    @Path("/catalog")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "The shareable own databases of this installation", description = "Loads nothing; modification times per database come from the database's own endpoint. 501 without the embedded engine (copies are part of the subscription), as every endpoint here.")
    public Catalog catalog() {
        support.requirePermission(Security.ADMIN);
        requireAvailable();
        return new Catalog(installationName(), transfers.catalog());
    }

    @GET
    @Path("/databases/{name}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "A shareable own database: modification time, whether it is settled, its cubes", description = "Loads the database if needed and unloads it again.")
    public OlapTransferService.DatabaseDescription database(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        requireAvailable();
        try {
            return transfers.describe(name);
        } catch (TransferRefusedException e) {
            throw refused(e);
        }
    }

    @GET
    @Path("/databases/{name}/export")
    @Produces({ "application/zip", MediaType.APPLICATION_JSON })
    @Operation(summary = "Export a shareable own database that is settled", description = "The backup zip; headers X-Colibri-Sha256 and X-Colibri-Modified. 409 while it has unsaved changes, 429 while another export runs.")
    public Response export(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        requireAvailable();
        OlapTransferService.Export export;
        try {
            export = transfers.export(name);
        } catch (TransferRefusedException e) {
            throw refused(e);
        }
        File file = export.file();
        StreamingOutput body = out -> {
            try {
                Files.copy(file.toPath(), out);
            } finally {
                file.delete();
            }
        };
        Response.ResponseBuilder response = Response.ok(body, "application/zip").header("Content-Length", file.length())
                .header("Content-Disposition", Downloads.attachment(name.replace(" ", "") + ".zip")).header(SHA256_HEADER, export.sha256());
        if (export.modified() != null) {
            response.header(MODIFIED_HEADER, export.modified());
        }
        return response.build();
    }

    /** The body of a sharing change. */
    public static class SharingRequest {
        public boolean privateDatabase;
    }

    public record Sharing(String name, String sharing) {
    }

    @PUT
    @Path("/sharing/{name}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Set an own database private (it never leaves this installation) or shareable again", description = "As the OLAP explorer's private/shareable button. 404 for a database that isn't an own normal one.")
    public Sharing sharing(@PathParam("name") String name, SharingRequest body) {
        support.requirePermission(Security.ADMIN);
        requireAvailable();
        var db = OlapDatabases.connection().getDatabaseByName(name);
        if (db == null || db.getType() != com.proclos.joc.IDatabase.DatabaseType.DATABASE_NORMAL || transfers.isTransferred(name)) {
            throw OlapApiException.notFound("Own database", name);
        }
        transfers.setPrivate(name, body != null && body.privateDatabase);
        return new Sharing(name, transfers.isPrivate(name) ? "private" : "shareable");
    }

    private void requireShareable(String database) {
        requireAvailable();
        if (!transfers.isShareable(OlapDatabases.connection().getDatabaseByName(database))) {
            throw new OlapApiException(Status.NOT_FOUND, "No shareable database " + database + " here");
        }
    }

    @GET
    @Path("/drillthrough/{database}/{cube}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Whether this installation has drill-through data for a cube of a shareable database")
    public com.proclos.colibriweb.olap.transfer.TransferDrillthrough.Availability drillthroughAvailability(@PathParam("database") String database,
            @PathParam("cube") String cube) {
        support.requirePermission(Security.ADMIN);
        requireShareable(database);
        return com.proclos.colibriweb.olap.transfer.TransferDrillthrough.availability(support.em(), database, cube);
    }

    @POST
    @Path("/drillthrough")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Run a drill-through for a copy at another installation", description = "Against this installation's own drill-through store of the cube; the result rows with typed columns. Within the API read limit.")
    public com.proclos.colibriweb.olap.transfer.TransferDrillthrough.Result drillthrough(com.proclos.colibriweb.olap.transfer.TransferDrillthrough.Request request) {
        support.requirePermission(Security.ADMIN);
        if (request == null || request.database() == null || request.cube() == null || request.dimensions() == null || request.elements() == null
                || request.dimensions().size() != request.elements().size()) {
            throw OlapApiException.badRequest("database, cube, and dimensions with their elements are required");
        }
        requireShareable(request.database());
        java.time.Duration limit = com.proclos.colibriweb.olap.OlapReadRegistry.apiLimit();
        var result = com.proclos.colibriweb.olap.transfer.TransferDrillthrough.run(support.em(), OlapDatabases.connection(), request,
                limit == null || limit.isZero() ? java.time.Duration.ofMinutes(10) : limit);
        org.jboss.logging.Logger.getLogger(TransferResource.class).infof("Relayed drill-through on %s.%s for %s: %s, %d rows", request.database(), request.cube(),
                support.currentUser().getUsername(), result.code(), result.rows().size());
        return result;
    }

    // ---- target side ------------------------------------------------------------------------------------------------------

    private void requireSource() {
        requireAvailable();
        if (!target.isConfigured()) {
            throw new OlapApiException(Status.NOT_FOUND, "No transfer source is configured on this installation (colibri.olap.transfer.source.url)");
        }
    }

    @GET
    @Path("/source")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "The configured source's shareable databases, with what this installation has of each")
    public SourceInfo source() {
        support.requirePermission(Security.ADMIN);
        requireSource();
        try {
            List<SourceDatabaseInfo> databases = target.sourceDatabases().stream()
                    .map(d -> new SourceDatabaseInfo(d.name(), d.loaded(), d.cells(), d.here(), d.copy() != null ? CopyInfo.of(d.copy(), target.isPending(d.name())) : null,
                            target.lastFailure(d.name())))
                    .toList();
            return new SourceInfo(target.client().getSource().name(), target.client().getSource().url(), databases);
        } catch (SourceException e) {
            throw new OlapApiException(Status.BAD_GATEWAY, e.getMessage());
        }
    }

    @GET
    @Path("/copies")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "The databases of this installation that are copies taken from a source")
    public List<CopyInfo> copies() {
        support.requirePermission(Security.ADMIN);
        return target.copies().stream().map(t -> CopyInfo.of(t, target.isPending(t.getDatabaseName()))).toList();
    }

    @POST
    @Path("/copies/{name}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Take a copy of a source database, or refresh the copy", description = "Runs in the background (202); an own database of the same name is backed up first and replaced. 409 while one runs for it.")
    public Response transfer(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        requireSource();
        if (!target.requestTransfer(name, support.currentUser().getUsername())) {
            throw OlapApiException.conflict("A transfer of " + name + " is already running");
        }
        return Response.accepted(java.util.Map.of("status", "requested", "database", name)).build();
    }

    @DELETE
    @Path("/copies/{name}")
    @Operation(summary = "Detach a copy: an own database again, writable, no more checks")
    public Response detach(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        if (!transfers.isTransferred(name)) {
            throw OlapApiException.notFound("Copy", name);
        }
        if (target.isPending(name)) {
            throw OlapApiException.conflict("A transfer of " + name + " is running");
        }
        target.detach(name);
        return Response.noContent().build();
    }

    private static OlapApiException refused(TransferRefusedException e) {
        return switch (e.getReason()) {
        case NOT_SHAREABLE -> new OlapApiException(Status.NOT_FOUND, e.getMessage());
        case NOT_SETTLED -> OlapApiException.conflict(e.getMessage());
        case BUSY -> new OlapApiException(Status.TOO_MANY_REQUESTS, e.getMessage());
        };
    }
}
