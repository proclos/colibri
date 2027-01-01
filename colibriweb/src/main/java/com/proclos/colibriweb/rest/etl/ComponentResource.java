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

import java.util.HashMap;
import com.proclos.colibriweb.system.Security;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentHistory;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigConverter;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.util.XMLUtil;

import jakarta.inject.Inject;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The components of a project, as the component editor handles them: read (as JSON or the XML itself), create or
 * replace from XML (validated within the project first), change description/tags/active, delete (refused while
 * referenced), rename (with the references of the dependents), copy, validate, and the last versions (history).
 */
@Transactional
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL components")
public class ComponentResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Path("/components")
    @Operation(summary = "List the components", description = "Filters: scope, type, q (part of the name), tag, active; offset, limit (default 100). Ordered by scope and name.")
    public Page<EtlPayloads.Component> list(@PathParam("project") String projectName, @QueryParam("scope") String scope,
            @QueryParam("type") String type, @QueryParam("q") String q, @QueryParam("tag") String tag, @QueryParam("active") Boolean active,
            @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.VIEW);
        Project project = support.project(projectName);
        StringBuilder where = new StringBuilder(" where c.project.id = :project and c.dType in :types");
        Map<String, Object> params = new HashMap<>();
        params.put("project", project.getId());
        params.put("types", scope != null ? List.of(Scope.of(scope).dType) : java.util.Arrays.stream(Scope.values()).map(s -> s.dType).toList());
        if (type != null) {
            where.append(" and c.type = :type");
            params.put("type", type);
        }
        if (q != null && !q.isBlank()) {
            where.append(" and lower(c.name) like :q");
            params.put("q", "%" + q.trim().toLowerCase() + "%");
        }
        if (tag != null && !tag.isBlank()) {
            where.append(" and lower(c.tags) like :tag");
            params.put("tag", "%" + tag.trim().toLowerCase() + "%");
        }
        if (active != null) {
            where.append(active ? " and (c.active = true or c.active is null)" : " and c.active = false");
        }
        int first = Page.offset(offset);
        int max = Page.limit(limit);
        TypedQuery<Long> count = support.em().createQuery("select count(c) from Component c" + where, Long.class);
        TypedQuery<Component> query = support.em().createQuery("from Component c" + where + " order by c.dType, c.name", Component.class);
        params.forEach((k, v) -> {
            count.setParameter(k, v);
            query.setParameter(k, v);
        });
        Page<EtlPayloads.Component> page = new Page<>();
        page.total = count.getSingleResult();
        page.offset = first;
        page.limit = max;
        page.items = query.setFirstResult(first).setMaxResults(max).getResultList().stream().map(c -> dto(project, c, false)).toList();
        return page;
    }

    @GET
    @Path("/{scope}/{name}")
    @Operation(summary = "Get a component", description = "Its data and its XML.")
    public EtlPayloads.Component get(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        Project project = support.project(projectName);
        return dto(project, support.component(project, Scope.of(scope), name), true);
    }

    @GET
    @Path("/{scope}/{name}")
    @Produces(MediaType.APPLICATION_XML)
    @Operation(summary = "Get a component's XML", description = "With Accept: application/xml, the XML itself.")
    public String getXml(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        Project project = support.project(projectName);
        return support.component(project, Scope.of(scope), name).getComponentXML();
    }

    @PUT
    @Path("/{scope}/{name}")
    @Consumes(MediaType.APPLICATION_XML)
    @Operation(summary = "Create or replace a component", description = "The XML as body (application/xml). Converted to the current format and validated within the project as the editor does; 201 when created, 200 when replaced, 409 with the validator's message. "
            + "If-Match with the version read: 409 when the component was changed meanwhile.")
    public Response putXml(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @HeaderParam("If-Match") String ifMatch, String xml) {
        support.requirePermission(Security.MANAGE);
        return save(projectName, scope, name, xml, ApiSupport.expectedVersion(null, ifMatch));
    }

    @PUT
    @Path("/{scope}/{name}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create or replace a component (XML in JSON)", description = "As with application/xml, the XML in the field xml; version (or If-Match): 409 when the component was changed meanwhile.")
    public Response putJson(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @HeaderParam("If-Match") String ifMatch, EtlPayloads.Xml body) {
        support.requirePermission(Security.MANAGE);
        return save(projectName, scope, name, body != null ? body.xml : null, ApiSupport.expectedVersion(body != null ? body.version : null, ifMatch));
    }

    @PATCH
    @Path("/jobs/{name}/steps")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change a job's steps", description = "remove and add steps, each written \"type name\" (\"load Sales\", \"job Dimensions\"); the added ones in their order after the step "
            + "after (\"start\": at the beginning; left out: at the end). Saved as a component's PUT: validated, the previous version in the history. version (or If-Match): 409 when the job was changed meanwhile.")
    public Response changeSteps(@PathParam("project") String projectName, @PathParam("name") String name, @HeaderParam("If-Match") String ifMatch,
            EtlPayloads.StepsChange body) {
        support.requirePermission(Security.MANAGE);
        if (body == null) {
            throw EtlApiException.badRequest("add or remove is required");
        }
        Component job = support.component(support.project(projectName), Scope.jobs, name);
        String xml;
        try {
            xml = JobEdit.apply(job.getComponentXML(), body.add, body.after, body.remove);
        } catch (IllegalArgumentException e) {
            throw EtlApiException.badRequest(e.getMessage());
        }
        return save(projectName, Scope.jobs.name(), name, xml, ApiSupport.expectedVersion(body.version, ifMatch));
    }

    @PATCH
    @Path("/{scope}/{name}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Change description, tags, active", description = "version (or If-Match): 409 when the component was changed meanwhile.")
    public EtlPayloads.Component patch(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @HeaderParam("If-Match") String ifMatch, EtlPayloads.ComponentChange body) {
        support.requirePermission(Security.MANAGE);
        Project project = support.project(projectName);
        Component component = support.component(project, Scope.of(scope), name);
        if (body == null) {
            throw EtlApiException.badRequest("description, tags or active is required");
        }
        ApiSupport.requireVersion(component, ApiSupport.expectedVersion(body.version, ifMatch), "Component " + name);
        UndoRecorder.touch(component);
        if (body.description != null) {
            component.setDescription(body.description);
        }
        if (body.tags != null) {
            component.setTags(support.registerTags(body.tags));
        }
        if (body.active != null) {
            component.setActive(body.active);
        }
        component.setModificator(support.em().find(com.proclos.colibriweb.entity.user.ColibriUser.class, support.currentUser().getId()));
        support.em().flush();
        return dto(project, component, false);
    }

    @DELETE
    @Path("/{scope}/{name}")
    @Operation(summary = "Delete a component", description = "Refused (409, naming them) while other components refer to it, unless force=true. "
            + "id: the component must also have this id, which tells two of the same name apart (409 without it, naming the ids).")
    public Response delete(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @QueryParam("force") boolean force, @QueryParam("id") Long id) throws Exception {
        support.requirePermission(Security.ADMIN);
        remove(projectName, scope, name, force, id);
        return Response.noContent().build();
    }

    /**
     * The delete without the permission check, for callers with a rule of their own: the ETL MCP deletes only what the same
     * session created (etlmanager may do that). 409 while other components refer to it, unless {@code force}.
     */
    public void remove(String projectName, String scope, String name, boolean force) throws Exception {
        remove(projectName, scope, name, force, null);
    }

    private void remove(String projectName, String scope, String name, boolean force, Long id) throws Exception {
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        Component component = support.component(project, s, name, id);
        boolean namesake = support.namesakes(project, s, name).size() > 1; // it stays, and with it what refers to the name
        Locator loc = EtlRestSupport.locator(project.getName(), s, name);
        List<String> dependents = Components.directDependents(loc);
        if (!dependents.isEmpty() && !force && !namesake) {
            throw new EtlApiException(Response.Status.CONFLICT, name + " is referred to by " + String.join(", ", dependents) + " (force=true deletes it anyway)",
                    dependents);
        }
        UndoRecorder.touch(component);
        ConfigManager.getInstance().removeElement(loc);
        new SyncUtil(support.em(), support.currentUser()).preRemoveComponent(component);
        support.em().remove(support.em().contains(component) ? component : support.em().merge(component));
        support.em().flush();
        if (namesake) {
            support.em().refresh(project);
            Components.register(project);
        }
    }

    @POST
    @Path("/{scope}/{name}/rename")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Rename a component", description = "updateReferences: the references of its direct dependents are changed too (as the editor offers). "
            + "id: the component must also have this id, which tells two of the same name apart (409 without it, naming the ids).")
    public EtlPayloads.RenameResult rename(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @QueryParam("id") Long id, EtlPayloads.Rename body) throws Exception {
        support.requirePermission(Security.MANAGE);
        if (body == null) {
            throw EtlApiException.badRequest("newName is required");
        }
        String newName = Components.checkName(body.newName);
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        Component component = support.component(project, s, name, id);
        EtlPayloads.RenameResult result = new EtlPayloads.RenameResult();
        result.referencesUpdated = Components.rename(support, project, s, component, newName, body.updateReferences);
        support.em().flush();
        result.component = dto(project, component, false);
        return result;
    }

    @POST
    @Path("/{scope}/{name}/copy")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Copy a component", description = "Under a new name, in the same project or (project) another one; validated there. 201 with the copy.")
    public Response copy(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name, EtlPayloads.Copy body) {
        support.requirePermission(Security.MANAGE);
        if (body == null) {
            throw EtlApiException.badRequest("newName is required");
        }
        String newName = Components.checkName(body.newName);
        Project source = support.project(projectName);
        Scope s = Scope.of(scope);
        Component component = support.component(source, s, name);
        Project target = body.project == null || body.project.isBlank() ? source : support.project(body.project);
        if (Components.nameTaken(support.em(), target, s, newName, null)) {
            throw EtlApiException.conflict("A component named " + newName + " exists already in " + target.getName());
        }
        Element xml = Components.parse(component.getComponentXML());
        xml.setAttribute("name", newName);
        Components.validate(EtlRestSupport.locator(target.getName(), s, newName), xml);
        Components.save(support.em(), target, s, newName, xml, support.em().find(com.proclos.colibriweb.entity.user.ColibriUser.class, support.currentUser().getId()));
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(dto(target, support.component(target, s, newName), true)).build();
    }

    @POST
    @Path("/{scope}/{name}/validate")
    @Operation(summary = "Validate a component", description = "The stored XML, or the XML in the body (application/xml or JSON field xml), within the project (this needs the manage permission). 200 when valid, 409 with the validator's message.")
    public Map<String, String> validate(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            String body) {
        support.requirePermission(Security.VIEW);
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        String xml = body;
        if (xml != null && xml.trim().startsWith("{")) {
            try {
                xml = new com.fasterxml.jackson.databind.ObjectMapper().readTree(xml).path("xml").asText(null);
            } catch (Exception e) {
                throw EtlApiException.badRequest("Not a valid JSON body: " + e.getMessage());
            }
        }
        if (xml == null || xml.isBlank()) {
            xml = support.component(project, s, name).getComponentXML();
        } else {
            support.requirePermission(Security.MANAGE); // validating compiles its scripts
        }
        Element config = Components.parse(xml);
        config.setAttribute("name", name);
        Components.validate(EtlRestSupport.locator(project.getName(), s, name), config);
        return Map.of("status", "valid");
    }

    @GET
    @Path("/{scope}/{name}/history")
    @Operation(summary = "The earlier versions", description = "The last ten versions saved before the current one, newest first (without their XML).")
    public List<EtlPayloads.HistoryEntry> history(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        Project project = support.project(projectName);
        Component component = support.component(project, Scope.of(scope), name);
        return component.getHistory().stream().map(h -> history(h, false)).toList();
    }

    @GET
    @Path("/{scope}/{name}/history/{id}")
    @Operation(summary = "An earlier version", description = "With its XML and the difference to the current version.")
    public EtlPayloads.HistoryEntry historyEntry(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @PathParam("id") Long id) {
        support.requirePermission(Security.VIEW);
        return history(entry(projectName, scope, name, id), true);
    }

    @POST
    @Path("/{scope}/{name}/history/{id}/restore")
    @Operation(summary = "Restore an earlier version", description = "The component gets the XML of that version (the current one goes into the history).")
    public EtlPayloads.Component restore(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            @PathParam("id") Long id) {
        support.requirePermission(Security.MANAGE);
        ComponentHistory entry = entry(projectName, scope, name, id);
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        Element xml = Components.parse(entry.getXml());
        xml.setAttribute("name", name);
        Components.validate(EtlRestSupport.locator(project.getName(), s, name), xml);
        Components.save(support.em(), project, s, name, xml, support.em().find(com.proclos.colibriweb.entity.user.ColibriUser.class, support.currentUser().getId()));
        support.em().flush();
        return dto(project, support.component(project, s, name), true);
    }

    @POST
    @Path("/components/migrate")
    @Consumes({ MediaType.APPLICATION_XML, MediaType.TEXT_PLAIN })
    @Produces(MediaType.APPLICATION_XML)
    @Operation(summary = "Convert a component XML to the current format", description = "Nothing is saved; the project is only checked for access.")
    public String migrate(@PathParam("project") String projectName, String xml) {
        support.requirePermission(Security.MANAGE);
        support.project(projectName);
        if (xml == null || xml.isBlank()) {
            throw EtlApiException.badRequest("the XML is required");
        }
        try {
            return XMLUtil.jdomToString(new ConfigConverter().convert(XMLUtil.stringTojdom(xml)));
        } catch (Exception e) {
            throw EtlApiException.badRequest("Not a valid component XML: " + e.getMessage());
        }
    }

    private Response save(String projectName, String scope, String name, String xml, Integer expectedVersion) {
        Project project = support.project(projectName);
        Scope s = Scope.of(scope);
        String cleanName = Components.checkName(name);
        Element config = Components.parse(xml);
        config.setAttribute("name", cleanName);
        Component existing = support.findComponent(project, s, cleanName);
        if (existing != null) {
            ApiSupport.requireVersion(existing, expectedVersion, "Component " + cleanName);
        } else if (expectedVersion != null) {
            throw EtlApiException.conflict("Component " + cleanName + " does not exist (any more), the request expects version " + expectedVersion);
        }
        if (existing == null && Components.nameTaken(support.em(), project, s, cleanName, null)) {
            throw EtlApiException.conflict("The name " + cleanName + " is taken by a component of the same name space (extracts and transforms share theirs)");
        }
        Components.validate(EtlRestSupport.locator(project.getName(), s, cleanName), config);
        boolean created = Components.save(support.em(), project, s, cleanName, config,
                support.em().find(com.proclos.colibriweb.entity.user.ColibriUser.class, support.currentUser().getId()));
        support.em().flush();
        return Response.status(created ? Response.Status.CREATED : Response.Status.OK).entity(dto(project, support.component(project, s, cleanName), true))
                .build();
    }

    private ComponentHistory entry(String projectName, String scope, String name, Long id) {
        Project project = support.project(projectName);
        Component component = support.component(project, Scope.of(scope), name);
        return component.getHistory().stream().filter(h -> h.getId().equals(id)).findFirst()
                .orElseThrow(() -> EtlApiException.notFound("History entry", id));
    }

    private static EtlPayloads.HistoryEntry history(ComponentHistory h, boolean full) {
        EtlPayloads.HistoryEntry dto = new EtlPayloads.HistoryEntry();
        dto.id = h.getId();
        dto.saved = h.getCreationDate();
        dto.savedBy = h.getCreator() != null ? h.getCreator().getUsername() : null;
        if (full) {
            dto.xml = h.getXml();
            dto.diff = h.getDiffToCurrent();
        }
        return dto;
    }

    static EtlPayloads.Component dto(Project project, Component c, boolean withXml) {
        EtlPayloads.Component dto = new EtlPayloads.Component();
        dto.id = c.getId();
        dto.project = project.getName();
        dto.scope = scopeOf(c);
        dto.editor = editorOf(dto.scope, c.getId());
        dto.name = c.getName();
        dto.type = c.getType();
        dto.description = c.getDescription();
        dto.tags = c.getTags();
        dto.active = c.getActive();
        dto.created = c.getCreationDate();
        dto.modified = c.getModificationDate();
        dto.modifiedBy = c.getModificator() != null ? c.getModificator().getUsername() : null;
        dto.version = c.getVersion();
        if (withXml) {
            dto.xml = c.getComponentXML();
        }
        return dto;
    }

    /** The editor page of a component of the scope: /ETL/connection/edit.xhtml?id=… for connections, and so on. */
    static String editorOf(String scope, Long id) {
        if (scope == null || id == null) {
            return null;
        }
        return "/ETL/" + scope.substring(0, scope.length() - 1) + "/edit.xhtml?id=" + id;
    }

    private static String scopeOf(Component c) {
        for (Scope s : Scope.values()) {
            if (s.dType == c.getdType()) {
                return s.name();
            }
        }
        return null;
    }
}
