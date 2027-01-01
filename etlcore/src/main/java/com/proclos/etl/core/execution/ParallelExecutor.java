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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.ConfigurationChangeEvent;
import com.proclos.etl.core.config.IChangeListener;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ResultCodes.Codes;

/**
 * @author Kais Haddadin
 *
 */
public class ParallelExecutor implements IChangeListener {

	private static final Logger log = LogManager.getLogger(ParallelExecutor.class);
	private ArrayList<Long> executionIds = new ArrayList<Long>();
	private List<Future<ExecutionState>> futureList = new ArrayList<>();
	private IContext context = null;
	private final boolean goOn;

	public ParallelExecutor(IContext context) {
		this(context, false);
	}

	/** @param goOn whether the others go on when one fails (a job with failStatus none); the run ends as failed in both cases */
	public ParallelExecutor(IContext context, boolean goOn) {
		this.context = context;
		this.goOn = goOn;
		if (context.getState() != null) {
			context.getState().addChangeListener(this);
		}
	}

	public List<Future<ExecutionState>> execute(List<Execution> executions) {
		List<Future<ExecutionState>> result = new ArrayList<>();
		if (context.isExecutable()) {
			try {
				// run all executables
				for (Execution execution : executions) {
					if (context.isExecutable()) {
						execution.setDependent(false); // independent execution regarding invoker. clean state when done
						Executor.getInstance().addExecution(execution);
						if (context.getState() != null) { // set parent id to parallel execution
							execution.getExecutionState().setParentId(context.getState().getId());
						}
						if (!execution.isFailed()) {
							synchronized (executionIds) {
								executionIds.add(execution.getKey());
								execution.addChangeListener(this); // this registers this class as change listener. we will get notified on finished.
								Future<ExecutionState> futureState;
								try {
									futureState = Executor.getInstance().runExecution(execution.getKey());
								} catch (ExecutionException e) {
									executionIds.remove(execution.getKey()); // never started: no end to wait for
									throw e;
								}
								futureList.add(futureState);
								result.add(futureState);
								log.info("Starting " + execution.getName() + " in parallel execution (ID: " + execution.getKey() + ")");
							}
						} else {
							context.fail(log, "Could not start " + execution.getName() + ", the status of the " + getType(execution.getExecutionState()) + " is "
									+ ResultCodes.getString(execution.getExecutionState().getStatus()), null);
							execution.abort();
						}
					}
				}
			} catch (Exception e) {
				context.fail(log, Errors.describe(e), Errors.internal(e));
			}
		}
		return result;
	}

	/** Waits until at most this number of the executions started here is running. */
	public void waitFor(int numberRunning) {
		Executor.whileWaiting(() -> {
			boolean interrupted = false;
			synchronized (executionIds) {
				while (executionIds.size() > Math.max(0, numberRunning)) {
					try {
						executionIds.wait();
					} catch (InterruptedException e) {
						interrupted = true; // a forced stop: the children are stopped as well, their end is still waited for
					}
				}
			}
			if (interrupted) {
				Thread.currentThread().interrupt(); // after the loop: set within it, every wait() would return at once
			}
		});
		// clean up futures done
		Iterator<Future<ExecutionState>> iterator = futureList.iterator();
		while (iterator.hasNext()) {
			Future<ExecutionState> f = iterator.next();
			if (f.isDone()) {
				iterator.remove();
			}
		}
	}

	/** Waits for all executions started here and gives up the context. */
	public void shutdown() {
		Executor.whileWaiting(this::awaitFutures);
	}

