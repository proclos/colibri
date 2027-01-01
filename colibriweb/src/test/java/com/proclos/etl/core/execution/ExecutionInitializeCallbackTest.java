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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ResultCodes.Codes;

/**
 * An {@link Execution} must not initialize its executable in the constructor: callers (preview, test and execute buttons, the REST data
 * endpoint) register per-run settings -- notably {@code sample}, the line limit -- through {@link Execution#setInitializeCallback}
 * <i>after</i> creating the execution and before running it, and the callback only takes effect if the executable is initialized later.
 * (It was initialized eagerly, so the callback never ran and previews read their whole source.)
 */
class ExecutionInitializeCallbackTest {

	private static Execution newExecution() throws Exception {
		// a locator that cannot be resolved: eager initialization would fail right here
		return new Execution(ExecutionTypes.STANDARD, Locator.parse("NoSuchProject.sources.NoSuchSource"), new Properties(), new Properties(), null, "tester");
	}

	@Test
	void creating_an_execution_does_not_initialize_its_executable() throws Exception {
		Execution execution = newExecution(); // would have thrown when the constructor initialized the executable
		assertNotNull(execution.getExecutionState());
		assertNull(execution.getInitializeCallback());
	}

	@Test
	void a_created_but_not_yet_started_execution_is_not_finished() throws Exception {
		Execution execution = newExecution();
		assertFalse(execution.isFinished(), "it has no executable yet, but it has not run either: it must count as unfinished (stop, unfinished lists)");
	}

	@Test
	void registering_a_callback_only_stores_it_the_executable_is_initialized_later() throws Exception {
		Execution execution = newExecution();
		AtomicInteger calls = new AtomicInteger();
		Consumer<IExecutable> callback = e -> calls.incrementAndGet();

		execution.setInitializeCallback(callback);

		assertSame(callback, execution.getInitializeCallback());
		assertEquals(0, calls.get(), "nothing to apply it to yet");
	}

	@Test
	void initialization_happens_on_first_use_and_a_failure_then_surfaces_there_and_marks_the_execution_invalid() throws Exception {
		Execution execution = newExecution();
		assertThrows(ExecutionException.class, execution::getExecutable, "the unresolvable locator now fails on first use, not at creation");
		assertEquals(Codes.statusInvalid, execution.getExecutionState().getStatus());
		assertNull(execution.getExecutable(), "an invalid execution is not initialized again");
		assertTrue(!execution.isFinished(), "and it has not been cleaned up either");
	}
}
