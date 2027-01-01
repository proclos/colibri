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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.rest.ApiLimits;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.olap.dto.DataPayloads;
import com.proclos.colibriweb.rest.olap.dto.DynamicElementPayloads.DynamicElementPayload;
import com.proclos.colibriweb.olap.CompositeAttributes;
import com.proclos.colibriweb.olap.ManagedDimensionSync;
import com.proclos.colibriweb.olap.PaloLibUtil;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.AttributePiecePayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.DimensionPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.DimensionQueryRequest;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.ElementPayload;
import com.proclos.colibriweb.rest.olap.dto.LookupPayloads.SyntheticAttributePayload;
import com.proclos.colibriweb.undo.UndoRecorder;

import com.proclos.etl.core.util.Errors;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DefaultValue;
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
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Managed-dimension lookup, plus what a View layout / dynamic element can reference: OLAP elements, dynamic elements,
 * synthetic (composite) attributes. Writable: a dimension's friendly name and description, and its synthetic attributes:
 * created, changed (pieces with date patterns and labels, description, multi-column, delimiter, as the attribute panel
 * saves them) and deleted.
 */
@Transactional
@Path("/api/olap/dimensions")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP dimensions", description = "Managed dimensions and their dynamic elements / synthetic attributes")
public class DimensionResource {

    private static final Logger log = LogManager.getLogger(DimensionResource.class);

    @Inject
    CubeReads reads;

    @Inject
    OlapRestSupport support;

    @GET
    @Operation(summary = "List managed dimensions", description = "Filters: connectionId or connection (name), projectId or project "
            + "(name), name (exact, the OLAP dimension name). Paged: offset, limit (default 100, at most 1000). With connectionId or connection, "
            + "the connection's OLAP dimensions not managed yet (a new database, a dimension a load just created) are registered first, as "
            + "opening the connection in KJUB does.")
    public Page<DimensionPayload> listDimensions(@QueryParam("connectionId") Long connectionId, @QueryParam("connection") String connectionName,
            @QueryParam("projectId") Long projectId, @QueryParam("project") String projectName, @QueryParam("name") String name,
            @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        registerMissing(connectionId, connectionName);
        List<ManagedDimension> dimensions = new ListFilter("d").where("d.connection.type in :types", Map.of("types", Connection.olapTypes()))
                .eq("connection.id", connectionId).eq("connection.name", connectionName).eq("connection.project.id", projectId)
                .eq("connection.project.name", projectName).eq("name", name).list(support.em(), ManagedDimension.class);
        return Page.slice(support.readable(dimensions), offset, limit, OlapDtoMapper::dimension);
    }

