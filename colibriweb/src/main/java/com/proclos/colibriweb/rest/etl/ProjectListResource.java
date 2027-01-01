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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;

import jakarta.inject.Inject;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The list of projects and the creation of one; one project is handled by {@link ProjectResource}. */
@Transactional
@Path("/api/etl/projects")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL projects")
public class ProjectListResource {

    @Inject
    EtlRestSupport support;

    @Inject
    ScopeProvider scopeProvider;

    @GET
    @Operation(summary = "List projects", description = "The projects the caller may see. Filters: q (part of the name), tag, active, etl (ETL or OLAP projects); offset, limit (default 100).")
    public Page<EtlPayloads.Project> list(@QueryParam("q") String q, @QueryParam("tag") String tag, @QueryParam("active") Boolean active,
            @QueryParam("etl") Boolean etl, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.VIEW);
        StringBuilder where = new StringBuilder(" where 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (q != null && !q.isBlank()) {
            where.append(" and lower(p.name) like :q");
            params.put("q", "%" + q.trim().toLowerCase() + "%");
        }
        if (tag != null && !tag.isBlank()) {
            where.append(" and lower(p.tags) like :tag");
            params.put("tag", "%" + tag.trim().toLowerCase() + "%");
        }
        if (active != null) {
            where.append(active ? " and (p.active = true or p.active is null)" : " and p.active = false");
        }
        if (etl != null) {
            where.append(etl ? " and p.etlProject = true" : " and (p.etlProject = false or p.etlProject is null)");
        }
        TypedQuery<Project> query = support.em().createQuery("from Project p" + where + " order by lower(p.name)", Project.class);
        params.forEach(query::setParameter);
        List<Project> readable = query.getResultList().stream()
                .filter(p -> AccessUtil.hasAccess(support.currentUser(), p, scopeProvider.getDefaultScope())).toList();
        int first = Page.offset(offset);
        int max = Page.limit(limit);
        Page<EtlPayloads.Project> page = new Page<>();
        page.total = readable.size();
        page.offset = first;
        page.limit = max;
        page.items = readable.stream().skip(first).limit(max).map(p -> dto(p, false)).toList();
        return page;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create an empty ETL project", description = "Name required and unique (case-insensitive), without '.'.")
    public Response create(EtlPayloads.NewProject body) {
        support.requirePermission(Security.MANAGE);
        if (body == null || body.name == null || body.name.isBlank() || body.name.contains(".")) {
            throw EtlApiException.badRequest("name is required, without '.'");
        }
        String name = body.name.trim();
        requireFreeName(support, name, null);
        Project project = new Project();
        project.setName(name);
        apply(support, body, project);
        support.stamp(project);
        support.em().persist(project);
        support.em().flush();
        Components.register(project);
        return Response.status(Response.Status.CREATED).entity(dto(project, true)).build();
    }

    static void requireFreeName(EtlRestSupport support, String name, Long exceptId) {
        Long count = support.em().createQuery("select count(p) from Project p where lower(p.name) = :name and p.id <> :id", Long.class)
                .setParameter("name", name.toLowerCase()).setParameter("id", exceptId != null ? exceptId : -1L).getSingleResult();
        if (count > 0) {
            throw EtlApiException.conflict("A project named " + name + " exists already");
        }
    }

    /** The data of a project from JSON; a field left out keeps its value. */
    static void apply(EtlRestSupport support, EtlPayloads.NewProject body, Project project) {
        if (body.description != null) {
            project.setDescription(body.description.isBlank() ? null : body.description);
        }
        if (body.guide != null) {
            project.setGuide(body.guide.isBlank() ? null : body.guide);
        }
        if (body.tags != null) {
            project.setTags(support.registerTags(body.tags));
        }
        if (body.contactPerson != null) {
            project.setContactPerson(body.contactPerson);
        }
        if (body.contactOnError != null) {
            project.setContactOnError(body.contactOnError);
        }
        if (body.active != null) {
            project.setActive(body.active);
        }
    }

    static EtlPayloads.Project dto(Project p, boolean counts) {
        EtlPayloads.Project dto = new EtlPayloads.Project();
        dto.id = p.getId();
        dto.version = p.getVersion();
        dto.name = p.getName();
        dto.description = p.getDescription();
        dto.guide = p.getGuide();
        dto.tags = p.getTags();
        dto.contactPerson = p.getContactPerson();
        dto.contactOnError = p.getContactOnError();
        dto.active = p.getActive();
        dto.etl = Boolean.TRUE.equals(p.getETLProject());
        dto.created = p.getCreationDate();
        dto.modified = p.getModificationDate();
        dto.modifiedBy = p.getModificator() != null ? p.getModificator().getUsername() : null;
        dto.editor = "/ETL/project/edit.xhtml?id=" + p.getId();
        if (counts) {
            dto.components = new LinkedHashMap<>();
            dto.components.put("connections", p.getConnections().size());
            dto.components.put("extracts", p.getExtracts().size());
            dto.components.put("transforms", p.getTransforms().size());
            dto.components.put("loads", p.getLoads().size());
            dto.components.put("jobs", p.getJobs().size());
        }
        return dto;
    }
}
