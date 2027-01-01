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

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.ProjectPayload;
import com.proclos.colibriweb.rules.NamingRules;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import com.proclos.colibriweb.rest.olap.dto.AccessPayload;
import com.proclos.colibriweb.system.Security;
import jakarta.ws.rs.PATCH;

/**
 * Projects: read, create, update (description, active, viewer groups). A Project also houses ETL
 * children; this API only creates the empty container an OLAP connection + views go into, and
 * registers it with etlcore's ConfigManager like the JSF project editor does. No delete: removing a
 * project drops its ETL side too, which stays a JSF/ETL-API concern.
 */
@Transactional
@Path("/api/olap/projects")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP projects", description = "Projects: list, get, create, update")
public class ProjectResource {

    @Inject
    OlapRestSupport support;

    @Inject
    OlapAccess access;

    @GET
    @Operation(summary = "List projects the caller can access", description = "Filter: name (exact). Paged: offset, limit (default 100, at most 1000).")
    public Page<ProjectPayload> listProjects(@QueryParam("name") String name, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        List<Project> projects = new ListFilter("p").eq("name", name).list(support.em(), Project.class);
        return Page.slice(support.readable(projects), offset, limit, p -> OlapDtoMapper.project(p, false, support));
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a project", description = "name required; the caller becomes its creator (and so can see it).")
    public Response createProject(ProjectPayload request) {
        support.requireCreate();
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        OlapRestSupport.check(NamingRules.projectName(support.em(), request.name, null), "Project");
        String name = request.name.trim();
        Project project = new Project();
        project.setName(name);
        applyFields(project, request);
        support.stamp(project);
        support.em().persist(project);
        support.em().flush();
        support.registerProject(project);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.project(project, true, support)).build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a project", description = "description, active, viewerGroups (needs admin, as /{id}/access); omitted fields unchanged. "
            + "version (or If-Match) with the version read: 409 when the project was changed meanwhile.")
    public ProjectPayload updateProject(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, ProjectPayload request) {
        Project project = support.requireEditable(Project.class, id, "Project");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        if (request.name != null && !request.name.trim().equals(project.getName())) {
            throw OlapApiException.badRequest("name cannot be changed (it is the ETL project locator)");
        }
        ApiSupport.requireVersion(project, ApiSupport.expectedVersion(request.version, ifMatch), "Project " + id);
        applyFields(project, request);
        support.stamp(project);
        support.em().flush();
        return OlapDtoMapper.project(project, true, support);
    }

    private void applyFields(Project project, ProjectPayload r) {
        if (r.description != null) {
            project.setDescription(r.description);
        }
        if (r.active != null) {
            project.setActive(r.active);
        }
        if (r.viewerGroups != null) {
            // a project's access needs admin, as the KJUB project panel and PUT /{id}/access (before 2026-11-12: edit)
            support.requirePermission(Security.ADMIN);
            List<ColibriGroup> groups = access.activeGroups(r.viewerGroups);
            project.getViewerGroups().clear();
            project.getViewerGroups().addAll(groups);
        }
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a project with its OLAP connections and views")
    public ProjectPayload getProject(@PathParam("id") Long id) {
        return OlapDtoMapper.project(support.requireReadable(Project.class, id, "Project"), true, support);
    }

    @GET
    @Path("/{id}/access")
    @Operation(summary = "Get the access of a project", description = "Its viewer groups.")
    public AccessPayload getAccess(@PathParam("id") Long id) {
        Project entity = support.requireReadable(Project.class, id, "Project");
        return access.read(entity);
    }

    @PUT
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Set the access of a project", description = "viewerGroups replaces the list (active groups by exact name; 400 names "
            + "every unknown one); omitted fields unchanged. "
            + "Needs the admin permission, as the KJUB settings panel.")
    public AccessPayload setAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.ADMIN);
        Project entity = support.requireReadable(Project.class, id, "Project");
        return access.replace(entity, request, "project");
    }

    @PATCH
    @Path("/{id}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change the access of a project", description = "addGroups and removeGroups change the viewer groups"
            + ". Needs the admin permission, as PUT.")
    public AccessPayload changeAccess(@PathParam("id") Long id, AccessPayload request) {
        support.requirePermission(Security.ADMIN);
        Project entity = support.requireReadable(Project.class, id, "Project");
        return access.patch(entity, request, "project");
    }
}
