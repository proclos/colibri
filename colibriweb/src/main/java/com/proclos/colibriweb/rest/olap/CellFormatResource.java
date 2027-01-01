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

import java.util.ArrayList;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.rest.olap.dto.CellFormatPayloads.CellFormatPayload;
import com.proclos.colibriweb.rest.olap.dto.CellFormatPayloads.CreateCellFormatRequest;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ViewFormats;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Cell (number) formats. Custom formats are global rows, not per project; after persisting one,
 * {@link ViewFormats}' in-memory list is updated the same way {@code CellFormatModule}'s editor
 * does, so the format is selectable in the View editor without a restart.
 */
@Transactional
@Path("/api/olap/cell-formats")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP cell formats", description = "Number formats selectable as a View's numberFormat")
public class CellFormatResource {

    @Inject
    OlapRestSupport support;

    @GET
    @Operation(summary = "List cell formats", description = "Custom formats; with includeBuiltIn=true also the built-in ones (id-less).")
    public List<CellFormatPayload> list(@QueryParam("includeBuiltIn") boolean includeBuiltIn) {
        support.currentUser(); // authenticate + sync the caller like every other endpoint
        List<CellFormatPayload> result = new ArrayList<>();
        if (includeBuiltIn) {
            for (CellFormat f : ViewFormats.getInstance().getFormats()) {
                if (f.getId() == null) {
                    result.add(OlapDtoMapper.cellFormat(f, true));
                }
            }
        }
        for (CellFormat f : customFormats()) {
            result.add(OlapDtoMapper.cellFormat(f, false));
        }
        return result;
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a custom cell format")
    public CellFormatPayload get(@PathParam("id") Long id) {
        support.currentUser();
        return OlapDtoMapper.cellFormat(support.find(CellFormat.class, id, "Cell format"), false);
    }

    @POST
    @Operation(summary = "Create a custom cell format", description = "409 if a format with the same (normalized) pattern already exists, built-in or custom.")
    public Response create(CreateCellFormatRequest request) {
        support.requireCreate();
        if (request == null || request.pattern == null || request.pattern.isBlank()) {
            throw OlapApiException.badRequest("pattern is required");
        }
        CellFormat format;
        try {
            format = new CellFormat(request.pattern, request.label);
        } catch (IllegalArgumentException e) {
            throw OlapApiException.badRequest("Invalid pattern '" + request.pattern + "': " + e.getMessage());
        }
        String pattern = format.getRawPattern();
        for (CellFormat existing : ViewFormats.getInstance().getFormats()) {
            if (existing.getId() == null && pattern.equals(existing.getRawPattern())) {
                throw OlapApiException.conflict("Pattern '" + pattern + "' is a built-in format");
            }
        }
        for (CellFormat existing : customFormats()) {
            if (pattern.equals(existing.getRawPattern())) {
                throw OlapApiException.conflict("Pattern '" + pattern + "' already exists as cell format " + existing.getId());
            }
        }
        support.stamp(format);
        support.em().persist(format);
        support.em().flush();
        UndoRecorder.created(format);
        ViewFormats.getInstance().addCustomFormat(format);
        return Response.status(Response.Status.CREATED).entity(OlapDtoMapper.cellFormat(format, false)).build();
    }

    private List<CellFormat> customFormats() {
        return support.em().createQuery("from CellFormat f order by f.id", CellFormat.class).getResultList();
    }
}
