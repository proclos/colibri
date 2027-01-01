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

package com.proclos.etl.core.execution;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.util.NamingUtil;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

public class ExecutionController {

	public enum SyncModes {
		DIRECT, PARALLEL, SINGLE, SERVICE
	}

	private ExecutorService single;
	private ExecutorService parallel;
	private ExecutorService service;
	private Tracer tracer;

	private Map<Long, Future<ExecutionState>> lookup = new ConcurrentHashMap<Long, Future<ExecutionState>>();
	private static final Logger log = LogManager.getLogger(ExecutionController.class);

	public ExecutionController(ExecutorService cpu, ExecutorService io, Tracer tracer) {
		single = Executors.newSingleThreadExecutor();
		parallel = cpu;
		service = io;
		this.tracer = tracer;
	}

	public Scope startSpan(ExecutionState state) {
		String userName = Objects.requireNonNullElse(state.getUserName(), "");
		String execType = Objects.requireNonNullElse(state.getExecutionType() != null ? state.getExecutionType().name() : null, "");
		String locator = state.getProject() + "." + state.getType() + "." + state.getName();
		Span span = tracer.spanBuilder("etl.execution").setSpanKind(SpanKind.INTERNAL).setAttribute(Executor.EXECUTION_ID, state.getId())
				.setAttribute(Executor.LOCATOR, locator).setAttribute(Executor.EXECUTION_USER, userName).setAttribute(Executor.EXECUTION_TYPE, execType)
				.startSpan();
		// Nested (e.g. parallel sub-job) executions still get their own span for tracing, but log/message attribution must stay pinned to the
		// master execution's id - otherwise messages land on a child ExecutionState that gets deleted once it is merged back into the master
		// (see ColibriStateManager.save()). Only seed a fresh master id when none is already in scope (i.e. this really is a root execution).
		String masterExecutionId = Baggage.current().getEntryValue(Executor.EXECUTION_ID);
		if (masterExecutionId == null) {
			masterExecutionId = String.valueOf(state.getId());
		}
		Baggage baggage = Baggage.current().toBuilder().put(Executor.EXECUTION_ID, masterExecutionId).put(Executor.LOCATOR, locator)
				.put(Executor.EXECUTION_USER, userName).put(Executor.EXECUTION_TYPE, execType).build();
		Context context = Context.current().with(span).with(baggage);
		Scope scope = context.makeCurrent();
		return scope;
	}

	public Future<ExecutionState> add(Execution execution) throws com.proclos.etl.core.execution.ExecutionException {
		try (Scope _ = startSpan(execution.getExecutionState())) {
			String syncModeValue = null;
			// global config setting default. shall be single
			String configSyncModeString = Settings.getInstance().getSyncMode();
			String externalSyncModeString = execution.getExecutable().getContext().getExternalVariables().getProperty(NamingUtil.internal("syncMode"),
					configSyncModeString);
			if (execution.getExecutable() instanceof IJob) { // we have a job. Let the job decide how it wants to be executed.
				IJob job = (IJob) execution.getExecutable();
				if (SyncModes.SERVICE.toString().equalsIgnoreCase(externalSyncModeString)) {
					syncModeValue = SyncModes.SERVICE.toString();
				} else {
					syncModeValue = job.isParallel() ? SyncModes.PARALLEL.toString() : externalSyncModeString;
				}
			} else { // we are not as job. for standard (load) use externally set syncmode, else do direct
				switch (execution.getExecutionType()) {
				case STANDARD:
					syncModeValue = externalSyncModeString;
					break;
				case DATA:
					syncModeValue = execution.getExecutable().getContext().getExternalVariables().getProperty(NamingUtil.internal("syncMode"),
							SyncModes.DIRECT.toString());
					break;
				default:
					syncModeValue = SyncModes.DIRECT.toString();
				}
			}
			try {
				// ensure that parameter is present in context and gets displayed in log.
				execution.getExecutable().getContext().getParameter().setProperty(NamingUtil.internal("syncMode"), syncModeValue);
			} catch (Exception e) {
				// only shows the sync mode in the log
			}
			SyncModes syncMode = SyncModes.valueOf(syncModeValue.toUpperCase());
			log.info("Queued " + syncMode.name() + " execution of " + execution.getName() + " (ID: " + execution.getKey() + ")");
			Future<ExecutionState> result = null;
			switch (syncMode) {
			case DIRECT:
				// fallthrough
			case PARALLEL:
				result = parallel.submit(Context.current().wrap(execution));
				break;
			case SINGLE:
				result = single.submit(Context.current().wrap(execution));
				break;
			case SERVICE:
				result = service.submit(Context.current().wrap(execution));
				break;
			}
			lookup.put(execution.getKey(), result);
			if (result.isDone()) { // finished before it was registered: its end has removed nothing
				lookup.remove(execution.getKey());
			}
			return result;
		}
	}

	public Future<ExecutionState> getFuture(Long id) {
		return lookup.get(id);
	}

	public Future<ExecutionState> removeFuture(Long id) {
		return lookup.remove(id);
	}

	public synchronized void shutdown() {
		for (Future<ExecutionState> f : lookup.values()) {
			if (!f.isDone()) {
				f.cancel(true);
			}
		}
		lookup.clear();
		single.shutdown();
		try {
			single.awaitTermination(1, TimeUnit.MINUTES);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public void submitDirect(Runnable runnable) {
		parallel.submit(runnable);
	}

}
