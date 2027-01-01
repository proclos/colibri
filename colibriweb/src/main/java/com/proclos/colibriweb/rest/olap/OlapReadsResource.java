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
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.olap.OlapReadRegistry;
import com.proclos.colibriweb.system.Security;

import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * The OLAP reads of user requests ({@link OlapReadRegistry}), as the OLAP explorer shows them: those running now and those stopped
 * in the last hour by their time limit or a cancel; and the cancel of a running one. For scripts and for checks after a release.
 */
@Path("/api/olap/reads")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "OLAP reads")
public class OlapReadsResource {

    @Inject
    OlapRestSupport support;

    /** A running read: times as ISO-8601, durations in seconds ({@code limitSeconds} null = none). */
    public record RunningRead(long id, String user, String source, String project, String target, String cube, String started, long runningSeconds,
            Long limitSeconds) {
    }

    public record StoppedRead(long id, String user, String source, String project, String target, String cube, String stopped, long afterSeconds,
            boolean timedOut, String cancelledBy) {
    }

    public record Reads(List<RunningRead> running, List<StoppedRead> stopped) {
    }

    @GET
    @Operation(summary = "OLAP reads running now and stopped in the last hour", description = "Reads of KJUB views, dashboards, the portal and the "
            + "REST APIs; ETL reads are not listed. Stopped: by the time limit (colibri.olap.read.timeout, colibri.olap.api.read.timeout) or a cancel. "
            + "Admin permission: it names every user's reads.")
    public Reads list() {
        support.requirePermission(Security.ADMIN);
        List<RunningRead> running = OlapReadRegistry.getInstance().running().stream()
                .map(r -> new RunningRead(r.id(), r.user(), r.source().getLabel(), r.project(), r.target(), r.cube(), r.started().toString(),
                        r.running().toSeconds(), r.limit() != null ? r.limit().toSeconds() : null))
                .toList();
        List<StoppedRead> stopped = OlapReadRegistry.getInstance().stopped().stream()
                .map(s -> new StoppedRead(s.read().id(), s.read().user(), s.read().source().getLabel(), s.read().project(), s.read().target(),
                        s.read().cube(), s.stopped().toString(), s.elapsed().toSeconds(), s.timedOut(), s.cancelledBy()))
                .toList();
        return new Reads(running, stopped);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Cancel a running OLAP read", description = "Its user sees that an administrator cancelled it. 404 when no read with this id "
            + "is running (any more).")
    public Map<String, String> cancel(@PathParam("id") long id) {
        support.requirePermission(Security.ADMIN);
        if (!OlapReadRegistry.getInstance().cancel(id, OlapReadRegistry.BY_ADMINISTRATOR)) {
            throw OlapApiException.notFound("Running read", id);
        }
        return Map.of("status", "cancelled");
    }
}
