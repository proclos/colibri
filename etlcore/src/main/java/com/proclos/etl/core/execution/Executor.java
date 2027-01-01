/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

import java.util.concurrent.ThreadPoolExecutor;
import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ConfigurationChangeEvent;
import com.proclos.etl.core.config.IChangeListener;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ResultCodes.Codes;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Tracer;

/**
 * Class for the creation, management and execution of {@link Execution Executions}. The executor also takes care of the potentially necessary synchronization between executions.
 * 
 * @author Christian Schwarzinger
 *
 */

public class Executor implements IExecutor, IChangeListener {

	private static final Logger log = LogManager.getLogger(Executor.class);
	public static final String EXECUTION = "etl.execution";
	public static final String EXECUTION_ID = "etl.execution.id";
	public static final String LOCATOR = "etl.locator";
	public static final String EXECUTION_USER = "etl.execution.user";
	public static final String EXECUTION_TYPE = "etl.execution.type";
	/**
	 * Baggage on an ERROR line whose run has been told ({@link ExecutionState#fail(Logger, String, Throwable)}): it counts as an error,
	 * but fails no run. The line of a parallel step belongs to its master's log, and the master may go on (failStatus none).
	 */
	public static final String FAILURE_HANDLED = "etl.execution.failure.handled";
	public static final String EXECUTION_LOG_THRESHOLD = "etl.execution.log.threshold";
	public static final String EXECUTION_VARIABLES = "etl.execution.variables";

