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
import java.util.List;
import java.util.Objects;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.olap.DynamicElementRename;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.olap.DynamicElementCalculator;
import com.proclos.colibriweb.olap.RankingDefinition;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.olap.DynamicElementReferences;
import com.proclos.colibriweb.rest.ApiSupport;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.DynamicElementPayload;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.ElementFilterPayload;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.joc.IElement.ElementOperation;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.persistence.EntityManager;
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
 * Dynamic elements and their filter rows ({@link ElementAccess}). Plain relational -- no XML
 * and no ConfigManager involvement.
 * <p>
 * Calculated trees are cached per HTTP session, but writes here are picked up by every open
 * session through {@code DynamicElementChanges} (entity listener, after commit).
 */
@Transactional
@Path("/api/olap/dynamic-elements")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP dynamic elements", description = "Global and view-local dynamic elements, with their filter rows")
public class DynamicElementResource {

    @Inject
    OlapRestSupport support;

    @GET
    @Operation(summary = "List dynamic elements", description = "Filters: dimensionId, viewId (only that view's local elements), "
            + "projectId or project (name, the project of the dimension's connection), name (exact). Without filters: every accessible "
            + "dynamic element. Paged: offset, limit (default 100, at most 1000).")
    public Page<DynamicElementPayload> list(@QueryParam("dimensionId") Long dimensionId, @QueryParam("viewId") Long viewId,
            @QueryParam("projectId") Long projectId, @QueryParam("project") String projectName, @QueryParam("name") String name,
            @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        List<DynamicElement> elements = new ListFilter("de").eq("dimension.id", dimensionId).eq("view.id", viewId)
                .eq("dimension.connection.project.id", projectId).eq("dimension.connection.project.name", projectName).eq("name", name)
                .list(support.em(), DynamicElement.class);
        return Page.slice(support.readable(elements), offset, limit, OlapDtoMapper::dynamicElement);
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a dynamic element")
    public DynamicElementPayload get(@PathParam("id") Long id) {
        return OlapDtoMapper.dynamicElement(support.requireReadable(DynamicElement.class, id, "Dynamic element"));
    }

    @POST
    @Operation(summary = "Create a dynamic element", description = "dimensionId and name required; viewId makes it view-local. "
            + "A TIME element takes no filter rows (400).")
    public Response create(DynamicElementPayload request) {
        support.requireCreate();
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        DynamicElement de = createDynamicElement(request, null);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.dynamicElement(de)).build();
    }

    /**
     * Shared with {@code ViewResource}'s nested POST; {@code forcedView} (when set) overrides
     * {@code request.viewId}.
     */
    DynamicElement createDynamicElement(DynamicElementPayload request, View forcedView) {
        ManagedDimension dimension = support.requireReadable(ManagedDimension.class, request.dimensionId, "Dimension");
        View view = forcedView;
        if (view == null && request.viewId != null) {
            view = support.requireReadable(View.class, request.viewId, "View");
        }
        if (view != null && !Objects.equals(OlapRestSupport.idOf(view.getConnection()), OlapRestSupport.idOf(dimension.getConnection()))) {
            throw OlapApiException.badRequest("Dimension " + dimension.getId() + " does not belong to view " + view.getId() + "'s connection");
        }
        if (view != null) {
            UndoRecorder.touch(view); // its element is part of it
        }
        DynamicElement de = new DynamicElement();
        de.setDimension(dimension);
        de.setView(view);
        de.setType(request.type != null ? request.type : DynamicType.FILTER);
        applyFields(de, request);
        checkName(de);
        List<ElementFilterPayload> filters = request.filters != null ? request.filters : List.of();
        if (!filters.isEmpty()) {
            requireFiltersAllowed(de);
        }
        for (int i = 0; i < filters.size(); i++) {
            de.getElementFilters().add(newFilter(de, filters.get(i), i));
        }
        refuseRanking(de);
        checkFormula(de);
        support.stamp(de);
        support.em().persist(de);
        dimension.getDynamicElements().add(de);
        support.em().flush();
        UndoRecorder.created(de);
        return de;
    }

