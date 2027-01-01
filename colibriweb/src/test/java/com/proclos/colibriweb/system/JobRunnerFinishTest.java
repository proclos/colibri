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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.ExecutionState;

import jakarta.transaction.Transactional;

/**
 * The steps after a run. The cleanup used to run inside the bookkeeping's transaction: with 84,652 stores to drop it took longer than the
 * transaction may, so the bookkeeping was rolled back, and the mail about errors, which came after it, was never sent.
 */
class JobRunnerFinishTest {

	private final List<String> steps = new ArrayList<>();

	private void finish(boolean bookkeepingFails, boolean cleanupFails) {
		JobRunner runner = new JobRunner() {
			@Override
			protected Component postProcessExecution(JobDescriptor descriptor, ExecutionInfo info) {
				steps.add("bookkeeping");
				if (bookkeepingFails) {
					throw new IllegalStateException("bookkeeping");
				}
				return null;
			}

			@Override
			protected void mailOnError(JobDescriptor descriptor, ExecutionState state, Component component) {
				steps.add("mail");
			}
		};
		runner.finishExecution(new JobDescriptor(), new ExecutionInfo(new Locator()) {
			@Override
			public void doCleanUp() {
				steps.add("cleanup");
				if (cleanupFails) {
					throw new IllegalStateException("cleanup");
				}
			}
		});
	}

	@Test
	void the_cleanup_follows_the_bookkeeping_and_the_mail_follows_both() {
		finish(false, false);
		assertEquals(List.of("bookkeeping", "cleanup", "mail"), steps);
	}

	@Test
	void a_failed_bookkeeping_or_cleanup_does_not_stop_the_steps_after_it() {
		finish(true, true);
		assertEquals(List.of("bookkeeping", "cleanup", "mail"), steps);
	}

	@Test
	void only_the_bookkeeping_runs_in_a_transaction() throws Exception {
		assertTrue(JobRunner.class.getDeclaredMethod("postProcessExecution", JobDescriptor.class, ExecutionInfo.class).isAnnotationPresent(Transactional.class));
		assertFalse(JobRunner.class.getDeclaredMethod("finishExecution", JobDescriptor.class, ExecutionInfo.class).isAnnotationPresent(Transactional.class));
		assertFalse(JobRunner.class.isAnnotationPresent(Transactional.class), "the cleanup may take longer than a transaction");
	}
}