    /**
     * The managed dimensions of the named connection(s) the caller may read, completed from the OLAP database: until
     * 2026-12-17 a new connection's dimensions were listed only after a View or KJUB had opened it. A server that can't be
     * reached leaves the list as stored.
     */
    private void registerMissing(Long connectionId, String connectionName) {
        List<Connection> connections;
        if (connectionId != null) {
            Connection c = support.em().find(Connection.class, connectionId);
            connections = c != null ? List.of(c) : List.of();
        } else if (connectionName != null && !connectionName.isBlank()) {
            connections = support.em().createQuery("select c from Connection c where c.name = :name and c.type in :types", Connection.class)
                    .setParameter("name", connectionName).setParameter("types", Connection.olapTypes()).getResultList();
        } else {
            return;
        }
        for (Connection c : connections) {
            if (!c.isOlap() || !support.canRead(c) || (c.getProject() != null && Boolean.FALSE.equals(c.getProject().getActive()))) {
                continue;
            }
            try {
                ManagedDimensionSync.addMissing(c);
            } catch (Exception e) {
                log.warn("Managed dimensions of connection " + c.getName() + " (" + c.getId() + ") not completed: " + Errors.describe(e));
            }
        }
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a managed dimension")
    public DimensionPayload getDimension(@PathParam("id") Long id) {
        return OlapDtoMapper.dimension(support.requireReadable(ManagedDimension.class, id, "Dimension"));
    }

    @GET
    @Path("/{id}/dynamic-elements")
    @Operation(summary = "List a dimension's dynamic elements", description = "Global elements; with viewId, that view's local elements are included too.")
    public List<DynamicElementPayload> listDimensionDynamicElements(@PathParam("id") Long id, @QueryParam("viewId") Long viewId) {
        ManagedDimension dimension = support.requireReadable(ManagedDimension.class, id, "Dimension");
        List<DynamicElement> elements = new ArrayList<>(dimension.getGlobalDynamicElements());
        if (viewId != null) {
            support.requireReadable(View.class, viewId, "View");
            elements.addAll(dimension.getLocalDynamicElements(viewId));
        }
        return elements.stream().sorted().map(OlapDtoMapper::dynamicElement).toList();
    }

    @GET
    @Path("/{id}/elements")
    @Operation(summary = "Browse a dimension's OLAP elements", description = "Roots (or the children of 'parent', a backslash-joined path "
            + "like 'Alle Jahre\\2024') with their ids in the OLAP database, expanded 'depth' levels (1-3), at most 'limit' elements per level (default 200, at most colibri.api.limits.browseElements, 5000). 'attribute' adds that attribute's "
            + "value per element: an OLAP attribute, or a synthetic attribute of the dimension as a View shows it (a multi-column one "
            + "also as attributeValues, one per column). Reads the OLAP server; 502 if unreachable.")
    public List<ElementPayload> listElements(@PathParam("id") Long id, @QueryParam("parent") String parent,
            @QueryParam("depth") @DefaultValue("1") int depth, @QueryParam("limit") @DefaultValue("200") int limit,
            @QueryParam("attribute") String attribute) {
        ManagedDimension managed = support.requireReadable(ManagedDimension.class, id, "Dimension");
        if (depth < 1 || depth > 3) {
            throw OlapApiException.badRequest("depth must be 1..3");
        }
        if (limit < 1 || limit > ApiLimits.browseElements()) {
            throw OlapApiException.badRequest("limit must be 1.." + ApiLimits.browseElements() + " (" + ApiLimits.BROWSE_ELEMENTS + ")");
        }
        try {
            IDimension dimension = managed.getConnection().getDatabase().getDimensionByName(managed.getName());
            if (dimension == null) {
                throw OlapApiException.notFound("OLAP dimension", managed.getName());
            }
            dimension.load(); // as olapDimension: an embedded dimension may not be loaded yet
            Function<IElement, Long> ids = DimensionQuery.databaseIds(dimension);
            dimension = visible(managed, dimension);
            Function<IElement, List<String>> att = null;
            if (attribute != null && !attribute.isBlank()) {
                att = attributeReader(managed, dimension, attribute);
            }
            List<String> parentPath = new ArrayList<>();
            IElement[] level = dimension.getRootElements();
            if (parent != null && !parent.isBlank()) {
                for (String segment : PaloLibUtil.stringPathToStringArray(parent)) {
                    IElement match = Arrays.stream(level).filter(e -> e.getName().equals(segment)).findFirst()
                            .orElseThrow(() -> OlapApiException.badRequest("No element '" + segment + "' at path " + parentPath));
                    parentPath.add(match.getName());
                    level = match.getChildren();
                }
            }
            return elements(level, parentPath, depth, limit, ids, att);
        } catch (OlapApiException e) {
            throw e;
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed: " + e.getMessage(), e);
        }
    }

    @GET
    @Path("/{id}/search")
    @Operation(summary = "Find elements by name", description = "Elements whose name or readable name (the attribute Name) contains text, ignoring case, only those the caller may see, dynamic "
            + "elements included, with their ids in the OLAP database; limit (default 100, at most 1000), total tells how many match.")
    public CubeReads.Found search(@PathParam("id") Long id, @QueryParam("text") String text, @QueryParam("limit") @DefaultValue("100") int limit) {
        ManagedDimension managed = support.requireReadable(ManagedDimension.class, id, "Dimension");
        ViewReads.requireActiveProject(managed.getConnection().getProject(), "Dimension " + id);
        if (limit < 1 || limit > 1000) {
            throw OlapApiException.badRequest("limit must be 1..1000");
        }
        return reads.find(support.currentUser(), managed.getConnection(), managed.getName(), text, limit);
    }

    @POST
    @Path("/{id}/attribute-values")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Read attribute values", description = "Several attributes, OLAP and composite ones, of the given elements, a parent's children, or the dimension from the top down.")
    public CubeReads.Attributes attributeValues(@PathParam("id") Long id, DataPayloads.AttributeValuesRequest request) {
        ManagedDimension managed = support.requireReadable(ManagedDimension.class, id, "Dimension");
        ViewReads.requireActiveProject(managed.getConnection().getProject(), "Dimension " + id);
        DataPayloads.AttributeValuesRequest r = request != null ? request : new DataPayloads.AttributeValuesRequest();
        int limit = r.limit == null ? 1000 : r.limit;
        if (limit < 1 || limit > 10_000) {
            throw OlapApiException.badRequest("limit must be 1..10000");
        }
        return reads.attributes(support.currentUser(), managed.getConnection(), managed.getName(), r.attributes, r.elements, r.parent, limit);
    }

    @POST
    @Path("/{id}/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Query a dimension's elements with an extract filter", description = "Selects elements with 'filter', the XML of a "
            + "dimension extract's conditions (same filter code as the extracts and KJUB rules), and returns them complete: as trees "
            + "(format tree, default: roots are the selected elements without a selected parent, children nested, weight per link) or "
            + "as a flat list (format flat: name, id, type, selected parents with weights, childCount among the selected, attributes; "
            + "offset/limit page it). 'attributes' adds the named attributes' values ([\"*\"]: all). No per-level limit; the answer "
            + "is streamed. Reads the OLAP server; 502 if unreachable.")
    public Response queryElements(@PathParam("id") Long id, DimensionQueryRequest request) {
        ManagedDimension managed = support.requireReadable(ManagedDimension.class, id, "Dimension");
        DimensionQueryRequest r = request != null ? request : new DimensionQueryRequest();
        DimensionQuery.Format format;
        try {
            format = r.format == null || r.format.isBlank() ? DimensionQuery.Format.TREE : DimensionQuery.Format.valueOf(r.format.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw OlapApiException.badRequest("format: tree or flat");
        }
        int offset = r.offset != null ? r.offset : 0;
        if (offset < 0 || (r.limit != null && r.limit < 0)) {
            throw OlapApiException.badRequest("offset and limit must not be negative");
        }
        if (format == DimensionQuery.Format.TREE && (r.offset != null || r.limit != null)) {
            throw OlapApiException.badRequest("offset/limit page the flat format; a tree is always complete");
        }
        IDimension dimension;
        try {
            dimension = managed.getConnection().getDatabase().getDimensionByName(managed.getName());
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed: " + e.getMessage(), e);
        }
        if (dimension == null) {
            throw OlapApiException.notFound("OLAP dimension", managed.getName());
        }
        Function<IElement, Long> ids = DimensionQuery.databaseIds(dimension);
        dimension = visible(managed, dimension);
        var definition = DimensionQuery.definition(managed.getName(), r.filter);
        List<IAttribute> attributes = DimensionQuery.attributes(dimension, r.attributes);
        List<IElement> selected = DimensionQuery.select(dimension, definition);
        boolean countOnly = Boolean.TRUE.equals(r.countOnly);
        if (!countOnly && !attributes.isEmpty() && !selected.isEmpty()) {
            dimension.preloadAttributes(attributes); // a driver that loads values lazily does it once, not per element
        }
        IDimension d = dimension;
        StreamingOutput body = out -> {
            try (JsonGenerator json = JSON.createGenerator(out)) {
                DimensionQuery.write(json, d, selected, ids, attributes, format, countOnly, offset, r.limit);
            }
        };
        return Response.ok(body, MediaType.APPLICATION_JSON).build();
    }

    /** The dimension as the caller may see it (access rules of their groups), as KJUB and the client API show it. */
    private IDimension visible(ManagedDimension managed, IDimension dimension) {
        try {
            return managed.visibleTo(support.currentUser(), dimension);
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed: " + e.getMessage(), e);
        }
    }

    private static final JsonFactory JSON = new JsonFactory();

    /**
     * The values of the attribute per element: an OLAP attribute's (one value), else a synthetic attribute's of the
     * dimension as a View shows it (one value per column). 400 if the dimension has neither by that name.
     */
    static Function<IElement, List<String>> attributeReader(ManagedDimension managed, IDimension dimension, String attribute) {
        IAttribute olapAttribute = dimension.getAttributeByName(attribute);
        if (olapAttribute != null) {
            return e -> {
                String v = "";
                try {
                    v = olapAttribute.evaluate(e, false).toString();
                } catch (Exception notSet) {
                    // attribute not present on this element
                }
                return v.isEmpty() ? List.of() : List.of(v);
            };
        }
        ManagedAttribute composite = managed.getSyntheticAttributes().stream().filter(a -> attribute.equals(a.getName())).findFirst().orElse(null);
        if (composite == null) {
            throw OlapApiException.badRequest("Dimension " + managed.getName() + " has no attribute '" + attribute + "' (attributes: "
                    + String.join(", ", attributeNames(managed, dimension)) + ")");
        }
        SyntheticAttribute evaluable = CompositeAttributes.evaluable(composite, dimension);
        return e -> CompositeAttributes.values(evaluable, e);
    }

    /** The OLAP attributes of the dimension, then its synthetic ones. */
    static List<String> attributeNames(ManagedDimension managed, IDimension dimension) {
        List<String> names = new ArrayList<>();
        for (IAttribute a : dimension.getAttributes()) {
            if (!a.getName().startsWith("#_")) {
                names.add(a.getName());
            }
        }
        managed.getSyntheticAttributes().forEach(a -> names.add(a.getName()));
        return names;
    }

    private static List<ElementPayload> elements(IElement[] level, List<String> parentPath, int depth, int limit,
            Function<IElement, Long> ids, Function<IElement, List<String>> att) {
        List<ElementPayload> result = new ArrayList<>();
        for (int i = 0; i < Math.min(level.length, limit); i++) {
            IElement e = level[i];
            ElementPayload p = new ElementPayload();
            p.name = e.getName();
            p.id = ids.apply(e);
            p.path = new ArrayList<>(parentPath);
            p.path.add(e.getName());
            p.type = e.getType() != null ? e.getType().name() : null;
            p.childCount = e.getChildCount();
            if (att != null) {
                List<String> values = att.apply(e);
                String joined = String.join(" | ", values); // the columns in their places, "" where there is none
                p.attributeValue = values.stream().allMatch(String::isEmpty) ? null : joined;
                if (values.size() > 1) {
                    p.attributeValues = values;
                }
            }
            if (depth > 1 && p.childCount > 0) {
                p.children = elements(e.getChildren(), p.path, depth - 1, limit, ids, att);
                if (p.childCount > limit) {
                    p.truncated = true;
                }
            }
            result.add(p);
        }
        return result;
    }

    @GET
    @Path("/{id}/synthetic-attributes")
    @Operation(summary = "List a dimension's synthetic attributes", description = "Usable as a layout dimension's display 'attribute'.")
    public List<SyntheticAttributePayload> listSyntheticAttributes(@PathParam("id") Long id) {
        ManagedDimension dimension = support.requireReadable(ManagedDimension.class, id, "Dimension");
        return dimension.getSyntheticAttributes().stream().sorted().map(OlapDtoMapper::syntheticAttribute).toList();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a managed dimension", description = "friendlyName and description; a field left out keeps its value. "
            + "The OLAP name, connection and the rest are not changed here.")
    public DimensionPayload updateDimension(@PathParam("id") Long id, DimensionPayload request) {
        ManagedDimension dimension = support.requireEditable(ManagedDimension.class, id, "Dimension");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        if (request.name != null && !request.name.equals(dimension.getName())) {
            throw OlapApiException.badRequest("name cannot be changed: it is the OLAP dimension's");
        }
        if (request.friendlyName != null) {
            dimension.setFriendlyName(request.friendlyName.isBlank() ? null : request.friendlyName.trim());
        }
        if (request.description != null) {
            dimension.setDescription(request.description.isBlank() ? null : request.description);
        }
        support.stamp(dimension);
        support.em().flush();
        return OlapDtoMapper.dimension(dimension);
    }

    @GET
    @Path("/{id}/synthetic-attributes/{attributeId}")
    @Operation(summary = "Get a synthetic attribute", description = "With its pieces.")
    public SyntheticAttributePayload getSyntheticAttribute(@PathParam("id") Long id, @PathParam("attributeId") Long attributeId) {
        return OlapDtoMapper.syntheticAttribute(attributeOf(support.requireReadable(ManagedDimension.class, id, "Dimension"), attributeId));
    }

    @PUT
    @Path("/{id}/synthetic-attributes/{attributeId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a synthetic attribute", description = "description, multiColumn, delimiter, pieces (all of them, in order); a "
            + "field left out keeps its value; each piece's attribute must be one of the dimension's OLAP attributes (400 names them). "
            + "The name stays: Views and dynamic elements refer to it.")
    public SyntheticAttributePayload updateSyntheticAttribute(@PathParam("id") Long id, @PathParam("attributeId") Long attributeId,
            SyntheticAttributePayload request) {
        ManagedAttribute attribute = attributeOf(support.requireEditable(ManagedDimension.class, id, "Dimension"), attributeId);
        UndoRecorder.touch(attribute);
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        if (request.name != null && !request.name.equals(attribute.getName())) {
            throw OlapApiException.badRequest("name cannot be changed here");
        }
        if (request.description != null) {
            attribute.setDescription(request.description.isBlank() ? null : request.description);
        }
        if (request.multiColumn != null) {
            attribute.setMultiColumn(request.multiColumn);
        }
        if (request.delimiter != null) {
            if (request.delimiter.length() > ManagedAttribute.MAX_DELIMITER_LENGTH) {
                throw OlapApiException.badRequest("delimiter: at most " + ManagedAttribute.MAX_DELIMITER_LENGTH + " characters");
            }
            attribute.setDelimiter(request.delimiter.isEmpty() ? null : request.delimiter);
        }
        if (request.pieces != null) {
            checkPieces(request.pieces, olapDimension(attribute.getDimension()));
            attribute.setXml(contentXml(request.pieces));
            attribute.setValueList(null); // read again from the new XML when it is next used
        }
        support.stamp(attribute);
        support.em().flush();
        return OlapDtoMapper.syntheticAttribute(attribute);
    }

    @POST
    @Path("/{id}/synthetic-attributes")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a synthetic attribute", description = "name and pieces required: each piece an OLAP attribute of the "
            + "dimension, or no attribute for the element's own name; multiColumn (default false: one label, the pieces joined by the "
            + "delimiter), delimiter (default a space), description. The name must be new among the dimension's synthetic attributes "
            + "and differ from its OLAP attributes (ignoring case). Needs manage. 201 with the attribute.")
    public Response createSyntheticAttribute(@PathParam("id") Long id, SyntheticAttributePayload request) {
        ManagedDimension dimension = support.requireEditable(ManagedDimension.class, id, "Dimension");
        if (request == null) {
            throw OlapApiException.badRequest("body required");
        }
        if (request.pieces == null) {
            throw OlapApiException.badRequest("pieces required");
        }
        IDimension olap = olapDimension(dimension);
        String name = checkedName(dimension, olap, request.name);
        checkPieces(request.pieces, olap);
        ManagedAttribute attribute = new ManagedAttribute();
        attribute.setDimension(dimension);
        attribute.setName(name);
        attribute.setActive(Boolean.TRUE);
        attribute.setDescription(request.description == null || request.description.isBlank() ? null : request.description);
        attribute.setMultiColumn(Boolean.TRUE.equals(request.multiColumn));
        if (request.delimiter != null && !request.delimiter.isEmpty()) {
            if (request.delimiter.length() > ManagedAttribute.MAX_DELIMITER_LENGTH) {
                throw OlapApiException.badRequest("delimiter: at most " + ManagedAttribute.MAX_DELIMITER_LENGTH + " characters");
            }
            attribute.setDelimiter(request.delimiter);
        }
        attribute.setXml(contentXml(request.pieces));
        support.stamp(attribute);
        support.em().persist(attribute);
        dimension.getSyntheticAttributes().add(attribute);
        support.em().flush();
        UndoRecorder.created(attribute);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.syntheticAttribute(attribute)).build();
    }

