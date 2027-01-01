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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.Security;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/** A cube load's source compared with its cube ({@link CubeReconciliation}). Not {@code @Transactional}, as {@link DataResource}. */
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "ETL data")
public class ReconcileResource {

    private static final int DEFAULT_GROUPS = 1000;
    private static final int MAX_GROUPS = 10_000;

    @Inject
    EtlRestSupport support;

    @Inject
    CubeReconciliation reconciliation;

    @POST
    @Path("/loads/{name}/reconcile")
    @Operation(summary = "Compare a cube load's source with the cube", description = "After a Cube load has run: sums its source and the cube's base cells per "
            + "measure (the dimension of type MEASURE) and, with by, per element of one more dimension. agrees tells whether every group of the source "
            + "has the same sum in the cube; it is only certain when both reads are complete. Groups only in the cube come from other loads or older data and "
            + "don't count against it. Reads only; the answer comes when both reads are done (timeout is per read). variables need the manage permission. "
            + "409 if the cube doesn't exist or a side can't be read. The same comparison as the ETL MCP server's reconcile_cube.")
    public EtlPayloads.Reconciliation reconcile(@PathParam("project") String projectName, @PathParam("name") String name, EtlPayloads.ReconcileRequest body)
            throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.ReconcileRequest request = body != null ? body : new EtlPayloads.ReconcileRequest();
        if (request.variables != null && !request.variables.isEmpty()) {
            support.requirePermission(Security.MANAGE);
        }
        int limit = request.groups == null ? DEFAULT_GROUPS : request.groups;
        if (limit < 0 || limit > MAX_GROUPS) {
            throw EtlApiException.badRequest("groups must be from 0 to " + MAX_GROUPS);
        }
        CubeReconciliation.Result r = reconciliation.reconcile(projectName, name, request.by, request.variables, request.maxRows, request.timeout);
        CubeReconciliation.Comparison c = r.comparison();
        EtlPayloads.Reconciliation out = new EtlPayloads.Reconciliation();
        out.cube = r.cube();
        out.groupedBy = r.groupedBy();
        out.complete = r.sourceRead().complete() && r.cubeRead().complete();
        out.agrees = c.differing().isEmpty() && (!c.agreeing().isEmpty() || c.onlyInCube().isEmpty()); // an empty source doesn't agree with a filled cube
        out.source = side(r.sourceRead());
        out.source.total = c.sourceTotal();
        out.cells = side(r.cubeRead());
        out.cells.total = c.cubeTotal();
        out.differing = c.differing().size();
        out.agreeing = c.agreeing().size();
        out.onlyInCube = c.onlyInCube().size();
        out.onlyInCubeTotal = c.onlyInCubeTotal();
        out.groups = new ArrayList<>();
        for (List<CubeReconciliation.Group> groups : List.of(c.differing(), c.onlyInCube(), c.agreeing())) {
            groups.stream().limit(limit - out.groups.size()).forEach(g -> out.groups.add(group(g, r.groupedBy())));
        }
        out.truncated = out.groups.size() < out.differing + out.agreeing + out.onlyInCube;
        return out;
    }

    private static EtlPayloads.ReconciledRead side(CubeReconciliation.Read read) {
        EtlPayloads.ReconciledRead side = new EtlPayloads.ReconciledRead();
        side.rows = read.rows();
        side.complete = read.complete();
        side.stoppedBy = read.error();
        side.execution = read.execution();
        return side;
    }

    private static EtlPayloads.ReconciledGroup group(CubeReconciliation.Group g, List<String> dimensions) {
        EtlPayloads.ReconciledGroup group = new EtlPayloads.ReconciledGroup();
        Map<String, String> elements = new LinkedHashMap<>();
        for (int i = 0; i < dimensions.size(); i++) {
            elements.put(dimensions.get(i), g.key().get(i));
        }
        group.elements = elements;
        group.source = g.source();
        group.cube = g.cube();
        group.difference = g.difference();
        return group;
    }
}
