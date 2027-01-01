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

import java.time.Instant;
import com.proclos.colibriweb.system.Security;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.logging.log4j.Level;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.proclos.colibriweb.entity.admin.GlobalVariable;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ExecutionDetail;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.etl.ExecutionMessage;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.colibriweb.rest.Page;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.colibriweb.system.ExecutionLogInterceptor;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.StateManager;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.TypedQuery;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Executions of components: start, wait, stop, delete, list, log and details. Not {@code @Transactional} as a whole:
 * waiting for an execution must not hold a transaction; the database parts run in short transactions of their own.
 */
@Path("/api/etl/executions")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "ETL executions")
public class ExecutionResource {

    @Inject
    ExecutionAnalysis analysis;

    @Inject
    EtlRestSupport support;

    @Inject
    TaskController taskController;

    @GET
    @Operation(summary = "List executions", description = "Newest first. Filters: project, scope, name, status (names or codes, comma-separated), from and to (start, ISO instant), user; offset, limit (default 100).")
    public Page<EtlPayloads.Execution> list(@QueryParam("project") String project, @QueryParam("scope") String scope, @QueryParam("name") String name,
            @QueryParam("status") String status, @QueryParam("from") String from, @QueryParam("to") String to, @QueryParam("user") String user,
            @QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
        support.requirePermission(Security.VIEW);
        return QuarkusTransaction.requiringNew().call(() -> {
            StringBuilder where = new StringBuilder(" where 1 = 1");
            Map<String, Object> params = new HashMap<>();
            if (project != null) {
                support.project(project);
                where.append(" and e.project = :project");
                params.put("project", project);
            } else if (!support.hasPermission(Security.ADMIN)) { // as the execution list of the web interface
                where.append(" and e.project in :projects");
                params.put("projects", support.visibleProjectNames());
            }
            if (scope != null) {
                where.append(" and e.type = :scope");
                params.put("scope", Scope.of(scope).name());
            }
            if (name != null) {
                where.append(" and e.name = :name");
                params.put("name", name);
            }
            if (status != null && !status.isBlank()) {
                List<Codes> codes = new ArrayList<>();
                for (String s : status.split(",")) {
                    codes.add(code(s.trim()));
                }
                where.append(" and e.status in :codes");
                params.put("codes", codes);
            }
            if (from != null) {
                where.append(" and e.startDate >= :from");
                params.put("from", instant(from, "from"));
            }
            if (to != null) {
                where.append(" and e.startDate <= :to");
                params.put("to", instant(to, "to"));
            }
            if (user != null) {
                where.append(" and e.creator.username = :user");
                params.put("user", user);
            }
            int first = Page.offset(offset);
            int max = Page.limit(limit);
            TypedQuery<Long> count = support.em().createQuery("select count(e) from ExecutionInfo e" + where, Long.class);
            TypedQuery<ExecutionInfo> query = support.em().createQuery("from ExecutionInfo e" + where + " order by e.startDate desc, e.id desc", ExecutionInfo.class);
            params.forEach((k, v) -> {
                count.setParameter(k, v);
                query.setParameter(k, v);
            });
            Page<EtlPayloads.Execution> page = new Page<>();
            page.total = count.getSingleResult();
            page.offset = first;
            page.limit = max;
            page.items = query.setFirstResult(first).setMaxResults(max).getResultList().stream().map(Executions::dto).toList();
            return page;
        });
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create (and start) an execution", description = "The component by locator, or by project, scope and name; variables; start (default true); wait (default false) with timeout in seconds. 201 with the execution, 202 when waiting ended before the execution.")
    public Response create(EtlPayloads.NewExecution body) throws Exception {
        support.requirePermission(Security.MANAGE);
        if (body == null) {
            throw EtlApiException.badRequest("the component is required");
        }
        String project = body.project;
        String scope = body.scope;
        String name = body.name;
        if (body.locator != null && !body.locator.isBlank()) {
            Locator locator = Locator.parse(body.locator);
            if (locator.getPath().size() != 3) {
                throw EtlApiException.badRequest("locator must be project.scope.name: " + body.locator);
            }
            project = locator.getRootName();
            scope = locator.getManager();
            name = locator.getName();
        }
        if (project == null || scope == null || name == null) {
            throw EtlApiException.badRequest("locator, or project, scope and name are required");
        }
        Scope s = Scope.of(scope);
        String p = project;
        String n = name;
        boolean start = body.start == null || body.start;
        Long[] created = QuarkusTransaction.requiringNew().call(() -> {
            Project prj = support.project(p);
            Component component = support.component(prj, s, n);
            // the global variables as for the UI and the scheduler (_#name); the request's variables override them
            Properties variables = VariableModule.getVariableAsProperties(
                    support.em().createQuery("from GlobalVariable", GlobalVariable.class).getResultList());
            variables.putAll(Executions.properties(body.variables));
            Execution execution = Executor.getInstance().createExecution(EtlRestSupport.locator(p, s, n), variables, null, support.userName());
            Executor.getInstance().addExecution(execution);
            // set at once, not only when it starts: an execution that is never started is deleted with its component then
            support.em().createQuery("update ExecutionInfo set component = :component, creator = :creator where id = :id").setParameter("component", component)
                    .setParameter("creator", support.managedUser()).setParameter("id", execution.getKey()).executeUpdate();
            return new Long[] { component.getId(), execution.getKey() };
        });
        Long id = created[1];
        if (start) {
            // only after the commit: the job thread reads the new execution's row (JobRunner.preProcessExecution)
            QuarkusTransaction.requiringNew().run(() -> taskController.invokeExecution(created[0], id, true, support.currentUser()));
        }
        ExecutionState state = start && Boolean.TRUE.equals(body.wait) ? Executions.waitFor(id, body.timeout) : Executor.getInstance().getExecutionState(id, false);
        Response.Status code = start && Boolean.TRUE.equals(body.wait) && !Executions.finished(state) ? Response.Status.ACCEPTED : Response.Status.CREATED;
        return Response.status(code).entity(dto(id)).build();
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get an execution", description = "With wait=true, waits until it has ended or timeout seconds (default 60) have passed; 202 if it has not ended.")
    public Response get(@PathParam("id") Long id, @QueryParam("wait") boolean wait, @QueryParam("timeout") Integer timeout) throws Exception {
        support.requirePermission(Security.VIEW);
        ExecutionState state = state(id);
        if (wait && !Executions.finished(state)) {
            state = Executions.waitFor(id, timeout);
            if (!Executions.finished(state)) {
                return Response.status(Response.Status.ACCEPTED).entity(dto(id)).build();
            }
        }
        return Response.ok(dto(id)).build();
    }

    @POST
    @Path("/{id}/run")
    @Operation(summary = "Start a created execution")
    public EtlPayloads.Execution run(@PathParam("id") Long id) throws Exception {
        support.requirePermission(Security.MANAGE);
        ExecutionState state = state(id);
        if (state.getStartDate() != null && Executions.finished(state)) {
            throw EtlApiException.conflict("Execution " + id + " has ended already; create a new one");
        }
        QuarkusTransaction.requiringNew().run(() -> {
            Project project = support.project(state.getProject());
            Component component = support.component(project, Scope.of(scopeName(state)), state.getName());
            taskController.invokeExecution(component.getId(), id, true, support.currentUser());
        });
        return dto(id);
    }

    @POST
    @Path("/{id}/stop")
    @Operation(summary = "Stop an execution")
    public EtlPayloads.Execution stop(@PathParam("id") Long id) throws Exception {
        support.requirePermission(Security.EDIT);
        ExecutionState state = state(id);
        if (!Executions.finished(state)) {
            Executor.getInstance().stop(id);
        }
        return dto(id);
    }

    @POST
    @Path("/stop")
    @Operation(summary = "Stop executions", description = "Every execution of the caller that has not ended; all=true: also those of other users (scheduled jobs, for example), of the projects the caller may see. The stopped ones are returned.")
    public List<EtlPayloads.Execution> stopAll(@QueryParam("all") boolean all) throws Exception {
        support.requirePermission(all ? Security.ADMIN : Security.EDIT); // other users' executions: the admin's
        List<EtlPayloads.Execution> stopped = new ArrayList<>();
        String user = support.userName();
        for (ExecutionState state : Executor.getInstance().getUnfinishedExecutions()) {
            if (state == null || state.getProject() == null || (!all && !user.equals(state.getUserName())) || !readable(state.getProject())) {
                continue;
            }
            Executor.getInstance().stop(state.getId());
            stopped.add(dto(state.getId()));
        }
        return stopped;
    }

    @DELETE
    @Path("/{id}")
    @Operation(summary = "Delete an execution", description = "Stops it if it runs, then deletes it with its log and details.")
    public Response delete(@PathParam("id") Long id) throws Exception {
        support.requirePermission(Security.ADMIN);
        deletable(id);
        remove(List.of(id));
        return Response.noContent().build();
    }

    @DELETE
    @Operation(summary = "Delete executions", description = "ids: comma-separated; each as DELETE /{id}.")
    public Response deleteAll(@QueryParam("ids") String ids) throws Exception {
        support.requirePermission(Security.ADMIN);
        if (ids == null || ids.isBlank()) {
            throw EtlApiException.badRequest("ids is required");
        }
        List<Long> list = new ArrayList<>();
        for (String s : ids.split(",")) {
            try {
                list.add(Long.valueOf(s.trim()));
            } catch (NumberFormatException e) {
                throw EtlApiException.badRequest("ids: not a number: " + s);
            }
        }
        for (Long id : list) {
            deletable(id);
        }
        remove(list);
        return Response.noContent().build();
    }

    @GET
    @Path("/{id}/log")
    @Operation(summary = "The log as records", description = "level (messages of this level and above, e.g. INFO), since (epoch ms), after (message id, for tailing), component (part of the step's locator), text (part of the message), both ignoring case, offset, limit (default 1000).")
    public Page<EtlPayloads.LogEntry> log(@PathParam("id") Long id, @QueryParam("level") String level, @QueryParam("since") Long since,
            @QueryParam("after") Long after, @QueryParam("component") String component, @QueryParam("text") String text, @QueryParam("offset") Integer offset,
            @QueryParam("limit") Integer limit) throws Exception {
        support.requirePermission(Security.VIEW);
        state(id);
        ExecutionLogInterceptor.flush(); // the records still waiting in the batch queue
        return QuarkusTransaction.requiringNew().call(() -> {
            StringBuilder where = new StringBuilder(" where m.executionInfo.id = :id");
            Map<String, Object> params = new HashMap<>();
            params.put("id", id);
            if (level != null && !level.isBlank()) {
                where.append(" and m.intType <= :level");
                params.put("level", Level.toLevel(level).intLevel());
            }
            if (since != null) {
                where.append(" and m.timestamp >= :since");
                params.put("since", since);
            }
            if (after != null) {
                where.append(" and m.id > :after");
                params.put("after", after);
            }
            if (component != null && !component.isBlank()) {
                where.append(" and locate(:component, lower(m.locator)) > 0");
                params.put("component", component.trim().toLowerCase());
            }
            if (text != null && !text.isBlank()) {
                where.append(" and locate(:text, lower(m.message)) > 0");
                params.put("text", text.trim().toLowerCase());
            }
            int first = Page.offset(offset);
            int max = Page.limit(limit, 1000, 10000);
            TypedQuery<Long> count = support.em().createQuery("select count(m) from ExecutionMessage m" + where, Long.class);
            TypedQuery<ExecutionMessage> query = support.em().createQuery("from ExecutionMessage m" + where + " order by m.id", ExecutionMessage.class);
            params.forEach((k, v) -> {
                count.setParameter(k, v);
                query.setParameter(k, v);
            });
            Page<EtlPayloads.LogEntry> page = new Page<>();
            page.total = count.getSingleResult();
            page.offset = first;
            page.limit = max;
            page.items = query.setFirstResult(first).setMaxResults(max).getResultList().stream().map(m -> {
                EtlPayloads.LogEntry e = new EtlPayloads.LogEntry();
                e.id = m.getId();
                e.time = m.getTimestamp() != null ? Instant.ofEpochMilli(m.getTimestamp()) : null;
                e.level = m.getType();
                e.locator = m.getLocator();
                e.message = m.getRawMessage();
                return e;
            }).toList();
            return page;
        });
    }

    @GET
    @Path("/{id}/log")
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(summary = "The log as text", description = "With Accept: text/plain, one formatted line per message: level (and above) and since (epoch ms) as for the records.")
    public String logText(@PathParam("id") Long id, @QueryParam("level") String level, @QueryParam("since") Long since) throws Exception {
        support.requirePermission(Security.VIEW);
        ExecutionState state = state(id);
        return StateManager.getInstance().getMessagesText(state, level == null || level.isBlank() ? null : level, since, 0, 0);
    }

    @GET
    @Path("/{id}/details")
    @Operation(summary = "The details", description = "What each component did: rows read and written, calls, runtime.")
    public List<EtlPayloads.ExecutionDetail> details(@PathParam("id") Long id) throws Exception {
        support.requirePermission(Security.VIEW);
        state(id);
        return QuarkusTransaction.requiringNew().call(() -> support.em()
                .createQuery("from ExecutionDetail d where d.executionInfo.id = :id order by d.id", ExecutionDetail.class).setParameter("id", id).getResultList()
                .stream().map(d -> {
                    EtlPayloads.ExecutionDetail dto = new EtlPayloads.ExecutionDetail();
                    dto.locator = d.getLocator();
                    dto.scope = d.getScope() != null ? d.getScope().toString() : null;
                    dto.type = d.getType();
                    dto.runtime = d.getRuntime() != null ? d.getRuntime() / 1000.0 : null; // stored in microseconds
                    dto.inputRows = d.getProcessedInputRows();
                    dto.outputRows = d.getProcessedOutputRows();
                    dto.inputCalls = d.getInputCalls();
                    dto.outputCalls = d.getOutputCalls();
                    return dto;
                }).toList());
    }

    /**
     * The execution as JSON, read in a transaction of its own: an execution that has left the executor's memory is the
     * stored {@code ExecutionInfo}, whose user is a lazy relation.
     */
    private EtlPayloads.Execution dto(Long id) {
        return QuarkusTransaction.requiringNew().call(() -> Executions.dto(Executor.getInstance().getExecutionState(id, false)));
    }

    /** The execution's state, with the access check on its project; 404 if there is none. */
    private ExecutionState state(Long id) throws Exception {
        ExecutionState state;
        try {
            state = Executor.getInstance().getExecutionState(id, false);
        } catch (Exception e) {
            state = null;
        }
        if (state == null) {
            throw EtlApiException.notFound("Execution", id);
        }
        if (state.getProject() != null) {
            String project = state.getProject();
            QuarkusTransaction.requiringNew().run(() -> support.project(project));
        }
        return state;
    }

    /**
     * as {@link #state(Long)}; an execution whose project is gone may be deleted by the user who started it, or by anyone
     * if it has no creator (one created before 2026-10-16 and never started)
     */
    private void deletable(Long id) throws Exception {
        String user = support.userName();
        boolean ownOrphan = QuarkusTransaction.requiringNew().call(() -> support.em()
                .createQuery("select count(e) from ExecutionInfo e left join e.creator c where e.id = :id and (c is null or c.username = :user)"
                        + " and not exists (select p from Project p where p.name = e.project)", Long.class)
                .setParameter("id", id).setParameter("user", user).getSingleResult() > 0);
        if (!ownOrphan) {
            state(id);
        }
    }

    private boolean readable(String project) {
        try {
            QuarkusTransaction.requiringNew().run(() -> support.project(project));
            return true;
        } catch (EtlApiException e) {
            return false;
        }
    }

    private void remove(List<Long> ids) throws Exception {
        for (Long id : ids) {
            try {
                Executor.getInstance().removeExecution(id, false); // stops it, if it is running or queued
            } catch (Exception ignored) {
                // ended long ago: only its stored state is left
            }
        }
        ExecutionLogInterceptor.flush(); // records still waiting in the batch queue would be stored after the delete
        QuarkusTransaction.requiringNew().run(() -> {
            support.em().createQuery("delete from ExecutionMessage where executionInfo.id in :ids").setParameter("ids", ids).executeUpdate();
            support.em().createQuery("delete from ExecutionDetail where executionInfo.id in :ids").setParameter("ids", ids).executeUpdate();
            support.em().createQuery("delete from ExecutionInfo e where e.id in :ids").setParameter("ids", ids).executeUpdate();
        });
    }

    /** The scope of a state's type ("jobs", or "job" in some states). */
    private static String scopeName(ExecutionState state) {
        String type = state.getType();
        return type != null && !type.endsWith("s") ? type + "s" : type;
    }

    private static Codes code(String s) {
        for (Codes c : Codes.values()) {
            if (c.name().equalsIgnoreCase(s) || s.equalsIgnoreCase(ResultCodes.getString(c)) || s.equals(ResultCodes.getNumeric(c))) {
                return c;
            }
        }
        throw EtlApiException.badRequest("Unknown status " + s + " (see /api/etl/execution-statuses)");
    }

    private static Instant instant(String value, String field) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return Instant.ofEpochMilli(Long.parseLong(value));
            } catch (NumberFormatException e2) {
                throw EtlApiException.badRequest(field + ": an ISO instant or epoch milliseconds expected: " + value);
            }
        }
    }

    @GET
    @Path("/{id}/progress")
    @Operation(summary = "Follow an execution", description = "Waits up to wait seconds (default 0, at most 300), less when it ends or a new error comes; then the step running now, the "
            + "loads done, the warnings and errors after the message id after (give the last answer's after), and the usual runtime (median of the last 5 runs without errors).")
    public EtlPayloads.ExecutionProgress progress(@PathParam("id") Long id, @QueryParam("wait") Integer wait, @QueryParam("after") Long after) throws Exception {
        support.requirePermission(Security.VIEW);
        return analysis.progress(id, wait == null ? 0 : wait, after);
    }

    @GET
    @Path("/{id}/analysis")
    @Operation(summary = "Analyse an execution's log", description = "Its messages of level and above (default WARN) grouped by pattern (names, numbers and ids replaced), with counts and examples, compared "
            + "with the last run without errors (compare=false: not). component and text narrow the messages.")
    public EtlPayloads.LogAnalysisResult analysis(@PathParam("id") Long id, @QueryParam("level") String level, @QueryParam("component") String component,
            @QueryParam("text") String text, @QueryParam("compare") Boolean compare) throws Exception {
        support.requirePermission(Security.VIEW);
        return analysis.analyze(id, level, component, text, !Boolean.FALSE.equals(compare));
    }
}
