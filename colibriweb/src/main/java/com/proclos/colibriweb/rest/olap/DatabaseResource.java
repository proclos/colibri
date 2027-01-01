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

import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.system.Security;
import com.proclos.joc.IConnection;
import com.proclos.joc.IDatabase;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The databases of the shared OLAP connection by name: the list, load and unload (one or several, {@link OlapDatabases}), their
 * management as in the OLAP explorer (create, delete, rename, save, compact, read-only, sharing; delete of a cube or dimension), backup and restore (moved here from the
 * ETL API; used by {@code SyncJob}). Needs the admin permission of the OLAP scope, since such a
 * database belongs to no project.
 */
@Transactional
@Path("/api/olap/databases")
@Tag(name = "OLAP databases")
public class DatabaseResource {

    @Inject
    OlapRestSupport support;

    /** The body of a bulk unload: {@code names}, or {@code keepPreloaded} (every loaded database except the preloaded ones). */
    public static class UnloadRequest {
        public List<String> names;
        public boolean keepPreloaded;
        public boolean force;
    }

    /** The body of a create: the new database's name. */
    public static class CreateRequest {
        public String name;
    }

    /** The body of a rename. */
    public static class RenameRequest {
        public String newName;
    }

    /** The body of a settings change: what is null stays. */
    public static class SettingsRequest {
        public Boolean readOnly;
        @org.eclipse.microprofile.openapi.annotations.media.Schema(description = "Private: other installations can't take a copy; false: shareable")
        public Boolean privateDatabase;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "The databases of the shared OLAP connection", description = "Loaded or not; memory, cells and dimensions when loaded (the "
            + "OLAP explorer's figures); unsaved changes and, with them, the last write (embedded engine); whether in the preload list. Loads nothing.")
    public List<OlapDatabases.DatabaseInfo> list() {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.list();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a database", description = "{\"name\": ...}; as the OLAP explorer's create. 409 when it exists.")
    public Response create(CreateRequest request) {
        support.requirePermission(Security.ADMIN);
        return Response.status(Response.Status.CREATED).entity(OlapDatabases.create(request != null ? request.name : null)).build();
    }

    @GET
    @Path("/{name}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "One database", description = "The list's figures, its sharing (shareable, private, or why not shared) and the "
            + "projects' OLAP connections that name it; its cubes: GET /{name}/cubes. Loads nothing.")
    public OlapDatabases.DatabaseDetail get(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.detail(support.em(), name);
    }

    @DELETE
    @Path("/{name}")
    @Operation(summary = "Delete a database", description = "As the OLAP explorer's delete; cannot be undone (take a backup first). 409 for a "
            + "system database, and while project connections name it (their loads would create it again), unless force=true.")
    public Response delete(@PathParam("name") String name, @QueryParam("force") boolean force) {
        support.requirePermission(Security.ADMIN);
        OlapDatabases.delete(support.em(), name, force);
        return Response.noContent().build();
    }

    @GET
    @Path("/{name}/cubes")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "The cubes of a database", description = "All of them, attribute and system cubes too (type), each with its dimensions "
            + "in the order of a cell's coordinates, filled cells, memory and locks; uncompactedCells were written since the last compaction "
            + "(POST .../cubes/{cube}/compact folds them into compactedCells). Loads nothing: a database not in memory answers loaded false "
            + "and no cubes (POST /{name}/load first). Legacy Palo has no figures but the cells.")
    public OlapDatabases.Cubes cubes(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.cubes(name);
    }

    @DELETE
    @Path("/{name}/cubes/{cube}")
    @Operation(summary = "Delete a cube", description = "As the OLAP explorer's delete of a cube; cannot be undone (take a backup first). Its "
            + "dimensions stay. 409 for a system or attribute cube, and while Views or dashboard Views of the projects' connections to the "
            + "database show it (the message lists them), unless force=true. An ETL cube load that writes it creates it again.")
    public Response deleteCube(@PathParam("name") String name, @PathParam("cube") String cube, @QueryParam("force") boolean force) {
        support.requirePermission(Security.ADMIN);
        OlapDatabases.deleteCube(support.em(), name, cube, force);
        return Response.noContent().build();
    }

    @DELETE
    @Path("/{name}/dimensions/{dimension}")
    @Operation(summary = "Delete a dimension", description = "As the OLAP explorer's delete of a dimension; cannot be undone. 409 while cubes "
            + "use it (delete them first) and for a system or attribute dimension. Its dynamic elements and access rules in KJUB stay and apply "
            + "again if a load creates the dimension anew.")
    public Response deleteDimension(@PathParam("name") String name, @PathParam("dimension") String dimension) {
        support.requirePermission(Security.ADMIN);
        OlapDatabases.deleteDimension(name, dimension);
        return Response.noContent().build();
    }