	// ENGINE 1: Dedicated to I/O Reads & Writes (Databases, Network, Disk)
	// Instantly spawns lightweight virtual threads on-demand. Zero blocking penalty.
	private static final ExecutorService IO_POOL = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("app-io-worker-", 0).factory());

	// ENGINE 2: Dedicated to Heavy Calculations (Tree manipulation, Normalization, Caching)
	// Pinned permanently to your hardware cores. Prevents CPU thrashing.
	// One of them that waits for other tasks of this pool is replaced meanwhile, see whileWaiting().
	private static final ThreadPoolExecutor CPU_POOL = (ThreadPoolExecutor) Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors() * 3, runnable -> {
		Thread thread = new CpuWorker(runnable);
		thread.setDaemon(true);
		thread.setName("app-cpu-worker-" + thread.threadId());
		return thread;
	});

	private static final String SHUTDOWN_REASON = "Failed because of server shutdown.";
	private static final int MAX_FINISHED_RESULTS = 64;
	private static final long MAX_FINISHED_RESULT_CHARS = 256 * 1024 * 1024L;
	private static final long MAX_FINISHED_RESULT_AGE_MILLIS = 5 * 60 * 1000L;
	private static volatile Executor instance;
	private static volatile Tracer tracer;

	private Hashtable<Long, Execution> executions = new Hashtable<Long, Execution>();
	private volatile boolean isExecutable = true;
	private volatile ExecutionController controller;
	private final FinishedResults finishedResults = new FinishedResults(MAX_FINISHED_RESULTS, MAX_FINISHED_RESULT_CHARS, MAX_FINISHED_RESULT_AGE_MILLIS);

	public static ExecutorService getIoPool() {
		return IO_POOL;
	}

	public static ExecutorService getCpuPool() {
		return CPU_POOL;
	}

	Executor() {
	}

	/**
	 * Runs something that waits for other executions. A thread of the CPU pool that waits for tasks of the same pool (a parallel
	 * job within a parallel job, a parallel loop within one) takes a place these tasks need: with every thread waiting, none of
	 * them would ever start. So the pool has one thread more for as long as one of its threads waits here.
	 */
	public static void whileWaiting(Runnable waiting) {
		if (!(Thread.currentThread() instanceof CpuWorker)) {
			waiting.run();
			return;
		}
		resizeCpuPool(1);
		try {
			waiting.run();
		} finally {
			resizeCpuPool(-1);
		}
	}

	private static void resizeCpuPool(int change) {
		synchronized (CPU_POOL) {
			int size = CPU_POOL.getCorePoolSize() + change;
			if (change > 0) { // the maximum first when it grows, last when it shrinks: the core size may never be above it
				CPU_POOL.setMaximumPoolSize(size);
				CPU_POOL.setCorePoolSize(size);
			} else {
				CPU_POOL.setCorePoolSize(size);
				CPU_POOL.setMaximumPoolSize(size);
			}
		}
	}

	private static final class CpuWorker extends Thread {
		private CpuWorker(Runnable runnable) {
			super(runnable);
		}
	}

	public static final Executor getInstance() {
		Executor result = instance;
		if (result == null) {
			synchronized (Executor.class) {
				result = instance;
				if (result == null) {
					result = new Executor();
					if (tracer == null) {
						tracer = GlobalOpenTelemetry.getTracer(Executor.EXECUTION);
					}
					result.controller = new ExecutionController(getCpuPool(), getIoPool(), tracer);
					instance = result;
				}
			}
		}
		return result;
	}

	public static Tracer getTracer() {
		return tracer;
	}

	public static void setTracer(Tracer tracer) {
		Executor.tracer = tracer;
	}

	public void addExecution(Execution execution) throws ExecutionException {
		executions.put(execution.getKey(), execution);
	}

	public ExecutionState removeExecution(Long id, boolean removeFromHistory) throws ExecutionException {
		ExecutionState state = null;
		Execution e = null;
		try {
			e = getExecution(id);
			switch (e.getExecutionState().getStatus()) {
			case statusStopping: {
				// graceful stop did not succeed in time: request a hard interrupt of the running thread.
				// Cleanup/finished notification is intentionally left to the execution's own natural completion
				// (Execution.endExecution() -> cleanUp()), which fires once the interrupt has actually taken
				// effect, instead of declaring the execution finished here while it may still be running.
				Future<ExecutionState> f = controller.getFuture(e.getKey());
				try {
					e.interrupt();
					if (f != null && !f.isDone()) {
						f.cancel(true);
					}
				} catch (Exception ex) {
					log.error("Failed to interrupt execution " + e.getKey() + ": " + Errors.describe(ex), Errors.internal(ex));
				}
				break;
			}
			case statusRunning: {
				log.info("Requested stop of execution (ID: " + e.getKey() + ")");
				e.stop();
				break;
			}
			case statusQueued: {
				log.info("Requested abort of execution (ID: " + e.getKey() + ")");
				e.abort();
				Future<ExecutionState> f = controller.getFuture(e.getKey());
				if (f != null && !f.isDone() && !f.isCancelled()) {
					f.cancel(false);
				}
				break;
			}
			default:
				break;
			}
			state = getStatus(e, null);
		} catch (ExecutionException ex) {
			if (!removeFromHistory)
				throw new ExecutionException(
						"Execution can not be stoppped, only execution with status \"Running\", \"Queued\" or \"Stopping\" can be stopped.");
		} catch (ExecutionNotFoundException er) {
			throw new ExecutionException("Error running execution: " + er.getMessage());
		} finally {
			if (removeFromHistory) {
				try {
					// remove state from result manager, even if this execution has already been run.
					ExecutionState historicState = StateManager.getInstance().getResult(id);
					if (historicState != null) {
						StateManager.getInstance().remove(historicState);
						if (state == null)
							state = historicState;
					}
				} catch (ComponentRuntimeException ex) {
					throw new ExecutionException(ex);
				}
			}
			if (e == null)
				throw new ExecutionException("Execution with id " + id + " not found.");
		}
		return state;
	}

	public Execution getExecution(Long id) throws ExecutionNotFoundException {
		if (id == null)
			throw new ExecutionNotFoundException("Execution id must not be null.");
		Execution e = executions.get(id);
		if (e == null)
			throw new ExecutionNotFoundException("Execution with id " + id + " not found.");
		else
			return e;
	}

	private List<Long> getParentIds(Execution execution) {
		List<Long> parents = new ArrayList<>();
		ExecutionState state = execution.getExecutionState();
		while (state != null && state.getParentId() != null) {
			Execution p = null;
			try {
				p = getExecution(state.getParentId());
			} catch (ExecutionNotFoundException e) {
				// not found, maybe already removed from memory
			}
			if (p != null) {
				state = p.getExecutionState();
				parents.add(state.getId());
			} else {
				state = null;
				break;
			}
		}
		return parents;
	}

	public List<Execution> getExecutions(String locator) {
		List<Execution> result = new ArrayList<>();
		List<Execution> roots = executions.values().stream().filter(e -> locator.equals(e.getLocator().toString())).collect(Collectors.toList());
		result.addAll(roots);
		for (Execution root : roots) {
			for (Execution execution : executions.values()) {
				List<Long> parentIds = getParentIds(execution);
				if (parentIds.contains(root.getKey())) {
					result.add(execution);
				}
			}
		}
		return result;
	}

	public Future<ExecutionState> runExecution(Long id) throws ExecutionNotFoundException, ExecutionException {
		Execution e = getExecution(id);
		e.addChangeListener(this);
		if ((isExecutable) && !Codes.statusInvalid.equals(e.getExecutionState().getStatus())) {
			return controller.add(e);
		} else
			throw new ExecutionException("Execution " + id + " is invalid an thus can not be started.");
	}

	private IContext ensureContext(IContext context, Locator locator) throws ExecutionException {
		try {
			return context != null ? context
					: ConfigManager.getInstance().getContext(locator.getRootName(),
							StringUtils.isEmpty(locator.getContext()) ? IContext.defaultName : locator.getContext());
		} catch (Exception e) {
			throw new ExecutionException(e);
		}
	}

	public Execution createMetadata(Locator locator, Properties contextProps, Properties internalProps, IContext parentContext, String userName)
			throws ExecutionException {
		return new Execution(ExecutionTypes.METADATA, locator, contextProps, internalProps, ensureContext(parentContext, locator), userName);
	}

	public Execution createOutputDescription(Locator locator, Properties properties, String format, IContext parentContext, String userName)
			throws ExecutionException {
		Properties internals = new Properties();
		if (format != null)
			internals.setProperty("format", format);
		return new Execution(ExecutionTypes.OUTPUTDESCRIPTION, locator, properties, internals, ensureContext(parentContext, locator), userName);
	}

	public Execution createTest(Locator locator, Properties properties, IContext parentContext, String userName) throws ExecutionException {
		return new Execution(ExecutionTypes.TEST, locator, properties, new Properties(), ensureContext(parentContext, locator), userName);
	}

	public Execution createExecution(Locator locator, Properties properties, IContext parentContext, String userName) throws ExecutionException {
		return new Execution(ExecutionTypes.STANDARD, locator, properties, new Properties(), ensureContext(parentContext, locator), userName);
	}

	public Execution createSubExecution(Locator locator, Properties properties, ExecutionState masterState, IContext parentContext) throws ExecutionException {
		return new Execution(ExecutionTypes.STANDARD, locator, properties, new Properties(), ensureContext(parentContext, locator), masterState);
	}

	public Execution createData(Locator locator, Properties properties, String format, boolean wrapWithView, IContext parentContext, String userName)
			throws ExecutionException {
		Properties internals = new Properties();
		if (format != null)
			internals.setProperty("format", format);
		internals.setProperty("wrapWithView", String.valueOf(wrapWithView));
		return new Execution(ExecutionTypes.DATA, locator, properties, internals, ensureContext(parentContext, locator), userName);

	}

	public Execution createData(Locator locator, Properties properties, String format, IContext parentContext, String userName) throws ExecutionException {
		return createData(locator, properties, format, false, parentContext, userName);
	}

	public Future<ExecutionState> stop(Long id, Integer timeout) throws ExecutionException {
		ExecutionState state = getExecutionState(id, false);
		if (state != null) {
			return CompletableFuture.supplyAsync(() -> {
				try {
					return stopAndEscalate(id, timeout);
				} catch (ExecutionException e) {
					log.error("Failed to stop execution " + id + ": " + Errors.describe(e));
					return null;
				}
			}, getIoPool());
		}
		return CompletableFuture.completedFuture(state);
	}

	/**
	 * Requests a graceful stop and, if the execution has not actually terminated within {@code timeout} seconds,
	 * escalates to a forced interrupt of the running thread. Runs on the caller's (IO pool) thread and blocks for
	 * up to {@code timeout} seconds while waiting for the graceful stop to take effect.
	 */
	private ExecutionState stopAndEscalate(Long id, Integer timeout) throws ExecutionException {
		ExecutionState result = removeExecution(id, false);
		if (timeout != null && timeout > 0) {
			Execution execution;
			try {
				execution = getExecution(id);
			} catch (ExecutionNotFoundException e) {
				return result; // already finished and removed
			}
			ExecutionState finished = waitForTermination(execution, timeout);
			if (finished != null) {
				return finished;
			}
			log.warn("Timeout occurred while stopping execution " + id + ". Forcing stop.");
			result = removeExecution(id, false);
		}
		return result;
	}

	public Future<ExecutionState> stop(Long id) throws ExecutionException {
		return stop(id, 7);
	}

	public ExecutionState forceStop(Long id, Integer timeout) {
		try {
			ExecutionState state = stop(id, timeout).get();
			if (state != null && (Codes.statusStopping.equals(state.getStatus()) || Codes.statusInterrupting.equals(state.getStatus()))) {
				state = stop(id, timeout).get();
			}
			return state;
		} catch (Exception e) {
			log.error("Failed to force stop execution " + id + ": " + Errors.describe(e), Errors.internal(e));
		}
		return null;
	}

	public ExecutionState forceStop(Long id) {
		return forceStop(id, 7);
	}

	private ExecutionState waitForTermination(Execution execution, Integer timeout) throws ExecutionException {
		Future<ExecutionState> f = controller.getFuture(execution.getKey());
		try {
			if (f != null && !f.isCancelled()) {
				if (timeout != null) {
					return f.get(timeout, TimeUnit.SECONDS);
				} else {
					return f.get();
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (java.util.concurrent.ExecutionException e) {
			throw new ExecutionException(e);
		} catch (CancellationException e) {
			return null;
		} catch (TimeoutException e) {
			return null;
		}
		return null;
	}

	private ExecutionState getStatus(Execution execution, Integer timeout) throws ExecutionException {
		if (timeout != null && timeout > 0) {
			ExecutionState state = waitForTermination(execution, timeout);
			if (state != null) {
				return state;
			}
		}
		ExecutionState result = execution.getExecutionState();
		return result;
	}

	public ExecutionState getExecutionState(Long id, Integer timeout) throws ExecutionException {
		try {
			Execution execution = getExecution(id);
			return getStatus(execution, timeout);
		} catch (ExecutionNotFoundException e) {
			if (id == null) // Exception is thrown because of invalid id.
				throw new ExecutionException(e);
			// a finished execution whose result is held in memory
			ExecutionState state = finishedResults.get(id);
			if (state == null) {
				// execution is thrown because execution is not in memory. look in persistence
				try {
					state = StateManager.getInstance().getResult(id);
				} catch (ComponentRuntimeException e1) {
					throw new ExecutionException(e1);
				}
			}
			if (state != null)
				return state;
			else
				throw new ExecutionException(e);
		}
	}

	public ExecutionState getExecutionState(Long id, boolean waitForTermination) throws ExecutionException {
		return getExecutionState(id, waitForTermination ? Integer.MAX_VALUE : null);
	}

	public ArrayList<ExecutionState> getActiveExecutions() {
		ArrayList<ExecutionState> result = new ArrayList<ExecutionState>();
		for (Execution e : executions.values()) {
			if (e.isActive()) {
				result.add(e.getExecutionState());
			}
		}
		return result;
	}

	public ArrayList<ExecutionState> getRunningExecutions() {
		ArrayList<ExecutionState> result = new ArrayList<ExecutionState>();
		for (Execution e : executions.values()) {
			if (e.isRunning()) {
				result.add(e.getExecutionState());
			}
		}
		return result;
	}

	/** The executions that run or may still run. An invalid one (its component could not be built) never starts, so it is none of them. */
	public ArrayList<ExecutionState> getUnfinishedExecutions() {
		ArrayList<ExecutionState> result = new ArrayList<ExecutionState>();
		for (Execution e : executions.values()) {
			if (!e.isFinished() && !Codes.statusInvalid.equals(e.getExecutionState().getStatus())) {
				result.add(e.getExecutionState());
			}
		}
		return result;
	}

	/**
	 * Requests a forced stop for every given execution concurrently and waits up to {@code overallTimeoutSeconds}
	 * for all of them to finish. Stopping them one at a time here would serialize the (now correctly blocking)
	 * cost of {@link #forceStop(Long)} across every execution instead of letting them interrupt/terminate in
	 * parallel.
	 */
	private void awaitStopAll(List<ExecutionState> states, int overallTimeoutSeconds, Consumer<ExecutionState> afterStop) {
		List<CompletableFuture<Void>> futures = new ArrayList<>();
		for (ExecutionState state : states) {
			futures.add(CompletableFuture.runAsync(() -> {
				try {
					forceStop(state.getId());
				} catch (Exception e) {
					log.error("Failed to stop execution " + state.getId() + ": " + Errors.describe(e), Errors.internal(e));
				}
				if (afterStop != null) {
					afterStop.accept(state);
				}
			}, getIoPool()));
		}
		if (!futures.isEmpty()) {
			try {
				CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(overallTimeoutSeconds, TimeUnit.SECONDS);
			} catch (Exception e) {
				log.warn("Not all executions stopped within " + overallTimeoutSeconds + "s: " + Errors.describe(e), Errors.internal(e));
			}
		}
	}

	/** Ends the runs that wait for a thread: they would start as soon as the running ones make room, or stay queued for good. */
	private void abortQueued() {
		for (Execution e : new ArrayList<>(executions.values())) {
			if (Codes.statusQueued.equals(e.getExecutionState().getStatus()) && controller.getFuture(e.getKey()) != null) {
				try {
					removeExecution(e.getKey(), false);
				} catch (Exception ex) {
					log.warn("Queued execution " + e.getKey() + " not aborted: " + Errors.describe(ex), Errors.internal(ex));
				}
			}
		}
	}

	/**
	 * Before the threads of all runs are interrupted: tells the runs that this is a stop, with the reason. A script that is only
	 * interrupted ends without an error, and its run would be stored as completed.
	 */
	private void interruptRunning(String reason) {
		for (Execution e : new ArrayList<>(executions.values())) {
			if (e.isRunning()) {
				ExecutionState state = e.getExecutionState();
				if (state.getFirstErrorMessage() == null || state.getFirstErrorMessage().isBlank()) {
					state.setFirstErrorMessage(reason);
				}
				e.interrupt();
			}
		}
	}

	public synchronized void shutdown() {
		isExecutable = false;
		abortQueued();
		interruptRunning(SHUTDOWN_REASON);
		controller.shutdown();
		// save logs
		log.info("Shutting down executor.");
		awaitStopAll(getRunningExecutions(), 30, state -> {
			try {
				if (state.getStatus() == Codes.statusRunning || state.getStatus() == Codes.statusStopping || state.getStatus() == Codes.statusInterrupting) {
					state.setStatus(Codes.statusFailed); // its thread has not ended
					StateManager.getInstance().save(state);
				}
			} catch (Exception e) {
				log.warn("State of an execution not saved at shutdown: " + Errors.describe(e), e);
			}
		});
		// Phase 1: Disable new tasks from being submitted
		getIoPool().shutdown();
		getCpuPool().shutdown();

		try {
			// Phase 2: Wait up to 30 seconds for existing parallel calculations to finish
			if (!getIoPool().awaitTermination(10, TimeUnit.SECONDS)) {
				log.warn("IO thread pool did not terminate gracefully in 10 seconds. Forcing shutdown...");

				// Phase 3: Force interrupt any calculations still running
				List<Runnable> droppedTasks = getIoPool().shutdownNow();
				log.warn("Dropped {} IO tasks that never started calculating.", droppedTasks.size());

				// Wait another short period for threads to respond to the interruption
				if (!getIoPool().awaitTermination(10, TimeUnit.SECONDS)) {
					log.error("IO thread pool is stubbornly hung and refused to shut down.");
				}
			} else {
				log.info("IO thread pool terminated cleanly.");
			}

			if (!getCpuPool().awaitTermination(10, TimeUnit.SECONDS)) {
				log.warn("CPU thread pool did not terminate gracefully in 10 seconds. Forcing shutdown...");

				// Phase 3: Force interrupt any calculations still running
				List<Runnable> droppedTasks = getCpuPool().shutdownNow();
				log.warn("Dropped {} CPU tasks that never started calculating.", droppedTasks.size());

				// Wait another short period for threads to respond to the interruption
				if (!getCpuPool().awaitTermination(10, TimeUnit.SECONDS)) {
					log.error("CPU thread pool is stubbornly hung and refused to shut down.");
				}
			} else {
				log.info("CPU thread pool terminated cleanly.");
			}
		} catch (InterruptedException ie) {
			// Re-assert interrupt status if the shutdown thread itself gets interrupted
			getIoPool().shutdownNow();
			getCpuPool().shutdownNow();
			Thread.currentThread().interrupt();
		}
		log.info("Executor shutdown finished.");
	}

	@Override
	public void configurationChanged(ConfigurationChangeEvent e) {
		// IGNORE
	}

	@Override
	public void executionFinished(ExecutionState state) {
		// before the execution leaves executions: at no point may a reader find neither of them
		switch (state.getExecutionType()) {
		case DATA:
		case METADATA:
		case OUTPUTDESCRIPTION:
		case TEST:
			finishedResults.put(state);
			break;
		default:
			break;
		}
		executions.remove(state.getId());
		controller.removeFuture(state.getId());
	}

	@Override
	public void executionStopping(ExecutionState state) {
		// NOTHING TO DO

	}

	@Override
	public void executionFinishing(ExecutionState state) {
		// nothing to do
	}

	public synchronized void stopAll() {
		abortQueued();
		awaitStopAll(getRunningExecutions(), 30, null);
	}

	public synchronized void reboot() {
		abortQueued();
		interruptRunning("Ended by a restart of the ETL executor.");
		executions.clear();
		finishedResults.clear();
		ExecutionController oldController = controller;
		controller = new ExecutionController(getCpuPool(), getIoPool(), tracer);
		controller.submitDirect(() -> oldController.shutdown()); // use new controller to shut down old one
		log.warn("ETL-Executor has been rebooted");
	}

}