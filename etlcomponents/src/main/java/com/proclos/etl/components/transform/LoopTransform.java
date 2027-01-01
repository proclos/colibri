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

package com.proclos.etl.components.transform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.context.IContext.CacheReuse;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionController.SyncModes;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ParallelExecutor;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.processor.DataChannelProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.IProcessorsProvider;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.StreamUnionProcessor;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.util.NamingUtil;

import io.opentelemetry.context.Context;

public class LoopTransform extends TableUnion {

	private static final Logger log = LogManager.getLogger(LoopTransform.class);

	private record Latches(CountDownLatch start, CountDownLatch end) {
	}

	private class ParallelProcessors implements IProcessorsProvider {

		private Queue<IProcessor> processors;
		private Latches latches;

		public ParallelProcessors(Queue<IProcessor> processors, Latches latches) {
			this.processors = processors;
			this.latches = latches;
		}

		@Override
		public int size() {
			return processors.size();
		}

		@Override
		public boolean hasNext() {
			return latches.end().getCount() > 0 || !processors.isEmpty();
		}

		@Override
		public IProcessor next() throws ComponentRuntimeException {
			IProcessor p = processors.poll();
			while (p == null && latches.end().getCount() > 0) {
				ExecutionTimer.pause(); // waiting for the next iteration's sub-execution to start
				try {
					latches.end().await(100, java.util.concurrent.TimeUnit.MILLISECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new ComponentRuntimeException("Thread was interrupted while waiting for a processor to become available.", e);
				} finally {
					ExecutionTimer.exit();
				}
				p = processors.poll();
			}
			return p;
		}

		@Override
		public Queue<IProcessor> getAvailable() {
			return processors;
		}

		@Override
		public void cleanUp() {
			processors.clear();
			readerGone = true;
			ParallelExecutor executor = streamExecutor;
			if (executor != null) {
				// the reader is gone (a failed stream, a preview, a stop): iterations still running would wait for good to hand over
				// their rows, so they are asked to stop, and their end is waited for below. After the regular end none runs any more.
				executor.stopAll();
			}
			if (future != null) {
				try {
					future.get(STOP_WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException e) {
					getContext().fail(log, "Execution exception while waiting for parallel execution to complete.", e);
				} catch (TimeoutException e) {
					getContext().fail(log, "Timeout while waiting for parallel execution to complete.", e);
				}
			}
		}

	}

	private class FutureProcessors implements IProcessorsProvider {

		private List<Future<ExecutionState>> futureStates;
		private LinkedList<IProcessor> processors = new LinkedList<>();
		private int current = 0;

		public FutureProcessors(List<Future<ExecutionState>> futureStates) {
			this.futureStates = futureStates;
		}

		@Override
		public int size() {
			return futureStates.size();
		}

		@Override
		public boolean hasNext() {
			return current < size();
		}

		@Override
		public IProcessor next() throws ComponentRuntimeException {
			try {
				ExecutionState state;
				ExecutionTimer.pause(); // waiting for the iteration's sub-execution, which charges its own components
				try {
					state = futureStates.get(current++).get();
				} finally {
					ExecutionTimer.exit();
				}
				IStore store = DatastoreManager.getInstance().get(state.getData());
				if (store == null) {
					throw new ComponentRuntimeException("A run of loop " + getName() + " left no result: " + state.getFirstErrorMessage());
				}
				IProcessor storeProcessor = initProcessor(store.getProcessor(0), Facets.HIDDEN);
				processors.add(storeProcessor);
				return storeProcessor;
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			}
		}

		@Override
		public Queue<IProcessor> getAvailable() {
			return processors;
		}

	}

	/** How long the end of the iterations is waited for once their reader is gone: a stop takes effect within seconds. */
	private static final int STOP_WAIT_SECONDS = 30;

	private int parallel = 1;
	private boolean streaming = true;
	private Future<?> future;
	/** The executor of the streamed iterations while they are started and run, null otherwise. */
	private volatile ParallelExecutor streamExecutor;
	/** The union reading the streamed iterations has ended: no further iteration is started. */
	private volatile boolean readerGone;

	protected void freeLatches(Latches latches) {
		if (latches != null) {
			while (latches.start().getCount() > 0) {
				latches.start().countDown(); // free start even is parallel is not yet reached
			}
			latches.end().countDown();
		}
	}

	protected List<Future<ExecutionState>> runParallel(IProcessor loops, DataTargets dataTarget, Queue<IProcessor> streamingProcessors, int size,
			Latches latches) {
		List<Future<ExecutionState>> stateFutures = new ArrayList<>();
		ParallelExecutor executor = new ParallelExecutor(getContext());
		if (streamingProcessors != null) {
			readerGone = false;
			streamExecutor = executor;
		}
		ISource source = baseManager.getAll()[0]; // exactly one source required here by xsd.
		try {
			Row row = loops.next();
			while (row != null && !(streamingProcessors != null && readerGone)) {
				Properties vars = new Properties();
				vars.setProperty(NamingUtil.internal("syncMode"), SyncModes.PARALLEL.toString());
				boolean cacheReuse = getConfigurator().enableCrossContextCaching();
				vars.setProperty(NamingUtil.internal("cacheReuse"), cacheReuse ? CacheReuse.ALL.toString() : CacheReuse.NONE.toString());
				for (IColumn c : row.getColumns()) {
					vars.put(c.getName(), c.getValueAsString());
				}
				Execution e = Executor.getInstance().createData(source.getLocator(), vars, source.getFormat().toString(), true, getContext(),
						getContext().getState().getUserName());
				e.setInitializeCallback((IExecutable executable) -> {
					executable.getParameter().setProperty("sample", String.valueOf(size));
				});
				e.getExecutionState().setDataTarget(dataTarget);
				executor.waitFor(parallel - 1); // until there is a free place for this one
				if (streamingProcessors != null && readerGone) { // gone while this one waited for its place
					e.abort();
					break;
				}
				stateFutures.addAll(executor.execute(Arrays.asList(e)));
				if (streamingProcessors != null && latches != null) {
					// ended once the iteration has finished: one that stopped or failed before its first row may have given up
					// handing over its template (TableSource), and its reader must not wait for it for good
					streamingProcessors.add(initProcessor(new DataChannelProcessor(e.getExecutionState().getDataChannel(), e::isFinished, Row::new),
							Facets.HIDDEN));
					latches.start().countDown();
				}
				row = loops.next();
			}
			if (latches != null) {
				freeLatches(latches);
			}
		} catch (Exception e) {
			getContext().fail(log, "Failed to execute loop iteration of loop: " + getName(), e);
			if (streamingProcessors != null && latches != null) {
				streamingProcessors.clear();
				freeLatches(latches);
			}
			stateFutures.clear();
		} finally {
			if (streamingProcessors != null && readerGone) {
				executor.stopAll(); // one may have started after the reader's stop request
			}
			executor.shutdown();
			if (streamingProcessors != null) {
				streamExecutor = null;
			}
		}
		return stateFutures;
	}

	protected IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		if (parallel <= 1 || loopManager.isEmpty()) {
			return super.getSourceProcessor(size);
		} else if (!streaming) {
			IProcessor loops = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(loopManager.getProcessors(0)), typeWarnings, null),
					Facets.HIDDEN);
			FutureProcessors provider = new FutureProcessors(runParallel(loops, DataTargets.CSV_PERSISTENCE, null, size, null));
			IProcessor p = initProcessor(UnionProcessor.getInstance(provider, typeWarnings, getTargetRow()), Facets.INPUT);
			p.setLastRow(size);
			return initProcessor(p, Facets.OUTPUT);
		} else {
			IProcessor loops = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(loopManager.getProcessors(0)), typeWarnings, null),
					Facets.HIDDEN);
			Queue<IProcessor> processors = new ConcurrentLinkedQueue<>();
			Latches latches = new Latches(new CountDownLatch(parallel), new CountDownLatch(1));
			ParallelProcessors provider = new ParallelProcessors(processors, latches);
			// wrap with the current OTel Context so Baggage (in particular Executor.EXECUTION_ID) survives the
			// hop onto the IO pool thread - without this, ExecutionController.startSpan() finds no baggage there
			// and attributes each streamed sub-execution's log records to its own (dependent, soon-deleted) id
			// instead of inheriting the persisted master execution's id.
			Callable<List<Future<ExecutionState>>> task = Context.current()
					.wrap(() -> runParallel(loops, DataTargets.STREAM, processors, size, latches));
			future = Executor.getIoPool().submit(task);
			ExecutionTimer.pause(); // the iterations' sub-executions charge their own components
			try { // we wait until at least one processor is available to have metadata
				latches.start().await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new ComponentRuntimeException("Thread was interrupted while waiting for parallel processors.", e);
			} finally {
				ExecutionTimer.exit();
			}
			IProcessor p = initProcessor(StreamUnionProcessor.getInstance(provider, typeWarnings, getTargetRow()), Facets.INPUT);
			p.setLastRow(size);
			return initProcessor(p, Facets.OUTPUT);
		}
	}

	@Override
	public void invalidate() {
		super.invalidate();
	}

	public void init() throws InitializationException {
		super.init();
		parallel = getConfigurator().getParallel();
		streaming = getConfigurator().isStreaming();
		if (parallel > 1 && baseManager.getAll()[0] instanceof IView) {
			IView view = (IView) baseManager.getAll()[0];
			if (view.isTreeBased()) {
				log.info("Parallel processing of tree sources not possible. Falling back to serial processing...");
				parallel = 1;
			}
		}

	}

}
