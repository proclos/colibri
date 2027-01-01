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

package com.proclos.colibriweb.olap;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.tree.ITreeManager;

/**
 * The tree of a dynamic element, built when it is first asked for (plan {@code dynamic-element-performance.md}, B): on
 * {@link #get}, {@link #join} or {@link #start}, once, on etlcore's CPU pool. Until then nothing runs. Before 2026-11-25
 * every global dynamic element of a dimension was built as soon as the dimension was loaded, so every OLAP API read
 * built all of them (one View: 81 builds, 3.9 s CPU) whether its View used them or not.
 * <p>
 * Futures made from this one ({@code thenCompose}, {@code thenApply}) are plain futures: asking them does not start the
 * build. {@link DynamicForrest} therefore keeps the source and starts it ({@link #start(CompletableFuture)}) before it
 * waits for the composed tree.
 */
public final class LazyTreeFuture extends CompletableFuture<ITreeManager> {

	private final Supplier<ITreeManager> build;
	private final AtomicBoolean started = new AtomicBoolean();

	public LazyTreeFuture(Supplier<ITreeManager> build) {
		this.build = build;
	}

	/** Starts the build unless it has been started; this future. */
	public LazyTreeFuture start() {
		if (started.compareAndSet(false, true)) {
			Executor.getCpuPool().execute(() -> {
				try {
					complete(build.get());
				} catch (Throwable t) {
					completeExceptionally(t);
				}
			});
		}
		return this;
	}

	/** Starts the future's build if it is a lazy one; any other future runs already. */
	public static void start(CompletableFuture<?> future) {
		if (future instanceof LazyTreeFuture lazy) {
			lazy.start();
		}
	}

	/** Whether the build has been started (it may still be running). */
	public boolean isStarted() {
		return started.get();
	}

	@Override
	public ITreeManager get() throws InterruptedException, ExecutionException {
		start();
		return super.get();
	}

	@Override
	public ITreeManager get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
		start();
		return super.get(timeout, unit);
	}

	@Override
	public ITreeManager join() {
		start();
		return super.join();
	}
}
