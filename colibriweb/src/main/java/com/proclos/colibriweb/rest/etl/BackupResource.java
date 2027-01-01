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

import java.util.Map;
import com.proclos.colibriweb.system.Security;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.service.SyncUtil;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * The backup of users, roles and groups (they have no scope of their own; the role etladmin administers the system).
 * Used by {@code SyncJob} between installations.
 */
@Transactional
@Path("/api/etl/backups/users")
@Tag(name = "ETL backups")
public class BackupResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Produces({ "application/gzip", MediaType.APPLICATION_JSON })
    @Operation(summary = "Back up users", description = "All users, those of a group, or one user; gzip-compressed XML.")
    public Response backup(@QueryParam("group") String group, @QueryParam("user") String user) {
        support.requirePermission(Security.ADMIN);
        try {
            byte[] data = new SyncUtil(support.em(), support.currentUser()).getUserBackup(blank(group), blank(user));
            return Response.ok(data, "application/gzip").header("Content-Disposition", "attachment;filename=users.xml.gz").build();
        } catch (Exception e) {
            throw new EtlApiException(Response.Status.INTERNAL_SERVER_ERROR, "Backup failed: " + rootMessage(e));
        }
    }

    @PUT
    @Consumes({ "application/gzip", MediaType.APPLICATION_OCTET_STREAM })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Restore users", description = "From a user backup: users found by name are updated, the others created.")
    public Map<String, String> restore(byte[] data) {
        support.requirePermission(Security.ADMIN);
        if (data == null || data.length == 0) {
            throw EtlApiException.badRequest("the backup is required");
        }
        try {
            new SyncUtil(support.em(), support.currentUser()).restoreUserBackup(data);
        } catch (Exception e) {
            throw EtlApiException.conflict("Restore failed: " + rootMessage(e));
        }
        return Map.of("status", "restored");
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        return e.getMessage();
    }
}