    @DELETE
    @Path("/{id}/synthetic-attributes/{attributeId}")
    @Operation(summary = "Delete a synthetic attribute", description = "409 while Views or dashboard charts show it (the body lists them) -- "
            + "deleting anyway (force=true) makes those show the element names instead. Needs admin, as deleting in KJUB.")
    public Response deleteSyntheticAttribute(@PathParam("id") Long id, @PathParam("attributeId") Long attributeId,
            @QueryParam("force") boolean force) {
        ManagedAttribute attribute = attributeOf(support.requireDeletable(ManagedDimension.class, id, "Dimension"), attributeId);
        UndoRecorder.touch(attribute);
        if (!force) {
            List<CompositeAttributes.Reference> references = CompositeAttributes.references(support.em(), attribute);
            if (!references.isEmpty()) {
                throw OlapApiException.conflict("Synthetic attribute " + attributeId + " is shown by " + references.stream()
                        .map(CompositeAttributes.Reference::toString).collect(java.util.stream.Collectors.joining(", "))
                        + ". Change those first, or delete with ?force=true.");
            }
        }
        CompositeAttributes.remove(support.em(), attribute);
        return Response.noContent().build();
    }

    /** The OLAP dimension behind a managed one; 404 if the OLAP database lacks it, 502 if the server is unreachable. */
    static IDimension olapDimension(ManagedDimension managed) {
        IDimension dimension;
        try {
            dimension = managed.getConnection().getDatabase().getDimensionByName(managed.getName());
        } catch (Exception e) {
            throw OlapApiException.olapUnavailable("OLAP lookup failed: " + e.getMessage(), e);
        }
        if (dimension == null) {
            throw OlapApiException.notFound("OLAP dimension", managed.getName());
        }
        dimension.load(); // an embedded dimension not yet loaded (or unloaded after its expiry) has no attributes
        return dimension;
    }

