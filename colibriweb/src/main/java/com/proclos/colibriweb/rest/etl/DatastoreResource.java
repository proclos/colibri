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

import java.io.StringWriter;
import com.proclos.colibriweb.system.Security;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.writer.CSVWriter;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The datastores (persistence of components, the source of drillthroughs): list, drop, drillthrough. */
@Transactional
@Path("/api/etl/datastores")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL datastores")
public class DatastoreResource {

    @Inject
    EtlRestSupport support;

    @Inject
    ScopeProvider scopeProvider;

    @GET
    @Operation(summary = "List the datastores", description = "Of the projects the caller may see; project: of one project.")
    public List<EtlPayloads.Datastore> list(@QueryParam("project") String project) {
        support.requirePermission(Security.VIEW);
        if (project != null) {
            support.project(project);
        }
        String where = project != null ? " where s.project.name = :project" : "";
        var query = support.em().createQuery("from StoreInfo s" + where + " order by s.locator", StoreInfo.class);
        if (project != null) {
            query.setParameter("project", project);
        }
        return query.getResultList().stream()
                .filter(s -> s.getProject() == null || AccessUtil.hasAccess(support.currentUser(), s.getProject(), scopeProvider.getDefaultScope()))
                .map(DatastoreResource::dto).toList();
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Drop a datastore", description = "Its data and the store, as the stores module does; the next run of its component fills it again.")
    public Response delete(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        StoreInfo store = find(id);
        try {
            store.dropData();
            DatastoreManager.getInstance().remove(store);
        } catch (Exception e) {
            throw EtlApiException.conflict("The datastore cannot be dropped: " + e.getMessage());
        }
        support.em().remove(store);
        support.em().flush();
        return Response.noContent().build();
    }

    @POST
    @Path("/{id}/drillthrough")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces("text/csv")
    @Operation(summary = "Drill through a datastore", description = "The rows whose columns (names) have the values (with lengths), as CSV; lines: at most (0 or none: all).")
    public String drillthrough(@PathParam("id") Long id, EtlPayloads.Drillthrough body) throws Exception {
        support.requirePermission(Security.MANAGE);
        StoreInfo info = find(id);
        IStore store = DatastoreManager.getInstance().get(info.getKey());
        if (store == null) {
            throw EtlApiException.conflict("The datastore " + info.getKey() + " is not open on this server (its component has not run yet)");
        }
        String[] names = body != null && body.names != null ? body.names.toArray(new String[0]) : new String[0];
        String[] values = body != null && body.values != null ? body.values.toArray(new String[0]) : new String[0];
        if (values.length != names.length) {
            throw EtlApiException.badRequest("names and values must have the same number of entries");
        }
        int[] lengths = new int[names.length]; // 0: the whole value
        if (body != null && body.lengths != null) {
            for (int i = 0; i < Math.min(lengths.length, body.lengths.size()); i++) {
                lengths[i] = body.lengths.get(i) == null ? 0 : body.lengths.get(i);
            }
        }
        int lines = body != null && body.lines != null && body.lines > 0 ? body.lines : Integer.MAX_VALUE;
        StringWriter out = new StringWriter();
        CSVWriter writer = new CSVWriter(out);
        writer.setAutoClose(false);
        try {
            IProcessor processor = store.getFilteredProcessor(names, values, lengths, lines);
            writer.write(processor);
        } finally {
            writer.close();
        }
        return out.toString();
    }

    private StoreInfo find(Long id) {
        StoreInfo store = support.em().find(StoreInfo.class, id);
        if (store == null) {
            throw EtlApiException.notFound("Datastore", id);
        }
        if (store.getProject() != null) {
            support.project(store.getProject().getName());
        }
        return store;
    }

    static EtlPayloads.Datastore dto(StoreInfo s) {
        EtlPayloads.Datastore dto = new EtlPayloads.Datastore();
        dto.id = s.getId();
        dto.key = s.getKey();
        dto.locator = s.getLocator();
        dto.project = s.getProject() != null ? s.getProject().getName() : null;
        dto.connector = s.getConnector();
        dto.schema = s.getSchemaName();
        dto.table = s.getTableName();
        dto.created = s.getCreationDate();
        dto.modified = s.getModificationDate();
        return dto;
    }
}