    @PUT
    @Path("/{id}")
    @Operation(summary = "Update a dynamic element", description = "Omitted fields unchanged; \"\" clears description, script and orderProperty; "
            + "a given 'filters' list replaces all filter rows. "
            + "A TIME or RANKING element keeps no filter rows (400 when given; an update drops leftover rows). version (or If-Match) with the "
            + "version read: 409 when the element was changed meanwhile.")
    public DynamicElementPayload update(@PathParam("id") Long id, @HeaderParam("If-Match") String ifMatch, DynamicElementPayload request) {
        DynamicElement de = support.requireEditable(DynamicElement.class, id, "Dynamic element");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ApiSupport.requireVersion(de, ApiSupport.expectedVersion(request.version, ifMatch), "Dynamic element " + id);
        if (request.dimensionId != null && !request.dimensionId.equals(OlapRestSupport.idOf(de.getDimension()))) {
            throw OlapApiException.badRequest("dimensionId cannot be changed");
        }
        if (request.viewId != null && !request.viewId.equals(OlapRestSupport.idOf(de.getView()))) {
            throw OlapApiException.badRequest("viewId cannot be changed");
        }
        if (request.type != null && request.type != de.getType()) {
            ElementOperation keep = de.getOperation();
            de.setType(request.type); // resets operation (feature #830) -- restore unless no longer valid
            if (request.operation == null && (keep != ElementOperation.SCRIPT || request.type == DynamicType.EXPLICIT)) {
                de.setOperation(keep);
            }
        }
        applyFields(de, request);
        checkName(de);
        if (de.getType() == DynamicType.TIME || de.getType() == DynamicType.RANKING) {
            if (request.filters != null && !request.filters.isEmpty()) {
                requireFiltersAllowed(de);
            }
            // as the calendar editor's (and the ranking form's) save: rows left over from another type would leave the element empty
            de.getElementFilters().clear();
        } else if (request.filters != null) {
            de.getElementFilters().clear(); // orphanRemoval deletes the old rows
            for (int i = 0; i < request.filters.size(); i++) {
                de.getElementFilters().add(newFilter(de, request.filters.get(i), i));
            }
        }
        refuseRanking(de);
        if (request.script != null || request.operation != null || request.type != null || request.filters != null) {
            checkFormula(de); // another change goes through, also for an element stored with a broken formula
        }
        support.stamp(de);
        changed(de);
        support.em().flush();
        DynamicElementRename.afterSave(support.em(), de); // the layouts reference it by name (layout version 2)
        return OlapDtoMapper.dynamicElement(de);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a dynamic element", description = "409 while views/dashboard charts select it or composite / all-the-rest "
            + "elements reference it (the body lists them) -- deleting anyway (force=true) makes those silently lose it.")
    public Response delete(@PathParam("id") Long id, @QueryParam("force") boolean force) {
        DynamicElement de = support.requireDeletable(DynamicElement.class, id, "Dynamic element");
        if (!force) {
            DynamicElementReferences references = DynamicElementReferences.find(support.em(), de);
            if (!references.isEmpty()) {
                throw OlapApiException.conflict("Dynamic element " + id + " is still used by " + references.describe()
                        + ". Remove those uses first, or delete with ?force=true.");
            }
        }
        remove(support.em(), de);
        return Response.noContent().build();
    }

    /**
     * Deletes the dynamic element; whoever refers to it loses it. The caller checks the right to delete and the references
     * (the MCP undo of an element the user created needs only manage).
     */
    public static void remove(EntityManager em, DynamicElement de) {
        de.getDimension().getDynamicElements().remove(de);
        if (de.getView() != null) {
            de.getView().getDynamicElements().remove(de);
        }
        em.remove(de);
    }

    // --- filter rows -------------------------------------------------------

    @GET
    @Path("/{id}/filters")
    @Operation(summary = "List a dynamic element's filter rows")
    public List<ElementFilterPayload> listFilters(@PathParam("id") Long id) {
        return OlapDtoMapper.dynamicElement(support.requireReadable(DynamicElement.class, id, "Dynamic element")).filters;
    }

