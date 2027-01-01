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

package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IStateManager;
import com.proclos.etl.core.execution.StateManager;

/**
 * The state of a preview or test run holds its log lines (the {@code executionmessage} rows the UI polls). It used to be removed the moment
 * the run completed, so a fast run showed no log at all and a longer one lost its last lines.
 */
class JobRunnerTransientStateTest {

	private final IStateManager original = StateManager.getInstance();

	@AfterEach
	void restoreStateManager() {
		StateManager.setInstance(original);
	}

	private record Scheduled(Runnable task, long delay, TimeUnit unit) {
	}

	@Test
	void a_finished_previews_state_is_not_removed_immediately_but_after_a_retention_period() throws Exception {
		List<Scheduled> scheduled = new ArrayList<>();
		ScheduledExecutorService scheduler = (ScheduledExecutorService) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[] { ScheduledExecutorService.class }, (proxy, method, args) -> {
					if (method.getName().equals("schedule")) {
						scheduled.add(new Scheduled((Runnable) args[0], (Long) args[1], (TimeUnit) args[2]));
						return null;
					}
					throw new UnsupportedOperationException(method.getName());
				});
		List<ExecutionState> removed = new ArrayList<>();
		StateManager.setInstance((IStateManager) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { IStateManager.class }, (proxy, method, args) -> {
			if (method.getName().equals("remove")) {
				removed.add((ExecutionState) args[0]);
				return null;
			}
			throw new UnsupportedOperationException(method.getName());
		}));

		JobRunner runner = new JobRunner();
		Field field = JobRunner.class.getDeclaredField("executorService");
		field.setAccessible(true);
		field.set(runner, scheduler);
		ExecutionInfo info = new ExecutionInfo(new Locator());

		runner.scheduleTransientStateRemoval(info);

		assertEquals(1, scheduled.size());
		assertTrue(removed.isEmpty(), "nothing may be removed while the UI may still be reading the log");
		Scheduled removal = scheduled.get(0);
		assertEquals(TimeUnit.SECONDS.toSeconds(JobRunner.TRANSIENT_STATE_RETENTION_SECONDS), removal.unit().toSeconds(removal.delay()));
		assertTrue(JobRunner.TRANSIENT_STATE_RETENTION_SECONDS >= 30, "must comfortably exceed the UI's 1-2 s poll interval");

		removal.task().run();
		assertEquals(1, removed.size());
		assertNotNull(removed.get(0));
		assertTrue(removed.get(0) == info, "the state of that very run is the one removed");
	}
}