	private void awaitFutures() {
		// This is the NORMAL completion path for every parallel batch (called unconditionally from e.g.
		// Parallel.execute()), not just a stop/interrupt scenario - a legitimately long-running child (a
		// streaming MQ consumer waiting on messages, say) can take far longer than any fixed bound to finish
		// on its own, and there's no reason to give up on it. A fixed 30s timeout applied here unconditionally
		// previously caused the parent to consider itself done and run its own cleanup - which recursively
		// clears the still-running child's Context (see Context.clear()'s child sweep), tearing down
		// connections that child was actively using. So: wait unbounded by default. Only once *this* thread is
		// actually interrupted (a real stop request, not a normal long wait) do we switch to a bounded grace
		// period for that future and every future still to come, rather than blocking forever on a straggler
		// that ignored the interrupt.
		boolean interrupted = false;
		for (Future<ExecutionState> f : futureList) {
			try {
				if (interrupted) {
					f.get(30, TimeUnit.SECONDS);
				} else {
					f.get();
				}
			} catch (InterruptedException e) {
				interrupted = true;
				try {
					f.get(30, TimeUnit.SECONDS);
				} catch (TimeoutException te) {
					log.warn("Gave up waiting for a parallel execution to finish after 30s; it may still be running.");
				} catch (InterruptedException ie2) {
					// already recorded as interrupted; keep going through the remaining futures with bounded waits
				} catch (Exception ex) {
					log.warn("Failed to wait for parallel execution: " + ex.getMessage());
				}
			} catch (TimeoutException e) {
				log.warn("Gave up waiting for a parallel execution to finish after 30s; it may still be running.");
			} catch (Exception e) {
				log.warn("Failed to wait for parallel execution: " + Errors.describe(e), Errors.internal(e));
			}
		}
		if (futureList.size() > 0) {
			log.info("The parallel executor thread is finished successfully.");
		}
		futureList.clear();
		context = null;
		if (interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	private String getType(ExecutionState e) {
		return e.getType().substring(0, e.getType().length() - 1);
	}

	@Override
	public void configurationChanged(ConfigurationChangeEvent e) {
		// ignore
	}

	@Override
	public synchronized void executionFinished(ExecutionState state) {
		synchronized (executionIds) {
			// context.getState() can be null here even when context itself isn't: if this execution was one
			// shutdown() gave up waiting on (see the 30s bound there), the parent may have already finished and
			// cleared its own Context (nulling its state) by the time this straggler finally reports back.
			if (context != null && context.getState() != null && executionIds.contains(state.getId())) {
				executionIds.remove(state.getId());
				context.getState().addInfos(state.getInfos());
				context.getState().addWarnings(state.getWarnings());
				context.getState().addErrors(state.getErrors());
				String parentReason = context.getState().getFirstErrorMessage();
				if ((parentReason == null || parentReason.isBlank()) && state.getFirstErrorMessage() != null
						&& !state.getFirstErrorMessage().isBlank()) {
					context.getState().setFirstErrorMessage(state.getFirstErrorMessage()); // a child's reason is the run's
				}
				if (Codes.statusInterrupted.equals(state.getStatus())) {
					// this child needed a forced interrupt rather than stopping gracefully. The parallel job's own
					// thread is never itself interrupted (it just unblocks once its children finish), so without
					// this its final status would misleadingly read as a plain graceful "Stopped".
					context.getState().markDescendantInterrupted();
				}
				executionIds.notifyAll();
			}
		}
	}

	@Override
	public void executionStopping(ExecutionState state) {
		stopAll();
	}

	/**
	 * Asks every execution started here that still runs to stop, without waiting for it: for a parent that stops, and for a
	 * reader that has given up the streams these executions write (nobody would take their rows any more).
	 */
	public void stopAll() {
		// Fire the stop requests for all children concurrently instead of blocking on each one sequentially while
		// holding the executionIds lock - forceStop() now genuinely waits (up to its timeout) for each execution,
		// and that same lock is what executionFinished()/executionFinishing() need in order to report a child's
		// completion back, so serializing here would delay every child's completion notification behind the ones
		// stopped before it.
		ArrayList<Long> executionIdsToBeStopped;
		synchronized (executionIds) {
			executionIdsToBeStopped = new ArrayList<Long>(executionIds);
		}
		for (long id : executionIdsToBeStopped) {
			Executor.getIoPool().submit(() -> {
				try {
					ExecutionState e = Executor.getInstance().getExecutionState(id, false);
					// not one that failed: it is ending already, and its status says why
					if ((Codes.statusQueued.equals(e.getStatus()) || Codes.statusRunning.equals(e.getStatus())) && !e.isFailed()) {
						Executor.getInstance().forceStop(id, 1);
					}
				} catch (Exception ex) {
					log.error(Errors.describe(ex), Errors.internal(ex));
				}
			});
		}
	}

	@Override
	public void executionFinishing(ExecutionState state) {
		synchronized (executionIds) {
			// see the matching comment in executionFinished() - context.getState() can be null here too.
			if (context != null && context.getState() != null && executionIds.contains(state.getId())) {
				// add info to parent state before disposing it
				// move stores of parallel state to master state to enable delayed removal and further read only reuse, with the
				// internal connection they use: the master closes it again after them (the parallel state closes it now, and
				// closing a store reopens it)
				context.getState().takeOverFrom(state);
				context.getState().addDetails(state.getDetails());
				state.getDetails().clear();
				if (state.isFailed() && !goOn) {
					context.getState().setExecutable(false);
				} else if (state.isFailed() || state.hasToleratedFailure()) {
					context.getState().noteToleratedFailure();
				}
			}
		}
	}
}
