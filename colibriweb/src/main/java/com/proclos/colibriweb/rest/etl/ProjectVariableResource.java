package com.proclos.colibriweb.rest.etl;

import java.util.ArrayList;
import java.util.List;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.UndoRecorder;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Variable;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.util.NamingUtil;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * A project's own variables (since 2026-10-23; before, only a restore of the whole project changed them): list, get,
 * create or update by name, delete. After a change the project goes to the engine again, as the project editor's save
 * does; a running execution keeps the values it started with. Variables named {@code _#…} (hidden) are listed without
 * their value. Shares the class path of the other project resources (one class path for everything below a project).
 */
@Transactional
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL projects")
public class ProjectVariableResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Path("/variables")
    @Operation(summary = "The project's variables", description = "In their order; hidden ones (_#…) without their value.")
    public List<EtlPayloads.ProjectVariable> list(@PathParam("project") String name) {
        support.requirePermission(Security.VIEW);
        return support.project(name).getVariables().stream().filter(v -> v.getName() != null).map(ProjectVariableResource::dto).toList();
    }

    @GET
    @Path("/variables/{name}")
    @Operation(summary = "A project variable")
    public EtlPayloads.ProjectVariable get(@PathParam("project") String project, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        return dto(require(support.project(project), name));
    }

    @PUT
    @Path("/variables/{name}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create or update a project variable", description = "201 for a new one (appended), 200 for an update; a field left out keeps its value. "
            + "The project is registered with the engine again; running executions keep their values.")
    public Response put(@PathParam("project") String projectName, @PathParam("name") String name, EtlPayloads.ProjectVariable body) {
        support.requirePermission(Security.MANAGE);
        if (name == null || name.isBlank() || !name.equals(name.trim())) {
            throw EtlApiException.badRequest("a variable name without leading or trailing blanks is required");
        }
        if (body == null) {
            throw EtlApiException.badRequest("the variable is required (value, comment)");
        }
        if (body.name != null && !body.name.equals(name)) {
            throw EtlApiException.badRequest("the name in the body differs from the path; rename by delete and create");
        }
        Project project = support.project(projectName);
        Variable variable = find(project, name);
        UndoRecorder.touch(variable);
        boolean created = variable == null;
        if (created) {
            variable = new Variable();
            variable.setName(name);
            variable.setValue(body.value != null ? body.value : "");
            variable.setComment(body.comment != null ? body.comment : "");
            support.stamp(variable);
            support.em().persist(variable);
            project.getVariables().add(variable);
            UndoRecorder.created(variable);
        } else {
            if (body.value != null) {
                variable.setValue(body.value);
            }
            if (body.comment != null) {
                variable.setComment(body.comment);
            }
            support.stamp(variable);
        }
        support.stamp(project);
        support.em().flush();
        Components.register(project);
        return Response.status(created ? Response.Status.CREATED : Response.Status.OK).entity(dto(variable)).build();
    }

    @DELETE
    @Path("/variables/{name}")
    @Operation(summary = "Delete a project variable", description = "The project is registered with the engine again.")
    public Response delete(@PathParam("project") String projectName, @PathParam("name") String name) {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(projectName);
        Variable variable = require(project, name);
        UndoRecorder.touch(variable);
        project.getVariables().remove(variable); // orphan removal deletes the row
        support.stamp(project);
        support.em().flush();
        Components.register(project);
        return Response.noContent().build();
    }

    /** The project's components whose XML uses ${name}, as scope.name. */
    public static List<String> users(Project p, String name) {
        String ref = "${" + name + "}";
        List<String> users = new ArrayList<>();
        addUsers(users, "connections", p.getConnections(), ref);
        addUsers(users, "extracts", p.getExtracts(), ref);
        addUsers(users, "transforms", p.getTransforms(), ref);
        addUsers(users, "loads", p.getLoads(), ref);
        addUsers(users, "jobs", p.getJobs(), ref);
        return users;
    }

    private static void addUsers(List<String> users, String scope, List<? extends Component> components, String ref) {
        for (var c : components) {
            String xml = c.getComponentXML();
            if (xml != null && xml.contains(ref)) {
                users.add(scope + "." + c.getName());
            }
        }
    }

    private static Variable find(Project project, String name) {
        return project.getVariables().stream().filter(v -> name.equals(v.getName())).findFirst().orElse(null);
    }

    private static Variable require(Project project, String name) {
        Variable v = find(project, name);
        if (v == null) {
            throw EtlApiException.notFound("Variable", project.getName() + "." + name);
        }
        return v;
    }

    static EtlPayloads.ProjectVariable dto(Variable v) {
        EtlPayloads.ProjectVariable dto = new EtlPayloads.ProjectVariable();
        dto.name = v.getName();
        dto.hidden = v.getName().startsWith(NamingUtil.hiddenInternalPrefix());
        dto.value = dto.hidden ? null : v.getValue();
        dto.comment = v.getComment();
        return dto;
    }
}