    @POST
    @Path("/{id}/filters")
    @Operation(summary = "Add a filter row", description = "sortOrder defaults to after the last row. 400 on a TIME element.")
    public Response addFilter(@PathParam("id") Long id, ElementFilterPayload request) {
        DynamicElement de = support.requireEditable(DynamicElement.class, id, "Dynamic element");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        requireFiltersAllowed(de);
        int next = de.getElementFilters().stream().map(ElementAccess::getSortOrder).filter(Objects::nonNull).mapToInt(Integer::intValue).max().orElse(-1) + 1;
        ElementAccess ea = newFilter(de, request, next);
        de.getElementFilters().add(ea);
        refuseRanking(de);
        changed(de);
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.filter(ea)).build();
    }

    @PUT
    @Path("/{id}/filters/{filterId}")
    @Operation(summary = "Update a filter row", description = "Omitted fields unchanged.")
    public ElementFilterPayload updateFilter(@PathParam("id") Long id, @PathParam("filterId") Long filterId, ElementFilterPayload request) {
        DynamicElement de = support.requireEditable(DynamicElement.class, id, "Dynamic element");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        ElementAccess ea = requireFilter(de, filterId);
        applyFilterFields(ea, request);
        refuseRanking(de);
        changed(de);
        support.em().flush();
        return OlapDtoMapper.filter(ea);
    }

    @DELETE
    @Path("/{id}/filters/{filterId}")
    @Operation(summary = "Delete a filter row")
    public Response deleteFilter(@PathParam("id") Long id, @PathParam("filterId") Long filterId) {
        DynamicElement de = support.requireEditable(DynamicElement.class, id, "Dynamic element");
        de.getElementFilters().remove(requireFilter(de, filterId));
        changed(de);
        return Response.noContent().build();
    }

    // --- helpers -----------------------------------------------------------

    /**
     * The filter rows are the inverse side ({@code mappedBy}): changing only them leaves the element itself clean, so
     * Hibernate would raise neither its version nor its modification date. Setting the date makes it dirty, and the
     * flush raises the version the next PUT is checked against.
     */
    private static void changed(DynamicElement de) {
        de.setModificationDate(Instant.now());
    }

    private static void applyFields(DynamicElement de, DynamicElementPayload r) {
        if (r.name != null) {
            de.setName(r.name.trim());
        }
        if (r.tags != null) {
            if (r.tags.size() > 1) {
                throw OlapApiException.badRequest("A dynamic element has one tag at most");
            }
            de.setTags(OlapDtoMapper.storedTags(r.tags));
        }
        if (r.description != null) {
            de.setDescription(OlapRestSupport.blankToNull(r.description)); // "" clears, as everywhere in the OLAP API; null leaves it
        }
        if (r.operation != null) {
            if (r.operation == ElementOperation.LEAVES) {
                throw OlapApiException.badRequest("operation LEAVES is internal and cannot be set");
            }
            if (r.operation == ElementOperation.SCRIPT && de.getType() != DynamicType.EXPLICIT) {
                throw OlapApiException.badRequest("operation SCRIPT is only valid for type EXPLICIT");
            }
            de.setOperation(r.operation);
        }
        if (r.expansion != null) {
            de.setExpansion(r.expansion);
        }
        if (r.visible != null) {
            de.setVisible(r.visible);
        }
        if (r.levelOpen != null) {
            de.setLevelOpen(r.levelOpen);
        }
        if (r.orderProperty != null) {
            de.setOrderProperty(OlapRestSupport.blankToNull(r.orderProperty));
        }
        if (r.orderMode != null) {
            de.setOrderMode(r.orderMode);
        }
        if (r.calcConsolidates != null) {
            de.setCalcConsolidates(r.calcConsolidates);
        }
        if (r.showSingleRoot != null) {
            de.setShowSingleRoot(r.showSingleRoot);
        }
        if (r.active != null) {
            de.setActive(r.active);
        }
        if (r.script != null) {
            de.setScript(OlapRestSupport.blankToNull(r.script));
        }
        if (de.getType() == DynamicType.RANKING) {
            checkRanking(de);
        }
    }

    /** A Composition or 'All the Rest' naming a Ranking: 400 (DynamicElementCalculator.namedRanking). */
    private static void refuseRanking(DynamicElement de) {
        String ranking = de.getDimension() != null ? DynamicElementCalculator.namedRanking(de, de.getDimension().getDynamicElements()) : null;
        if (ranking != null) {
            throw OlapApiException.badRequest("The Ranking " + ranking + " cannot be part of a " + de.getType() + ": its members are calculated per "
                    + "View. Use the Ranking's rest instead.");
        }
    }

    /** A SCRIPT element whose formula can't be calculated would show 0 in every View: 400 with what is wrong. */
    private static void checkFormula(DynamicElement de) {
        String problem = de.formulaProblem();
        if (problem != null) {
            throw OlapApiException.badRequest("script: " + problem);
        }
    }

    /** A RANKING element's configuration is its script (RankingDefinition); one that a View could not use is refused. */
    private static void checkRanking(DynamicElement de) {
        if (!RankingDefinition.isRanking(de.getScript())) {
            throw OlapApiException.badRequest("A RANKING element needs its configuration in 'script', e.g. "
                    + "<ranking method=\"abc\"><value dimension=\"Kennzahl\" element=\"Umsatz\"/></ranking>");
        }
        String problem;
        try {
            problem = RankingDefinition.parse(de.getScript()).problem();
        } catch (IllegalArgumentException e) {
            problem = e.getMessage();
        }
        if (problem != null) {
            throw OlapApiException.badRequest(problem);
        }
        de.getElementFilters().clear(); // a ranking has no rule rows
        de.setOperation(ElementOperation.SUM); // its root and classes sum their members
    }

    /** Shared with DynamicElementUI.validateName via NamingRules. */
    private void checkName(DynamicElement de) {
        OlapRestSupport.check(NamingRules.dynamicElementName(support.em(), de.getDimension().getId(), OlapRestSupport.idOf(de.getView()), de.getName(),
                de.getId()), "Dynamic element");
    }

    /**
     * A TIME element takes its span from its script and is calculated only without filter rows
     * ({@code DynamicElement.getTree}); with one it stays an empty element. The calendar editor
     * drops them on save, so the API refuses them.
     */
    private static void requireFiltersAllowed(DynamicElement de) {
        if (de.getType() == DynamicType.TIME) {
            throw OlapApiException.badRequest("A TIME element has no filter rows: its time span comes from its script");
        }
        if (de.getType() == DynamicType.RANKING) {
            throw OlapApiException.badRequest("A RANKING element has no filter rows: its configuration is its script");
        }
    }

    private static ElementAccess newFilter(DynamicElement de, ElementFilterPayload r, int defaultSortOrder) {
        if (r == null) {
            throw OlapApiException.badRequest("null filter row");
        }
        ElementAccess ea = new ElementAccess();
        ea.setElement(de);
        ea.setSortOrder(defaultSortOrder);
        applyFilterFields(ea, r);
        return ea;
    }

    /** Also for access rules ({@link DimensionAccessResource}): their rows are the same ElementAccess rows. */
    static void applyFilterFields(ElementAccess ea, ElementFilterPayload r) {
        if (r.sortOrder != null) {
            ea.setSortOrder(r.sortOrder);
        }
        if (r.accept != null) {
            ea.setAccept(r.accept);
        }
        if (r.operator != null) {
            ea.setOperator(r.operator);
        }
        if (r.mode != null) {
            ea.setMode(r.mode);
        }
        if (r.value != null) {
            ea.setValue(r.value);
        }
        if (r.attribute != null) {
            ea.setAttribute(r.attribute.isBlank() ? null : r.attribute);
        }
        if (r.ignoreCase != null) {
            ea.setIgnoreCase(r.ignoreCase);
        }
        if (r.block != null) {
            ea.setBlock(r.block);
        }
        if (r.weight != null) {
            ea.setWeight(r.weight);
        }
        if (r.active != null) {
            ea.setActive(r.active);
        }
    }

    private static ElementAccess requireFilter(DynamicElement de, Long filterId) {
        return de.getElementFilters().stream().filter(ea -> Objects.equals(ea.getId(), filterId)).findFirst()
                .orElseThrow(() -> OlapApiException.notFound("Filter", filterId + " of dynamic element " + de.getId()));
    }
}
