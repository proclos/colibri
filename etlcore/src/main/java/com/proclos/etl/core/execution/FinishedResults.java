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

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * The finished executions whose result exists only in memory: the persisted state has no data, so whoever asks for the
 * state of a finished data, metadata, output description or test execution gets it from here.
 * <p>
 * Reading never removes a state: a state lookup is not a delivery, and other readers look up the same execution (the log
 * exporter adds its counters, a REST client polls). The oldest state goes when it reaches its age, or when the states
 * held exceed {@code maxStates} or {@code maxChars} of data; after that the persisted state answers, without data. The
 * newest state always stays, however large: its requester is waiting for it, and it has been in memory anyway.
 */
public class FinishedResults {

	private record Held(ExecutionState state, long expires) {
	}

	private final Map<Long, Held> held = new LinkedHashMap<>(); // oldest first
	private final int maxStates;
	private final long maxChars;
	private final long maxAgeMillis;
	private final LongSupplier clock;
	private long chars;

	public FinishedResults(int maxStates, long maxChars, long maxAgeMillis) {
		this(maxStates, maxChars, maxAgeMillis, System::currentTimeMillis);
	}

	FinishedResults(int maxStates, long maxChars, long maxAgeMillis, LongSupplier clock) {
		this.maxStates = maxStates;
		this.maxChars = maxChars;
		this.maxAgeMillis = maxAgeMillis;
		this.clock = clock;
	}

	public synchronized void put(ExecutionState state) {
		removeExpired();
		Held previous = held.put(state.getId(), new Held(state, clock.getAsLong() + maxAgeMillis));
		chars += length(state) - (previous != null ? length(previous.state()) : 0);
		Iterator<Held> oldest = held.values().iterator();
		while (held.size() > 1 && (held.size() > maxStates || chars > maxChars)) {
			chars -= length(oldest.next().state());
			oldest.remove();
		}
	}

	private static long length(ExecutionState state) {
		return state.getData() != null ? state.getData().length() : 0;
	}

	/** The state of a finished execution, as long as it is held; null otherwise. */
	public synchronized ExecutionState get(Long id) {
		removeExpired();
		Held result = held.get(id);
		return result != null ? result.state() : null;
	}

	public synchronized void clear() {
		held.clear();
		chars = 0;
	}

	private void removeExpired() {
		long now = clock.getAsLong();
		Iterator<Held> oldest = held.values().iterator();
		while (oldest.hasNext()) {
			Held next = oldest.next();
			if (next.expires() > now) {
				return;
			}
			chars -= length(next.state());
			oldest.remove();
		}
	}
}
