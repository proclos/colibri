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
import org.quartz.CronExpression;

import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** The job intervals ("Job Interval" in the project module): cron expressions that jobs are scheduled by. */
@Transactional
@Path("/api/etl/schedules")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL schedules")
public class ScheduleResource {

    @Inject
    EtlRestSupport support;

    @GET
    @Operation(summary = "List the job intervals", description = "With the jobs that use each.")
    public List<EtlPayloads.Schedule> list() {
        support.requirePermission(Security.VIEW);
        return support.em().createQuery("from FetchInterval order by name", FetchInterval.class).getResultList().stream().map(this::dto).toList();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get a job interval")
    public EtlPayloads.Schedule get(@PathParam("id") Long id) {
        support.requirePermission(Security.VIEW);
        return dto(find(id));
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a job interval", description = "cron required (Quartz syntax, with seconds) and unique.")
    public Response create(EtlPayloads.Schedule body) {
        support.requirePermission(Security.ADMIN);
        FetchInterval interval = new FetchInterval();
        apply(body, interval, null);
        support.stamp(interval);
        support.em().persist(interval);
        support.em().flush();
        return Response.status(Response.Status.CREATED).entity(dto(interval)).build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Update a job interval", description = "A changed cron applies to its jobs from their next scheduling (a restart or a save of the job).")
    public EtlPayloads.Schedule update(@PathParam("id") Long id, EtlPayloads.Schedule body) {
        support.requirePermission(Security.ADMIN);
        FetchInterval interval = find(id);
        apply(body, interval, id);
        support.stamp(interval);
        support.em().flush();
        return dto(interval);
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete a job interval", description = "Refused (409, naming them) while jobs use it.")
    public Response delete(@PathParam("id") Long id) {
        support.requirePermission(Security.ADMIN);
        FetchInterval interval = find(id);
        List<String> jobs = jobs(interval);
        if (!jobs.isEmpty()) {
            throw new EtlApiException(Response.Status.CONFLICT, "The interval is used by " + String.join(", ", jobs), jobs);
        }
        support.em().remove(interval);
        support.em().flush();
        return Response.noContent().build();
    }

    private FetchInterval find(Long id) {
        FetchInterval interval = support.em().find(FetchInterval.class, id);
        if (interval == null) {
            throw EtlApiException.notFound("Job interval", id);
        }
        return interval;
    }

    private void apply(EtlPayloads.Schedule body, FetchInterval interval, Long id) {
        if (body == null || body.cron == null || body.cron.isBlank()) {
            throw EtlApiException.badRequest("cron is required");
        }
        String cron = body.cron.trim();
        if (!CronExpression.isValidExpression(cron)) {
            throw EtlApiException.badRequest("Not a valid cron expression (Quartz syntax, with seconds, e.g. 0 0 3 * * ?): " + cron);
        }
        Long count = support.em().createQuery("select count(f) from FetchInterval f where f.name = :name and f.id <> :id", Long.class).setParameter("name", cron)
                .setParameter("id", id != null ? id : -1L).getSingleResult();
        if (count > 0) {
            throw EtlApiException.conflict("An interval " + cron + " exists already");
        }
        interval.setName(cron);
        interval.setLabel(body.label);
        interval.setDescription(body.description);
        if (body.active != null) {
            interval.setActive(body.active);
        }
    }

    private List<String> jobs(FetchInterval interval) {
        return support.em().createQuery("from Job j where j.interval.id = :id order by j.name", Job.class).setParameter("id", interval.getId()).getResultList()
                .stream().map(j -> j.getProject().getName() + ".jobs." + j.getName()).toList();
    }

    private EtlPayloads.Schedule dto(FetchInterval interval) {
        EtlPayloads.Schedule dto = new EtlPayloads.Schedule();
        dto.id = interval.getId();
        dto.cron = interval.getName();
        dto.label = interval.getLabel();
        dto.description = interval.getDescription();
        dto.active = interval.getActive();
        dto.jobs = jobs(interval);
        return dto;
    }
}
