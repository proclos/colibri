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
import com.proclos.colibriweb.system.Security;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.etl.Project.ScheduleImport;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.service.SyncUtil;

import io.quarkus.logging.Log;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * The restore of a project file with several projects, such as the project module's export of a selection; one project
 * is restored by {@link ProjectResource} ({@code PUT /api/etl/projects/{project}/backup}). Not transactional itself:
 * each project is restored in a transaction of its own, so one that fails leaves the others restored.
 */
@Path("/api/etl/backups/projects")
@Tag(name = "ETL backups")
public class ProjectBackupResource {

    @Inject
    EtlRestSupport support;

    @PUT
    @Consumes({ "application/gzip", MediaType.APPLICATION_OCTET_STREAM })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Restore projects", description = "Every project of a project file (gzip-compressed XML, one project or the project module's export of several), "
            + "under its own name and in the file's order, as PUT /api/etl/projects/{project}/backup restores one; schedules likewise. "
            + "Restore the projects that others call through an external job first. Each project is restored on its own: "
            + "the answer lists each one's result, a failed one with its error, the others are restored nevertheless.")
    public EtlPayloads.ProjectRestore restore(@QueryParam("schedules") String schedules, byte[] data) {
        support.requirePermission(Security.ADMIN);
        if (data == null || data.length == 0) {
            throw EtlApiException.badRequest("the project file is required");
        }
        ScheduleImport mode = ScheduleImport.parse(schedules);
        if (mode == null) {
            throw EtlApiException.badRequest("schedules is guarded or file");
        }
        Map<String, byte[]> files;
        try {
            files = SyncUtil.splitProjectFile(data);
        } catch (Exception e) {
            throw EtlApiException.badRequest("Not a readable project file: " + rootMessage(e));
        }
        for (String name : files.keySet()) {
            if (name.contains(".")) {
                throw EtlApiException.badRequest("a project name without '.': " + name);
            }
        }
        // the user synced from the token once; each restore below reads it in its own transaction
        Long userId = QuarkusTransaction.requiringNew().call(() -> support.currentUser().getId());
        EtlPayloads.ProjectRestore result = new EtlPayloads.ProjectRestore();
        result.projects = new ArrayList<>();
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            result.projects.add(restoreOne(file.getKey(), file.getValue(), mode, userId));
        }
        result.failed = (int) result.projects.stream().filter(p -> "failed".equals(p.status)).count();
        return result;
    }

    private EtlPayloads.RestoredProject restoreOne(String name, byte[] data, ScheduleImport mode, Long userId) {
        EtlPayloads.RestoredProject restored = new EtlPayloads.RestoredProject();
        restored.name = name;
        try {
            QuarkusTransaction.requiringNew().run(() -> {
                boolean exists = support.em().createQuery("select count(p) from Project p where lower(p.name) = :name", Long.class)
                        .setParameter("name", name.toLowerCase()).getSingleResult() > 0;
                SyncUtil sync = new SyncUtil(support.em(), support.em().find(ColibriUser.class, userId));
                sync.restoreProjectBackup(name, data, mode);
                restored.status = exists ? "replaced" : "created";
                restored.accessChanges = nonEmpty(sync.getLastAccessChanges());
                restored.pendingClearances = nonEmpty(sync.getLastPendingClearances());
            });
        } catch (Exception e) {
            Log.error("Restore of project " + name + " failed", e);
            restored.status = "failed";
            restored.error = rootMessage(e);
            restored.accessChanges = null;
            restored.pendingClearances = null;
        }
        return restored;
    }

    private static List<String> nonEmpty(List<String> list) {
        return list == null || list.isEmpty() ? null : list;
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        return e.getMessage();
    }
}
