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

import java.util.List;
import com.proclos.colibriweb.system.Security;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.rest.ApiStatus;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.SystemStatus;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.persistence.DatastoreManager;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/api/etl/status")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL", description = "ETL REST API: projects, components, executions and their data. Role etladmin.")
public class EtlStatusResource {

    @Inject
    EtlRestSupport support;

    @Inject
    SystemStatus systemStatus;

    @GET
    @Operation(summary = "Liveness", description = "Public, for monitoring: the server answers, its version and the build (git commit) it runs.")
    public ApiStatus status() {
        return new ApiStatus().server();
    }

    @GET
    @Path("/details")
    @Transactional
    @Operation(summary = "Server state", description = "The caller and its roles, running executions, memory, settings and datastores; "
            + "what the System page of ETL → Admin shows (system, activeUsers) and the state of the start-up migrations.")
    public EtlPayloads.StatusDetails details() {
        support.requirePermission(Security.ADMIN);
        EtlPayloads.StatusDetails result = new EtlPayloads.StatusDetails();
        result.caller(support);
        result.runningExecutions = systemStatus.runningExecutions(); // as on the ETL admin's System page
        result.autosaving = Settings.getInstance().getAutoSave();
        result.validating = Settings.getInstance().isValidationEnabled();
        result.logLevel = Settings.getInstance().getLogLevel();
        result.scheduledJobs = Boolean.TRUE.equals(TaskController.instance().getCronEnabled());
        result.freeMemory = Runtime.getRuntime().freeMemory();
        result.totalMemory = Runtime.getRuntime().totalMemory();
        result.maxMemory = Runtime.getRuntime().maxMemory();
        result.processors = systemStatus.processors();
        result.datastores = List.of(DatastoreManager.getInstance().getKeys());
        SystemStatus.Snapshot s = systemStatus.snapshot();
        EtlPayloads.SystemInfo system = new EtlPayloads.SystemInfo();
        system.version = s.version();
        system.build = s.build();
        system.buildTime = s.buildTime();
        system.started = s.started();
        system.uptimeSeconds = s.uptime() == null ? null : s.uptime().toSeconds();
        system.javaVersion = s.javaVersion();
        system.processors = s.processors();
        system.heapUsed = s.heapUsed();
        system.heapMax = s.heapMax();
        system.processRss = s.processRss();
        system.threads = s.threads();
        system.cpuPercent = s.cpuPercent();
        system.runningExecutions = s.runningExecutions();
        system.queuedExecutions = s.queuedExecutions();
        system.cpuPoolActive = s.cpuPoolActive();
        system.cpuPoolSize = s.cpuPoolSize();
        system.olapEngine = s.olapConnector();
        system.olapDatabases = s.olapDatabases();
        system.olapLoaded = s.olapLoaded();
        system.olapLicence = s.olapLicence();
        system.olapDriversRejected = s.olapDriversRejected();
        result.system = system;
        result.activeUsers = systemStatus.activeUsers().stream().map(u -> {
            EtlPayloads.ActiveUser a = new EtlPayloads.ActiveUser();
            a.name = u.name();
            a.sessions = u.sessions();
            a.latestLogin = u.latestLogin();
            return a;
        }).toList();
        TaskController.MigrationState m = TaskController.instance().migrationState(support.em());
        result.migrations = new EtlPayloads.Migrations();
        result.migrations.listed = m.listed();
        result.migrations.applied = m.applied();
        result.migrations.pending = m.pending();
        result.migrations.notInBuild = m.notInBuild();
        return result;
    }
}