    @POST
    @Path("/{name}/rename")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Rename a database", description = "{\"newName\": ...}. Views, dashboards and project connections address a database "
            + "by name: they don't follow (GET /{name} lists the connections). Sharing and a copy's transfer row move with it.")
    public OlapDatabases.DatabaseInfo rename(@PathParam("name") String name, RenameRequest request) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.rename(name, request != null ? request.newName : null);
    }

    @GET
    @Path("/{name}/locks")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Locks on the database's cubes (embedded engine)", description = "Area locks of planning sessions (user and start of "
            + "the session), whole-cube locks of running ETL cube loads, and orphaned area locks: taken before the last restart (the engine "
            + "keeps locks with the data) or whose session is gone (orphaned true). writes: what a release would undo. A database not in "
            + "memory answers loaded false and no locks. 501 for legacy Palo.")
    public OlapDatabases.Locks locks(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.locks(name);
    }

    @DELETE
    @Path("/{name}/locks/{cube}/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Release a lock", description = "An area lock is rolled back: its journaled writes are undone and a planning session "
            + "holding it ends (audited as RELEASE, mode BY HAND). A whole-cube lock has no journal and is committed: a running ETL cube load "
            + "holding it fails at its end. Answers the database's locks after the release; 404 for an unknown cube or lock.")
    public OlapDatabases.Locks releaseLock(@PathParam("name") String name, @PathParam("cube") String cube, @PathParam("id") int id) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.releaseLock(name, cube, id, support.currentUser().getName());
    }

    @POST
    @Path("/{name}/save")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Save a database to disk", description = "As the OLAP explorer's save; ETL executions save at their end anyway.")
    public OlapDatabases.DatabaseInfo save(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.save(name);
    }

    @POST
    @Path("/{name}/cubes/{cube}/compact")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Compact a cube", description = "As the OLAP explorer's compact: folds the cells written last into the cube's compressed "
            + "store, which takes less memory; changes no value. ETL cube loads do it at their end, and fluxolap by itself when many cells "
            + "are new. Loads the database when it isn't in memory; takes time on a large cube. Answers the database's figures; 404 for an "
            + "unknown cube, 501 for legacy Palo.")
    public OlapDatabases.DatabaseInfo compact(@PathParam("name") String name, @PathParam("cube") String cube) {
        support.requirePermission(Security.ADMIN);
        return OlapDatabases.compact(name, cube);
    }

    @PUT
    @Path("/{name}/settings")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Read-only and sharing", description = "{\"readOnly\": bool, \"privateDatabase\": bool}, each optional. Read-only "
            + "refuses every write (ETL loads into it fail); private keeps other installations from taking a copy (only an own normal "
            + "database). 501 where the connection has no read-only.")
    public OlapDatabases.DatabaseDetail settings(@PathParam("name") String name, SettingsRequest request) {
        support.requirePermission(Security.ADMIN);
        SettingsRequest r = request != null ? request : new SettingsRequest();
        return OlapDatabases.settings(support.em(), name, r.readOnly, r.privateDatabase);
    }

    @POST
    @Path("/{name}/load")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Load a database into memory", description = "As the OLAP explorer's load; 501 for legacy Palo.")
    public Map<String, String> load(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        OlapDatabases.load(name);
        return Map.of("status", "loaded");
    }

    @POST
    @Path("/{name}/unload")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Unload a database from memory", description = "Saved first when it has unsaved changes; it loads again on next use. 409 when "
            + "it was written in the last 60 s and isn't saved yet (an ETL load running), unless force=true; 501 for legacy Palo.")
    public Map<String, String> unload(@PathParam("name") String name, @QueryParam("force") boolean force) {
        support.requirePermission(Security.ADMIN);
        OlapDatabases.unload(name, force);
        return Map.of("status", "unloaded");
    }

    @POST
    @Path("/unload")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Unload several databases", description = "{\"names\": [...]} or {\"keepPreloaded\": true} (every loaded database but the "
            + "preloaded ones); force as for one. The answer lists what was unloaded, kept and refused (with why).")
    public OlapDatabases.UnloadResult unloadAll(UnloadRequest request) {
        support.requirePermission(Security.ADMIN);
        UnloadRequest r = request != null ? request : new UnloadRequest();
        return OlapDatabases.unloadAll(r.names, r.keepPreloaded, r.force);
    }

    @GET
    @Path("/{name}/backup")
    @Produces({ "application/zip", MediaType.APPLICATION_JSON })
    @Operation(summary = "Back up a database of the shared OLAP connection")
    public Response backup(@PathParam("name") String name) {
        support.requirePermission(Security.ADMIN);
        // a backup loads its database: one that wasn't loaded is unloaded again (the dry run's backups of every database
        // left all of them in memory)
        IConnection connection = OlapDatabases.connection();
        boolean wasLoaded = OlapDatabases.isLoaded(connection, name);
        try {
            return OlapBackups.backup(support, name, name);
        } finally {
            if (!wasLoaded && OlapDatabases.isLoaded(connection, name)) {
                IDatabase db = connection.getDatabaseByName(name);
                if (db != null) {
                    db.unload();
                }
            }
        }
    }

    @PUT
    @Path("/{name}/backup")
    @Consumes({ "application/zip", MediaType.APPLICATION_OCTET_STREAM })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Restore a database of the shared OLAP connection")
    public Map<String, String> restore(@PathParam("name") String name, byte[] data) {
        support.requirePermission(Security.ADMIN);
        OlapBackups.restore(support, name, data);
        return Map.of("status", "restored");
    }
}
