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

package com.proclos.etl.core.transform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

import io.opentelemetry.context.Context;

/**
 * The read-ahead of {@link ParallelTransformInputProcessor}: a feeder thread fills slots from the source and hands them to
 * the workers; {@link #take()} returns the slots in the order they were filled. The consumer never waits for the source
 * while a filled slot is there, so on an endless source (a message stream) a quiet source holds no rows back.
 * <p>
 * The slots are handed over in blocks, since waking a thread costs more than most functions do. A block is handed over
 * when it has {@link #blockSize} slots, which follows from the time the work took: one slot where it is slow, so that all
 * workers get some, up to {@link #MAX_BLOCK_SIZE} where it is quick. It is handed over earlier when the consumer has
 * nothing else to wait for.
 * <p>
 * The blocks travel feeder → worker → consumer → feeder through the queues, the lock and the futures, which order the
 * accesses to them; the source is read by the feeder thread only.
 */
final class ReadAhead<S> implements AutoCloseable {

	/** Fills a slot with the next input of the source; false when the source is exhausted. Runs on the feeder thread. */
	interface Filler<S> {
		boolean fill(S slot) throws Exception;
	}

	/** The work for filled slots. Runs on a worker thread, never on two at a time. */
	interface Work<S> {
		void run(S slot) throws Exception;

		/** Before the first slot of a block. */
		default void begin() {
		}

		/** After its last one, or a failure. */
		default void end() {
		}
	}

	/** Slots filled one after the other; without any, the end of the source (no failure) or the feeder's failure. */
	private static final class Block<S> {
		private final List<S> slots = new ArrayList<>();
		private int filled;
		private int done;
		private int taken;
		private Throwable failure; // of the slot after the done ones
		private Future<?> work;

		/** Adds a filled slot and returns one to fill next. */
		private S add(S slot, Supplier<S> slotFactory) {
			if (filled == slots.size()) {
				slots.add(slot);
				filled++;
				return slotFactory.get();
			}
			return slots.set(filled++, slot);
		}

		private Block<S> reset() {
			filled = 0;
			done = 0;
			taken = 0;
			work = null;
			return this;
		}
	}

	static final int MAX_BLOCK_SIZE = 64;
	private static final int BLOCKS = 16;
	/** The work a block should hold: far more than the handover costs (some 10 µs), and too short to be noticed. */
	private static final long BLOCK_NANOS = 200_000;

	private final Supplier<S> slotFactory;
	private final Filler<S> filler;
	private final BlockingQueue<Work<S>> idle;
	private final BlockingQueue<Block<S>> free = new ArrayBlockingQueue<>(BLOCKS);
	private final BlockingQueue<Block<S>> pending = new ArrayBlockingQueue<>(BLOCKS + 1); // every block plus the end marker: adding never blocks
	private final ExecutorService workers;
	private final Thread feeder;
	private final Object lock = new Object();
	private Block<S> open; // being filled; under the lock
	private boolean consumerWaits; // for a slot that isn't filled yet; under the lock
	private volatile int blockSize = 1;
	private volatile boolean closed;
	private boolean started;
	private boolean finished;
	private Block<S> current; // the consumer's

	/**
	 * @param slotFactory makes a slot
	 * @param filler      fills a slot from the source (feeder thread)
	 * @param works       the work for a filled slot, one for each worker thread
	 * @param name        names the feeder thread
	 */
	ReadAhead(Supplier<S> slotFactory, Filler<S> filler, List<? extends Work<S>> works, String name) {
		this.slotFactory = slotFactory;
		this.filler = filler;
		this.idle = new ArrayBlockingQueue<>(works.size(), false, works);
		for (int i = 0; i < BLOCKS; i++) {
			free.add(new Block<>());
		}
		this.workers = Executors.newFixedThreadPool(works.size());
		this.feeder = Thread.ofPlatform().daemon().name("read-ahead " + name).unstarted(Context.current().wrap(this::feed));
	}

	private void feed() {
		Throwable failure = null;
		try {
			S slot = slotFactory.get();
			Block<S> next = null;
			while (!closed) {
				if (next == null) {
					next = free.take();
				}
				if (!filler.fill(slot)) {
					break;
				}
				synchronized (lock) {
					if (open == null) { // the first slot, or the consumer had it handed over
						open = next;
						next = null;
					}
					slot = open.add(slot, slotFactory);
					if (consumerWaits || open.filled >= blockSize) {
						handOver();
					}
				}
			}
		} catch (InterruptedException e) {
			return; // closed while waiting for a free block
		} catch (Throwable t) {
			failure = t;
		}
		if (closed) { // the source may have failed because it was closed under the feeder: nobody waits for it
			return;
		}
		Block<S> end = new Block<>();
		end.failure = failure;
		synchronized (lock) {
			if (open != null) {
				handOver();
			}
			pending.add(end);
		}
	}

	/** Gives the open block to the workers and the consumer. Under the lock. */
	private void handOver() {
		Block<S> block = open;
		open = null;
		consumerWaits = false;
		try {
			block.work = workers.submit(Context.current().wrap(() -> work(block)));
			pending.add(block);
		} catch (RejectedExecutionException e) {
			if (!closed) {
				throw e;
			} // else nobody waits for it any more
		}
	}

	private void work(Block<S> block) {
		Work<S> work = idle.remove(); // there is one for each thread
		long start = System.nanoTime();
		work.begin();
		try {
			while (block.done < block.filled && !closed) {
				work.run(block.slots.get(block.done));
				block.done++;
			}
		} catch (Throwable t) {
			block.failure = t;
		} finally {
			work.end();
			idle.add(work);
		}
		long fitting = BLOCK_NANOS * block.filled / Math.max(1, System.nanoTime() - start);
		blockSize = (int) Math.max(1, Math.min(fitting, Math.min(MAX_BLOCK_SIZE, blockSize * 2L)));
	}

	/** The next slot if its work is done already, as {@link #take()} returns it; null if that would have to look for one. */
	S poll() {
		return current != null && current.taken < current.done ? current.slots.get(current.taken++) : null;
	}

	/**
	 * The next slot in source order once its work is done; null at the end of the source. It may be read until the next call.
	 *
	 * @throws ExecutionException the slot's work failed
	 * @throws Exception          the source failed (as thrown by the filler)
	 */
	S take() throws Exception {
		if (!started) {
			started = true;
			feeder.start();
		}
		while (!finished) {
			if (current != null) {
				S next = poll();
				if (next != null) {
					return next;
				}
				if (current.failure != null) {
					finished = true;
					throw new ExecutionException(current.failure);
				}
				free.add(current.reset());
				current = null;
			}
			Block<S> next = nextBlock();
			if (next.filled == 0) {
				finished = true;
				if (next.failure instanceof Exception e) {
					throw e;
				}
				if (next.failure instanceof Error e) {
					throw e;
				}
				return null;
			}
			next.work.get();
			current = next;
		}
		return null;
	}

	private Block<S> nextBlock() throws InterruptedException {
		Block<S> next = pending.poll();
		if (next == null) {
			synchronized (lock) {
				if (pending.isEmpty()) {
					if (open != null) {
						handOver();
					} else {
						consumerWaits = true;
					}
				}
			}
			next = pending.take();
		}
		return next;
	}

	@Override
	public void close() {
		closed = true;
		if (started) {
			feeder.interrupt();
		}
		workers.shutdownNow();
	}
}
