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

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.impl.TransientStateManager;

class FinishedResultsTest {

	private final TransientStateManager states = new TransientStateManager();
	private final AtomicLong now = new AtomicLong(1000);
	private final FinishedResults results = new FinishedResults(3, 1000, 100, now::get);

	private ExecutionState state() throws Exception {
		return states.provideState(ExecutionTypes.DATA, Locator.parse("project.transforms.t"));
	}

	/** The log exporter looked a state up and so took the result away from the REST request waiting for it. */
	@Test
	void readingDoesNotRemove() throws Exception {
		ExecutionState state = state();
		results.put(state);
		assertSame(state, results.get(state.getId()));
		assertSame(state, results.get(state.getId()));
	}

	@Test
	void theOldestGoesAtTheLimit() throws Exception {
		ExecutionState first = state();
		ExecutionState second = state();
		results.put(first);
		results.put(second);
		results.put(state());
		results.put(state());
		assertNull(results.get(first.getId()));
		assertSame(second, results.get(second.getId()));
	}

	@Test
	void aStateGoesAtItsAge() throws Exception {
		ExecutionState first = state();
		results.put(first);
		now.addAndGet(60);
		ExecutionState second = state();
		results.put(second);
		now.addAndGet(40);
		assertNull(results.get(first.getId()));
		assertSame(second, results.get(second.getId()));
		now.addAndGet(60);
		assertNull(results.get(second.getId()));
	}

	private ExecutionState state(int chars) throws Exception {
		ExecutionState state = state();
		state.setData("x".repeat(chars));
		return state;
	}

	@Test
	void theOldestGoesWhenTheDataExceedsTheLimit() throws Exception {
		ExecutionState first = state(400);
		ExecutionState second = state(400);
		ExecutionState third = state(400);
		results.put(first);
		results.put(second);
		assertSame(first, results.get(first.getId()));
		results.put(third);
		assertNull(results.get(first.getId()));
		assertSame(second, results.get(second.getId()));
		assertSame(third, results.get(third.getId()));
	}

	/** Its requester is waiting for it. */
	@Test
	void theNewestStaysHoweverLarge() throws Exception {
		ExecutionState small = state(10);
		ExecutionState huge = state(5000);
		results.put(small);
		results.put(huge);
		assertNull(results.get(small.getId()));
		assertSame(huge, results.get(huge.getId()));
		ExecutionState next = state(10);
		results.put(next);
		assertNull(results.get(huge.getId()));
		assertSame(next, results.get(next.getId()));
	}

	@Test
	void expiredDataNoLongerCounts() throws Exception {
		results.put(state(900));
		now.addAndGet(200);
		ExecutionState next = state(900);
		ExecutionState last = state(50);
		results.put(next);
		results.put(last);
		assertSame(next, results.get(next.getId()));
		assertSame(last, results.get(last.getId()));
	}

	@Test
	void anUnknownIdIsNull() {
		assertNull(results.get(42L));
	}
}
