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
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.system.Security;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Project.ScheduleImport;
import com.proclos.colibriweb.etl.documentation.DocumentationResource;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.Downloads;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.util.XMLUtil;

import io.quarkus.logging.Log;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * One project: its data, delete, rename, copy, documentation, backup and restore (the project file of the project
 * module and of {@code SyncJob}), and the validation of a whole project's XML. Shares its class path with the
 * component resources ({@code /api/etl/projects/{project}}); a class path of its own would hide theirs.
 */
@Transactional
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL projects")
public class ProjectResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Operation(summary = "Get a project", description = "Its data and how many components of each scope it has.")
    public EtlPayloads.Project get(@PathParam("project") String name) {
        support.requirePermission(Security.VIEW);
        return ProjectListResource.dto(support.project(name), true);
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a project", description = "Description, guide, tags, contacts (contactPerson, contactOnError), active; a field left out keeps its value. "
            + "version (or If-Match) with the version read: 409 when the project was changed meanwhile. The name: POST /rename.")
    public EtlPayloads.Project update(@PathParam("project") String name, @HeaderParam("If-Match") String ifMatch, EtlPayloads.NewProject body) {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(name);
        if (body == null) {
            throw EtlApiException.badRequest("the project's data is required");
        }
        if (body.name != null && !body.name.equals(project.getName())) {
            throw EtlApiException.badRequest("the name is changed by POST /api/etl/projects/{project}/rename");
        }
        ApiSupport.requireVersion(project, ApiSupport.expectedVersion(body.version, ifMatch), "Project " + name);
        UndoRecorder.touch(project);
        ProjectListResource.apply(support, body, project);
        support.stamp(project);
        support.em().flush();
        return ProjectListResource.dto(project, true);
    }

    @DELETE
    @Operation(summary = "Delete a project", description = "With all its components, executions and datastores.")
    public Response delete(@PathParam("project") String name) throws Exception {
        support.requirePermission(Security.ADMIN);
        Project project = support.project(name);
        new SyncUtil(support.em(), support.currentUser()).preRemoveProjectWithComponents(project);
        ConfigManager.getInstance().removeElement(new Locator().add(project.getName())); // after its stores: their tables are dropped through its connections
        support.em().remove(support.em().find(Project.class, project.getId())); // the session was cleared
        support.em().flush();
        return Response.noContent().build();
    }

    @POST
    @Path("/rename")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Rename a project")
    public EtlPayloads.Project rename(@PathParam("project") String name, EtlPayloads.Rename body) throws Exception {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(name);
        if (body == null || body.newName == null || body.newName.isBlank() || body.newName.contains(".")) {
            throw EtlApiException.badRequest("newName is required, without '.'");
        }
        String newName = body.newName.trim();
        ProjectListResource.requireFreeName(support, newName, project.getId());
        UndoRecorder.touch(project);
        Locator loc = new Locator().add(project.getName());
        project.setName(newName);
        if (ConfigManager.getInstance().findElement(loc) != null) {
            ConfigManager.getInstance().renameComponent(loc, newName);
        }
        support.stamp(project);
        support.em().flush();
        return ProjectListResource.dto(project, true);
    }

    @POST
    @Path("/copy")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Copy a project", description = "With all its components, under a new name (as its backup restored there). 201 with the copy.")
    public Response copy(@PathParam("project") String name, EtlPayloads.Copy body) {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(name);
        if (body == null || body.newName == null || body.newName.isBlank() || body.newName.contains(".")) {
            throw EtlApiException.badRequest("newName is required, without '.'");
        }
        String newName = body.newName.trim();
        ProjectListResource.requireFreeName(support, newName, null);
        SyncUtil sync = new SyncUtil(support.em(), support.currentUser());
        try {
            sync.restoreProjectBackup(newName, sync.getProjectBackup(project.getName()));
        } catch (Exception e) {
            throw EtlApiException.conflict("Copy failed: " + rootMessage(e));
        }
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(ProjectListResource.dto(support.project(newName), true)).build();
    }

    @GET
    @Path("/documentation")
    @Produces({ "text/html", "application/pdf" })
    @Operation(summary = "The project's documentation", description = "Generated on request: descriptions, entry points, variables, components, flow graphs and the external jobs' targets (one level). format: html (default, one self-contained page) or pdf.")
    public Response documentation(@PathParam("project") String name, @QueryParam("format") String format, @Context UriInfo uri) {
        support.requirePermission(Security.VIEW);
        return DocumentationResource.respond(support, name, format, uri);
    }

    @GET
    @Path("/backup")
    @Produces({ "application/gzip", MediaType.APPLICATION_JSON })
    @Operation(summary = "Back up a project", description = "The project file: gzip-compressed XML (application/gzip, .xml.gz), as the project module exports it. The restore takes it as application/gzip or application/octet-stream.")
    public Response backup(@PathParam("project") String name) {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(name);
        try {
            byte[] data = new SyncUtil(support.em(), support.currentUser()).getProjectBackup(project.getName());
            return Response.ok(data, "application/gzip").header("Content-Disposition", Downloads.attachment(project.getName().replace(" ", "") + ".xml.gz"))
                    .build();
        } catch (Exception e) {
            Log.error("Backup of project " + project.getName() + " failed", e);
            throw new EtlApiException(Response.Status.INTERNAL_SERVER_ERROR, "Backup failed: " + rootMessage(e));
        }
    }

    @PUT
    @Path("/backup")
    @Consumes({ "application/gzip", MediaType.APPLICATION_OCTET_STREAM })
    @Operation(summary = "Restore a project", description = "From a project file: creates the project (201) or replaces it (200). schedules=guarded (default): new jobs come in manual, those the file runs by itself listed in pendingClearances; existing jobs keep their schedule. schedules=file: every job takes the file's schedule, manual and service flags (missing intervals created), and runs by it at once.")
    public Response restore(@PathParam("project") String name, @QueryParam("schedules") String schedules, byte[] data) {
        support.requirePermission(Security.ADMIN);
        if (data == null || data.length == 0) {
            throw EtlApiException.badRequest("the project file is required");
        }
        ScheduleImport mode = ScheduleImport.parse(schedules);
        if (mode == null) {
            throw EtlApiException.badRequest("schedules is guarded or file");
        }
        if (name.contains(".")) {
            throw EtlApiException.badRequest("a project name without '.'");
        }
        boolean exists = support.em().createQuery("select count(p) from Project p where lower(p.name) = :name", Long.class)
                .setParameter("name", name.toLowerCase()).getSingleResult() > 0;
        if (exists) {
            support.project(name); // the access check
        }
        SyncUtil sync = new SyncUtil(support.em(), support.currentUser());
        try {
            sync.restoreProjectBackup(name, data, mode);
        } catch (Exception e) {
            Log.error("Restore of project " + name + " failed", e);
            throw EtlApiException.conflict("Restore failed: " + rootMessage(e));
        }
        support.em().flush();
        EtlPayloads.Project dto = ProjectListResource.dto(support.project(name), true);
        dto.accessChanges = sync.getLastAccessChanges();
        dto.pendingClearances = sync.getLastPendingClearances();
        return Response.status(exists ? Response.Status.OK : Response.Status.CREATED).entity(dto).build();
    }

    @POST
    @Path("/validate")
    @Consumes(MediaType.APPLICATION_XML)
    @Operation(summary = "Validate a whole project's XML", description = "Every component, all problems reported (409); then the whole file as the restore takes it, the OLAP part (dimensions, views, dashboards) and access included, rolled back (409 with what the restore would fail with). The project need not exist. Nothing is saved.")
    public Map<String, String> validate(@PathParam("project") String name, String xml) {
        support.requirePermission(Security.MANAGE); // validating compiles the scripts
        boolean exists = support.em().createQuery("select count(p) from Project p where p.name = :name", Long.class).setParameter("name", name)
                .getSingleResult() > 0;
        if (exists) {
            support.project(name);
        }
        Element project;
        try {
            project = XMLUtil.stringTojdom(xml);
        } catch (Exception e) {
            throw EtlApiException.badRequest("Not a valid project XML: " + e.getMessage());
        }
        project.setAttribute("name", name);
        Element whole = project.clone(); // for the import check: the restore reads what the component check removes
        // the project file's tags, active flags and contacts are not part of the component schemas: removed as the restore does
        project.removeAttribute("tags");
        project.removeAttribute("active");
        project.removeAttribute("contactPerson");
        project.removeAttribute("contactOnError");
        project.removeChild("guide");
        for (String scope : List.of("connections", "extracts", "transforms", "loads", "jobs")) {
            Element components = project.getChild(scope);
            if (components != null) {
                for (Element c : components.getChildren()) {
                    for (String a : List.of("tags", "active", "schedule", "scheduleLabel", "manual", "service")) {
                        c.removeAttribute(a);
                    }
                }
            }
        }
        Components.validateProject(new Locator().add(name), project);
        // the components validate: now the restore's import, which also reads the OLAP part, in this transaction and
        // rolled back with it (a failure's exception rolls it back, a success is marked rollback-only)
        try {
            new SyncUtil(support.em(), support.currentUser()).checkProjectImport(name, whole);
        } catch (Exception e) {
            Log.info("Validation of project " + name + ": the restore would fail: " + rootMessage(e));
            throw EtlApiException.conflict("The restore would fail: " + rootMessage(e));
        }
        QuarkusTransaction.setRollbackOnly();
        return Map.of("status", "valid");
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        return e.getMessage();
    }
}
