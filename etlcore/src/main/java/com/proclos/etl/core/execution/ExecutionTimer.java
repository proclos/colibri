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

import java.util.concurrent.atomic.LongAdder;

/**
 * The self time of the components of an execution, the way a profiler computes it: every thread keeps a stack of the
 * calls currently running ({@link #enter}/{@link #exit}); when a call ends, its elapsed time minus the time of the calls
 * it made is charged to its {@link Account}. So whatever pulls from whatever, each nanosecond is charged to exactly one
 * account: the innermost call that was running. Processors pull from each other row by row (a load from its transform,
 * the transform from its extract), which is why intervals alone cannot say who spent the time.
 * <p>
 * Calls on other threads (parallel transform functions, stream unions) have their own stack and charge their accounts
 * like any other; a thread waiting for them wraps the wait in {@link #pause()}/{@link #exit()}, so the waiting is charged
 * to nobody: the figures are busy time, and their sum can exceed the wall clock when work ran in parallel.
 * <p>
 * Every {@link #enter} or {@link #pause} must be paired with an {@link #exit} in a {@code finally} block.
 */
public final class ExecutionTimer {

	/** The time charged to one component (in one context). Thread-safe: worker threads add to it concurrently. */
	public static final class Account {

		private final LongAdder nanos = new LongAdder();

		/** The time charged so far, in nanoseconds. */
		public long getNanos() {
			return nanos.sum();
		}

		/** The time charged so far, in nanoseconds, and starts over: so a time is reported once, by whoever reads it first. */
		public long drainNanos() {
			return nanos.sumThenReset();
		}
	}

	private static final class Frame {
		Account account;
		boolean charge;
		long start;
		long children;
	}

	private static final class Stack {
		Frame[] frames = new Frame[16];
		int depth;

		Frame push() {
			if (depth == frames.length) {
				Frame[] grown = new Frame[depth * 2];
				System.arraycopy(frames, 0, grown, 0, depth);
				frames = grown;
			}
			Frame f = frames[depth];
			if (f == null) {
				f = frames[depth] = new Frame();
			}
			depth++;
			return f;
		}
	}

	private static final ThreadLocal<Stack> STACK = ThreadLocal.withInitial(Stack::new);

	private ExecutionTimer() {
	}

	/**
	 * A call of {@code account}'s component starts. Without an account (a processor without owner), the time stays with the
	 * calling frame's account, as if no frame had been entered.
	 */
	public static void enter(Account account) {
		Stack s = STACK.get();
		Account inherited = account != null || s.depth == 0 ? account : s.frames[s.depth - 1].account;
		Frame f = s.push();
		f.account = inherited;
		f.charge = true;
		f.children = 0;
		f.start = System.nanoTime();
	}

	/** A wait for other threads starts: its time is charged to nobody (and not to the calling frame either). */
	public static void pause() {
		Frame f = STACK.get().push();
		f.account = null;
		f.charge = false;
		f.children = 0;
		f.start = System.nanoTime();
	}

	/** The current call (or pause) ends. */
	public static void exit() {
		long now = System.nanoTime();
		Stack s = STACK.get();
		if (s.depth == 0) {
			return; // unbalanced: never throw from a finally block
		}
		Frame f = s.frames[--s.depth];
		long elapsed = now - f.start;
		if (f.charge && f.account != null) {
			f.account.nanos.add(Math.max(0, elapsed - f.children));
		}
		if (s.depth > 0) {
			s.frames[s.depth - 1].children += elapsed;
		}
		f.account = null;
	}
}
