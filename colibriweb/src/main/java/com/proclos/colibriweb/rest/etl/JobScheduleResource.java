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

import java.util.Date;
import com.proclos.colibriweb.system.Security;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.quartz.CronExpression;

import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.EntityUtil;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * When a job runs by itself. The schedule is not part of the job's XML but of the job (interval, manual, service);
 * changing it takes effect on this server at once as in the job editor ({@code TaskController.applySchedule}), unless
 * scheduled jobs are switched off ({@code colibri.etl.cron.enabled=false}). Shares its class path with the
 * other resources below a project.
 */
@Transactional
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL schedules")
public class JobScheduleResource {

    @Inject
    EtlRestSupport support;

    @Inject
    TaskController taskController;

    @GET
    @Path("/jobs/{name}/schedule")
    @Operation(summary = "A job's schedule")
    public EtlPayloads.JobSchedule get(@PathParam("project") String projectName, @PathParam("name") String name) {
        support.requirePermission(Security.VIEW);
        return dto(job(projectName, name));
    }

    @PUT
    @Path("/jobs/{name}/schedule")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Set a job's schedule", description = "scheduleId, or cron (an interval created when missing, with label), manual and service; fields left out keep their value, except that a new interval without manual makes the job scheduled. manual=true: never started automatically. Takes effect at once (a service not manual is started unless it runs already), unless scheduled jobs are switched off on this installation (colibri.etl.cron.enabled=false). Clears an import's pending clearance.")
    public EtlPayloads.JobSchedule put(@PathParam("project") String projectName, @PathParam("name") String name, EtlPayloads.JobSchedule body) {
        support.requirePermission(Security.MANAGE);
        Job job = job(projectName, name);
        UndoRecorder.touch(job);
        if (body == null || (body.scheduleId == null && (body.cron == null || body.cron.isBlank()) && body.manual == null && body.service == null)) {
            throw EtlApiException.badRequest("scheduleId, cron, manual or service is required");
        }
        FetchInterval interval = job.getInterval();
        if (body.scheduleId != null) {
            interval = support.em().find(FetchInterval.class, body.scheduleId);
            if (interval == null) {
                throw EtlApiException.notFound("Job interval", body.scheduleId);
            }
        } else if (body.cron != null && !body.cron.isBlank()) {
            interval = interval(body.cron.trim(), body.label);
        }
        boolean intervalChanged = !EntityUtil.equalsEntity(interval, job.getInterval());
        boolean manual = body.manual != null ? body.manual : intervalChanged ? interval == null : !Boolean.FALSE.equals(job.getIsManual());
        boolean service = body.service != null ? body.service : Boolean.TRUE.equals(job.getIsService());
        boolean changed = intervalChanged || manual != !Boolean.FALSE.equals(job.getIsManual()) || service != Boolean.TRUE.equals(job.getIsService());
        job.setInterval(interval);
        job.setIsManual(manual);
        job.setIsService(service);
        job.setPendingClearance(null);
        support.stamp(job);
        support.em().flush();
        taskController.applySchedule(job, changed, support.em().find(ColibriUser.class, support.currentUser().getId()));
        return dto(job);
    }

    /** The interval of a cron, created (with the label, or the cron as label) when there is none yet. */
    private FetchInterval interval(String cron, String label) {
        List<FetchInterval> found = support.em().createQuery("from FetchInterval where name = :name", FetchInterval.class).setParameter("name", cron)
                .getResultList();
        if (!found.isEmpty()) {
            return found.get(0);
        }
        if (!isValidCron(cron)) {
            throw EtlApiException.badRequest("Not a valid cron expression (Quartz, with seconds): " + cron);
        }
        FetchInterval interval = new FetchInterval();
        interval.setName(cron);
        interval.setLabel(label != null && !label.isBlank() ? label.trim() : cron);
        support.em().persist(interval);
        return interval;
    }

    private static boolean isValidCron(String cron) {
        try {
            return new CronExpression(cron).getNextValidTimeAfter(new Date()) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private Job job(String projectName, String name) {
        Project project = support.project(projectName);
        return (Job) support.component(project, Scope.jobs, name);
    }

    private EtlPayloads.JobSchedule dto(Job job) {
        EtlPayloads.JobSchedule dto = new EtlPayloads.JobSchedule();
        dto.scheduleId = job.getInterval() != null ? job.getInterval().getId() : null;
        dto.cron = job.getInterval() != null ? job.getInterval().getName() : null;
        dto.manual = job.getIsManual();
        dto.service = job.getIsService();
        dto.scheduled = Boolean.TRUE.equals(job.getIsService()) ? taskController.isServiceUnderWay(job) : taskController.getFuture(job.getId()) != null;
        dto.pendingClearance = job.isPendingClearance() ? Boolean.TRUE : null;
        return dto;
    }
}
