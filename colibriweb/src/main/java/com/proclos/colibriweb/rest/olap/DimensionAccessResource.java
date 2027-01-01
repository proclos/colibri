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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.olap.DimensionAccess;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.olap.dto.DimensionAccessPayloads.DimensionAccessElements;
import com.proclos.colibriweb.rest.olap.dto.DimensionAccessPayloads.DimensionAccessPayload;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.ElementFilterPayload;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;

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
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Access rules of managed dimensions (dimension restrictions, {@link DimensionAccess}; 2026-12-03): what the members of a group
 * see of a dimension ({@code ManagedDimension.getRestrictedDimension}). As in KJUB, where they are edited in the OLAP project
 * editor (module permission manage): reading and writing need {@code manage}, deleting {@code admin}; a rule's group is one of
 * the caller's own groups unless the caller holds the KJUB admin role ({@code DimensionAccessUI.getUserGroupSelector}).
 */
@Transactional
@Path("/api/olap/dimension-access")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP dimension access", description = "Access rules: which elements of a dimension the members of a group see")
public class DimensionAccessResource {

    @Inject
    OlapRestSupport support;

    @GET
    @Operation(summary = "List access rules", description = "Filters: dimensionId, connectionId, projectId or project (name), group (name), "
            + "name (exact). Only rules of dimensions the caller may read. Needs manage. Paged: offset, limit (default 100, at most 1000).")
    public Page<DimensionAccessPayload> list(@QueryParam("dimensionId") Long dimensionId, @QueryParam("connectionId") Long connectionId,
            @QueryParam("projectId") Long projectId, @QueryParam("project") String projectName, @QueryParam("group") String group,
            @QueryParam("name") String name, @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.MANAGE);
        List<DimensionAccess> rules = new ListFilter("da").eq("dimension.id", dimensionId).eq("dimension.connection.id", connectionId)
                .eq("dimension.connection.project.id", projectId).eq("dimension.connection.project.name", projectName).eq("group.name", group)
                .eq("name", name).list(support.em(), DimensionAccess.class);
        List<DimensionAccess> readable = rules.stream().filter(da -> da.getDimension() != null && support.canRead(da.getDimension())).toList();
        return Page.slice(readable, offset, limit, DimensionAccessResource::dto);
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get an access rule", description = "Needs manage.")
    public DimensionAccessPayload get(@PathParam("id") Long id) {
        support.requirePermission(Security.MANAGE);
        return dto(rule(id));
    }

