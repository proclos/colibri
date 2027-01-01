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

package com.proclos.colibriweb.system;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.quartz.CronExpression;

import com.proclos.colibriweb.ITaskHolder;
import com.proclos.colibriweb.entity.admin.GlobalVariable;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentOutput;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.util.MailUtil;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.Tuple;

import io.quarkus.arc.Unremovable;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Unremovable
@ApplicationScoped
@Named("jobRunner")
public class JobRunner {

	private static final Logger log = LogManager.getLogger(JobRunner.class);

    @Inject
    private EntityManager manager;

    @Inject
    private ScheduledExecutorService executorService;

    /** Services waiting for their rerun (by component id): between two runs a service is not active but still under way. */
    private final Map<Long, Boolean> serviceReruns = new ConcurrentHashMap<>();

    /** Whether the service with this component id waits for its next run. */
    public boolean hasServiceRerun(Long componentId) {
        return serviceReruns.containsKey(componentId);
    }

    /**
     * How long the state of a run that is not persisted (a preview, a test run) is kept after it finished. Its log lines are the
     * {@code executionmessage} rows of that state, and the UI reads them by polling every 1-2 seconds: removing the state the moment the run
     * completed (which deletes those rows) left a fast run with no log at all and cut the last lines off a longer one, and messages still
     * being exported after the removal are dropped by {@link ExecutionLogRecordExporter}. The state is removed after this delay instead.
     */
    static final long TRANSIENT_STATE_RETENTION_SECONDS = 120;