    /**
     * A new synthetic attribute's name, trimmed: not blank, XML-safe, new among the dimension's synthetic attributes and not
     * an OLAP attribute's name (both ignoring case: a View's layout names its attribute, and the OLAP one would be found first).
     */
    static String checkedName(ManagedDimension dimension, IDimension olap, String requested) {
        String name = requested == null ? "" : requested.trim();
        if (name.isEmpty()) {
            throw OlapApiException.badRequest("name required");
        }
        if (name.length() > 255) {
            throw OlapApiException.badRequest("name: at most 255 characters");
        }
        String reason = org.jdom2.Verifier.checkCharacterData(name);
        if (reason != null) {
            throw OlapApiException.badRequest("name: " + reason);
        }
        if (dimension.getSyntheticAttributes().stream().anyMatch(a -> name.equalsIgnoreCase(a.getName()))) {
            throw OlapApiException.conflict("Dimension " + dimension.getName() + " has a synthetic attribute '" + name + "' already");
        }
        for (IAttribute a : olap.getAttributes()) {
            if (name.equalsIgnoreCase(a.getName())) {
                throw OlapApiException.badRequest("'" + name + "' is an OLAP attribute of " + dimension.getName() + ": choose another name");
            }
        }
        return name;
    }

    /** Each piece names an OLAP attribute of the dimension (or none: the element's name); 400 lists the dimension's attributes. */
    static void checkPieces(List<AttributePiecePayload> pieces, IDimension olap) {
        List<String> known = new ArrayList<>();
        for (IAttribute a : olap.getAttributes()) {
            if (!a.getName().startsWith("#_")) {
                known.add(a.getName());
            }
        }
        for (AttributePiecePayload p : pieces) {
            if (p != null && p.attribute != null && !p.attribute.isBlank() && !known.contains(p.attribute.trim())) {
                throw OlapApiException.badRequest("pieces: dimension " + olap.getName() + " has no OLAP attribute '" + p.attribute.trim()
                        + "' (it has: " + (known.isEmpty() ? "none" : String.join(", ", known)) + ")");
            }
        }
    }