    @GET
    @Path("/{id}/elements")
    @Operation(summary = "The elements a rule lets its group see", description = "Calculated as the restriction does (the rule's rows on the "
            + "dimension); at most limit names (default 200, at most 5000). Needs manage. 502 when the OLAP dimension can't be read.")
    public DimensionAccessElements elements(@PathParam("id") Long id, @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.MANAGE);
        DimensionAccess da = rule(id);
        int max = limit == null || limit <= 0 ? 200 : Math.min(limit, 5000);
        DimensionAccessElements r = new DimensionAccessElements();
        r.names = new ArrayList<>();
        try {
            ITreeManager tree = da.getTree(da.getDimension().getOlapDimension());
            ITreeElement[] elements = tree.getElements();
            r.count = elements.length;
            for (int i = 0; i < Math.min(max, elements.length); i++) {
                r.names.add(elements[i].getName());
            }
            r.truncated = elements.length > max;
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Dimension " + da.getDimension().getName() + " could not be read: " + e.getMessage(), e);
        }
        return r;
    }

    @POST
    @Operation(summary = "Create an access rule", description = "dimensionId, name, group and filters required: rows that select no element "
            + "are refused (400), since the group would see nothing of the dimension. Needs manage; the group one of the caller's own unless the caller holds the KJUB admin role.")
    public Response create(DimensionAccessPayload request) {
        support.requirePermission(Security.MANAGE);
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ManagedDimension dimension = support.requireReadable(ManagedDimension.class, request.dimensionId, "Dimension");
        if (request.name == null || request.name.isBlank()) {
            throw OlapApiException.badRequest("name is required");
        }
        if (request.group == null || request.group.isBlank()) {
            throw OlapApiException.badRequest("group is required: the group whose members the rule restricts");
        }
        DimensionAccess da = new DimensionAccess();
        da.setDimension(dimension);
        da.setType(DynamicType.FILTER);
        apply(da, request);
        List<ElementFilterPayload> filters = request.filters != null ? request.filters : List.of();
        for (int i = 0; i < filters.size(); i++) {
            da.getElementFilters().add(newRow(da, filters.get(i), i));
        }
        requireSomeElement(da);
        support.stamp(da);
        support.em().persist(da);
        dimension.getDimensionAccess().add(da);
        support.em().flush();
        UndoRecorder.created(da);
        return Response.status(Response.Status.CREATED).entity(dto(da)).build();
    }

    @PUT
    @Path("/{id}")
    @Operation(summary = "Update an access rule", description = "Omitted fields unchanged; a given 'filters' list replaces all rows; rows "
            + "that select no element are refused (400): to lift the restriction, delete the rule. version (or "
            + "If-Match) with the version read: 409 when the rule was changed meanwhile. Needs manage; a new group as on create.")
    public DimensionAccessPayload update(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, DimensionAccessPayload request) {
        support.requirePermission(Security.MANAGE);
        DimensionAccess da = rule(id);
        UndoRecorder.touch(da);
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ApiSupport.requireVersion(da, ApiSupport.expectedVersion(request.version, ifMatch), "Access rule " + id);
        if (request.dimensionId != null && !request.dimensionId.equals(OlapRestSupport.idOf(da.getDimension()))) {
            throw OlapApiException.badRequest("dimensionId cannot be changed");
        }
        apply(da, request);
        if (request.filters != null) {
            da.getElementFilters().clear(); // orphanRemoval deletes the old rows
            for (int i = 0; i < request.filters.size(); i++) {
                da.getElementFilters().add(newRow(da, request.filters.get(i), i));
            }
            requireSomeElement(da);
        }
        support.stamp(da);
        da.setModificationDate(Instant.now()); // the rows are the inverse side: the rule itself must be dirty for the version to move
        support.em().flush();
        return dto(da);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete an access rule", description = "Its group then sees the dimension as without it. Needs admin.")
    public Response delete(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        DimensionAccess da = rule(id);
        UndoRecorder.touch(da);
        da.getDimension().getDimensionAccess().remove(da);
        support.em().remove(da);
        return Response.noContent().build();
    }

    // --- helpers -----------------------------------------------------------

    /**
     * As KJUB's save (DynamicAccessUI.isValid): rows that select no element are refused, since the group would then see nothing
     * of the dimension. A rule without a working row allows nothing either (DimensionAccess.getTree).
     */
    private static void requireSomeElement(DimensionAccess da) {
        if (!da.hasEffectiveFilter()) {
            throw OlapApiException.badRequest("filters needs at least one active row with a value: without one the group would see nothing of the "
                    + "dimension. To lift a restriction, delete the rule.");
        }
        int count;
        try {
            count = da.getTree(da.getDimension().getOlapDimension()).getElements().length;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("Dimension " + da.getDimension().getName() + " could not be read: " + e.getMessage(), e);
        }
        if (count == 0) {
            throw OlapApiException.badRequest("The rows select no element of " + da.getDimension().getName() + ": the group would see nothing "
                    + "of the dimension. Check the values (GET /api/olap/dimensions/{id}/elements lists them).");
        }
    }

    /** The rule; 404 unknown, 403 when its dimension isn't readable. */
    private DimensionAccess rule(Long id) {
        DimensionAccess da = support.find(DimensionAccess.class, id, "Access rule");
        if (da.getDimension() == null || !support.canRead(da.getDimension())) {
            throw OlapApiException.forbidden("Not authorized for access rule " + id);
        }
        return da;
    }

    private void apply(DimensionAccess da, DimensionAccessPayload r) {
        if (r.name != null) {
            if (r.name.isBlank()) {
                throw OlapApiException.badRequest("name must not be blank");
            }
            da.setName(r.name.trim());
        }
        if (r.description != null) {
            da.setDescription(r.description);
        }
        if (r.group != null && (da.getGroup() == null || !r.group.equals(da.getGroup().getName()))) {
            da.setGroup(group(r.group));
        }
    }

    /** An active group by name; without the KJUB admin role one of the caller's own (as KJUB's group selector offers). */
    private ColibriGroup group(String name) {
        ColibriGroup g = ColibriGroup.find("name", name.trim()).firstResult();
        if (g == null || !Boolean.TRUE.equals(g.getActive())) {
            throw OlapApiException.badRequest("No active group " + name);
        }
        ColibriUser user = support.currentUser();
        if (!support.hasPermission(Security.ADMIN) && !user.isMemberOf(g)) {
            throw OlapApiException.forbidden("Group " + name + " is not one of " + user.getUsername() + "'s groups: only the KJUB admin role "
                    + "sets rules for other groups");
        }
        return g;
    }

    private static ElementAccess newRow(DimensionAccess da, ElementFilterPayload r, int defaultSortOrder) {
        if (r == null) {
            throw OlapApiException.badRequest("null filter row");
        }
        ElementAccess ea = new ElementAccess();
        ea.setDimension(da);
        ea.setSortOrder(defaultSortOrder);
        DynamicElementResource.applyFilterFields(ea, r);
        return ea;
    }

    static DimensionAccessPayload dto(DimensionAccess da) {
        DimensionAccessPayload r = new DimensionAccessPayload();
        r.id = da.getId();
        r.version = da.getVersion();
        r.dimensionId = OlapRestSupport.idOf(da.getDimension());
        r.dimensionName = da.getDimension() != null ? da.getDimension().getName() : null;
        r.connectionId = da.getDimension() != null ? OlapRestSupport.idOf(da.getDimension().getConnection()) : null;
        r.name = da.getName();
        r.description = da.getDescription();
        r.group = da.getGroup() != null ? da.getGroup().getName() : null;
        r.filters = new ArrayList<>();
        for (ElementAccess ea : da.getElementFilters()) {
            r.filters.add(OlapDtoMapper.filter(ea));
        }
        return r;
    }
}