    /** Removes {@code info} (and with it its log messages) once {@link #TRANSIENT_STATE_RETENTION_SECONDS} have passed. */
    void scheduleTransientStateRemoval(ExecutionInfo info) {
        executorService.schedule(() -> {
            try {
                StateManager.getInstance().remove(info);
            } catch (Exception e) {
                Log.warn("Failed to remove temporary execution state " + info.getId() + ": " + e.getMessage());
            }
        }, TRANSIENT_STATE_RETENTION_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * The next time a cron expression fires after {@code after}, in the JVM's time zone, so across a daylight saving change
     * too (a fixed rate of 24 hours runs an hour early or late after one). Null if the expression is invalid or never fires.
     */
    public Date getNextRunTime(String interval, Date after) {
        try {
            return new CronExpression(interval).getNextValidTimeAfter(after);
        } catch (Exception e) {
            Log.error("Invalid schedule '" + interval + "': " + e.getMessage());
            return null;
        }
    }

    public Tuple<Long, Long> getDurationFromInterval(String interval) {
        try {
            CronExpression expression = new CronExpression(interval);
            Date now = new Date();
            Date nextValidTime = expression.getNextValidTimeAfter(now);
            Long rate = expression.getNextValidTimeAfter(nextValidTime).getTime() - nextValidTime.getTime(); // calculate fire rate
            Long duration = nextValidTime.getTime() - now.getTime(); // calculate duration from cron string for first run
            Log.info("Scheduling task in " + duration / (1000 * 60) + " minutes repeating " + rate / (1000 * 60) + " minutes.");
            return new Tuple<>(duration, rate);
        } catch (Exception e) {
            Log.error(e.getMessage());
        }
        return null;
    }

    @Transactional
    protected Component preProcessExecution(JobDescriptor descriptor, ExecutionInfo info, Execution execution) throws RuntimeException {
        Component component = null;
        try {
            component = manager.find(Component.class, descriptor.getComponentId());
            component.initialize(2);
            ExecutionInfo peristentInfo = manager.find(ExecutionInfo.class, info.getId());
            if (descriptor.getUser() != null) {
                descriptor.setUser(manager.find(ColibriUser.class, descriptor.getUser().getId()));
            }
            if (component instanceof ITaskHolder taskHolder) {
                if (Boolean.TRUE.equals(taskHolder.getIsService())) {
                    descriptor.setType(JobDescriptor.SERVICE);
                    execution.getExternalProperties().setProperty(NamingUtil.internal("syncMode"), JobDescriptor.SERVICE);
                }
            }
            peristentInfo.setComponent(component);
            peristentInfo.setModificationDate(Instant.now());
            peristentInfo.setCreator(descriptor.getUser());
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            if (component != null) {
                manager.detach(component);
            }
        }
        return component;
    }

    /**
     * What follows a run: its bookkeeping, its cleanup and the mail about errors. The cleanup drops every store of the run, which takes
     * minutes for a job with tens of thousands of them, so it runs after the bookkeeping's transaction: inside it, the transaction timed out,
     * the bookkeeping was rolled back and no mail was sent. A failed cleanup doesn't stop the mail; the mail needs the component, which
     * only a bookkeeping that succeeded returns.
     */
    void finishExecution(JobDescriptor descriptor, ExecutionInfo info) {
        Component component = null;
        try {
            component = postProcessExecution(descriptor, info);
        } catch (RuntimeException e) {
            log.error("Execution " + info.getId() + " not post-processed: " + Errors.describe(e), e);
        }
        try {
            info.doCleanUp(); // cleanup transient state object
        } catch (RuntimeException e) {
            log.error("Execution " + info.getId() + " not cleaned up: " + Errors.describe(e), e);
        }
        mailOnError(descriptor, info, component);
    }

    @Transactional
    protected Component postProcessExecution(JobDescriptor descriptor, ExecutionInfo info) throws RuntimeException {
        Component component = null;
        try {
            component = manager.find(Component.class, descriptor.getComponentId());
            component.getContactOnError(); // preload contact on error to avoid lazy loading exception
            if (!descriptor.isPersistent()) {// remove temporary state -- but not right away, see TRANSIENT_STATE_RETENTION_SECONDS
                scheduleTransientStateRemoval(info);
            }
            // persist output description if present and not a treeformat (name)
            if (info.getMetadata() != null && StringUtils.isAllBlank(info.getMetadata().getName())) {
                updateOutputDescription(info, component, manager, info.getMetadata());
            }
            // update / connect stores written in this state
            for (IStore store : info.getStoresToClose()) {
                if (store.hasDefinition() && !store.getDefinition().isTransientStore()) {
                    StoreInfo storeInfo = (StoreInfo) store;
                    if (storeInfo.getId() == null) {
                        manager.persist(storeInfo);
                    } else { // load persisted version from manager
                        storeInfo = manager.find(StoreInfo.class, storeInfo.getId());
                    }
                    if (storeInfo.getCreator() == null) {
                        storeInfo.setCreator(descriptor.getUser());
                    }
                    if (storeInfo.getProject() == null) {
                        storeInfo.setProject(component.getProject());
                    }
                    storeInfo.setModificationDate(Instant.now());
                }
            }
            if (!ResultCodes.isStopped(info.getStatus()) && component instanceof ITaskHolder) {
                ITaskHolder t = (ITaskHolder) component;
                if (Boolean.TRUE.equals(t.getIsService()) && t.getInterval() != null) {
                    // reschedule service
                    Tuple<Long, Long> tuple = getDurationFromInterval(t.getInterval().getName());
                    descriptor.setExecutionId(null); // force new Execution to be run
                    Long id = component.getId();
                    serviceReruns.put(id, Boolean.TRUE);
                    executorService.schedule(() -> {
                        serviceReruns.remove(id);
                        run(descriptor);
                    }, tuple.getSecond(), TimeUnit.MILLISECONDS);
                }
            }
        } catch (Exception e) {
        	log.warn("Execution not post-processed: " + Errors.describe(e), e);
        } finally {
            if (component != null) {
                manager.detach(component);
            }
        }
        return component;
    }

    @Transactional
    protected void updateOutputDescription(ExecutionState state, Component component, EntityManager manager, Row outputDescription) {
        if (component != null && outputDescription != null) {
            List<ComponentOutput> outputList = component.createOutputDescriptionFromRow(outputDescription);
            // check persistence
            if (!component.isNew()) {
                manager.createQuery("delete from ComponentOutput where component.id=:id").setParameter("id", component.getId()).executeUpdate();
            }
            for (ComponentOutput co : outputList) {
                manager.persist(co);
            }
        }
    }

    protected void mailOnError(JobDescriptor descriptor, ExecutionState state, Component component) {
        try {
            if (descriptor.isMailOnError() && state != null && component != null) {
                if ((state != null && (ResultCodes.Codes.statusErrors.equals(state.getStatus()) || ResultCodes.Codes.statusFailed.equals(state.getStatus())
                        || ResultCodes.Codes.statusInvalid.equals(state.getStatus())))) {
                    try {
                        if (component instanceof ITaskHolder) {
                            String to = component.getContactOnError();
                            if (to != null && !to.isEmpty()) {
                                MailUtil mailUtil = new MailUtil();
                                mailUtil.addRecipient(to);
                                mailUtil.setSubject("Failed to execute " + descriptor.getType() + " " + descriptor.getJobName());
                                mailUtil.setMessage(state.getFirstErrorMessage() != null ? state.getFirstErrorMessage() : "NPE");
                                mailUtil.send();
                            }
                        }
                    } catch (Exception e1) {
                        Log.error("Sending mail (task error) failed:", e1);
                    }
                }
            }
        } catch (Exception e) {
            Log.error("Sending mail failed:", e);
        }
    }

    private void runForUser(JobDescriptor descriptor) {
        ExecutionInfo info = null;
        try {
            com.proclos.etl.core.execution.Execution etlExecution = Executor.getInstance().getExecution(descriptor.getExecutionId());
            if (etlExecution != null) {
                info = (ExecutionInfo) etlExecution.getExecutionState();
                descriptor.setJobName(info.getProject() + "." + info.getType() + "." + info.getName());
                info.setCreator(descriptor.getUser());
                if (descriptor.isPersistent()) {
                    preProcessExecution(descriptor, info, etlExecution);
                } else {
                    info.setCreator(descriptor.getUser());
                }
                // run execution
                Executor.getInstance().runExecution(descriptor.getExecutionId());
                info = (ExecutionInfo) Executor.getInstance().getExecutionState(descriptor.getExecutionId(), true);
                finishExecution(descriptor, info);
            }
        } catch (Exception e) {
            Log.error("Execution " + descriptor.getComponentId() + " failed with exception:", e);
        } catch (Error e) {
            Log.error("Execution " + descriptor.getComponentId() + " failed with exception:", e);
        } finally {
        }
    }

    @Transactional
    protected Properties getGlobalVariables(JobDescriptor descriptor) {
        List<GlobalVariable> variables = new ArrayList<>();
        Component component = manager.find(Component.class, descriptor.getComponentId());
        component.initialize(2);
        descriptor.setUser(manager.find(ColibriUser.class, descriptor.getUser().getId()));
        Hibernate.initialize(descriptor.getUser());
        for (Object o : manager.createQuery("from GlobalVariable").getResultList()) {
            variables.add((GlobalVariable) o);
        }
        return VariableModule.getVariableAsProperties(variables);
    }

    private void runScheduled(JobDescriptor descriptor) {
        Long startTime = System.currentTimeMillis();
        descriptor.setLastStart(new Date());
        Locator locator = Locator.parse(descriptor.getJobName());
        try {
            com.proclos.etl.core.execution.Execution etlExecution = null;

            etlExecution = Executor.getInstance().createExecution(locator, getGlobalVariables(descriptor), null, descriptor.getUser().getUsername());
            descriptor.setExecutionId(etlExecution.getKey());
            if (etlExecution != null) {
                Executor.getInstance().addExecution(etlExecution);
                ExecutionInfo info = (ExecutionInfo) etlExecution.getExecutionState();
                info.setCreator(descriptor.getUser());
                info.setMetadata(null); // do not update any metadata on scheduled jobs
                Long executionId = etlExecution.getKey();
                preProcessExecution(descriptor, info, etlExecution);
                Executor.getInstance().runExecution(executionId);
                Executor.getInstance().getExecutionState(executionId, true);
                finishExecution(descriptor, info);
            }
        } catch (Exception e) {
            Log.error("Execution " + descriptor.getComponentId() + " failed with exception:", e);
        } catch (Error e) {
            Log.error("Execution " + descriptor.getComponentId() + " failed with exception:", e);
        } finally {
            descriptor.setRuntime(descriptor.getRuntime() + (System.currentTimeMillis() - startTime));
            descriptor.setLastEnd(new Date());
            descriptor.setExecutionId(null); // reset execution id for next run
        }
    }

    public void run(JobDescriptor descriptor) {
        try {
            if (descriptor.getExecutionId() != null) {
                runForUser(descriptor);
            } else {
                runScheduled(descriptor);
            }
        } catch (Exception e) {
            Log.error("Unexepected error in timed execution: " + e.getMessage());
        } catch (Error e) {
            Log.error("Unexepected error in timed execution: " + e.getMessage());
        }
    }

}