    private static ManagedAttribute attributeOf(ManagedDimension dimension, Long attributeId) {
        return dimension.getSyntheticAttributes().stream().filter(a -> attributeId.equals(a.getId())).findFirst()
                .orElseThrow(() -> OlapApiException.notFound("Synthetic attribute", attributeId));
    }

    /** The content XML the attribute panel stores (ManagedAttribute.calculateAttributeXml), from the request's pieces. */
    static String contentXml(List<AttributePiecePayload> pieces) {
        if (pieces.isEmpty()) {
            throw OlapApiException.badRequest("pieces: at least one");
        }
        Element content = new Element("content");
        for (AttributePiecePayload p : pieces) {
            if (p == null) {
                throw OlapApiException.badRequest("pieces: an empty entry");
            }
            Element item = new Element("item");
            content.addContent(item);
            if (p.attribute != null && !p.attribute.isBlank()) {
                item.setText(p.attribute.trim());
            }
            if (p.label != null) {
                item.setAttribute("label", p.label);
            }
            if (p.dateInputFormat != null) {
                item.setAttribute("dateInputFormat", checkedPattern(p.dateInputFormat));
            }
            if (p.dateOutputFormat != null) {
                item.setAttribute("dateOutputFormat", checkedPattern(p.dateOutputFormat));
            }
        }
        try {
            return XMLUtil.jdomToString(content, Format.getPrettyFormat().setOmitDeclaration(true));
        } catch (Exception e) {
            throw OlapApiException.badRequest("pieces: " + e.getMessage());
        }
    }

    private static String checkedPattern(String pattern) {
        try {
            new SimpleDateFormat(pattern); // what SyntheticAttribute reads and writes dates with
            return pattern;
        } catch (IllegalArgumentException e) {
            throw OlapApiException.badRequest("not a date pattern: " + pattern + " (" + e.getMessage() + ")");
        }
    }
}
