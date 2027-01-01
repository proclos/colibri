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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Tasks of the CPU pool that wait for tasks of the same pool, as parallel jobs within parallel jobs do. */
@Timeout(60)
class CpuPoolTest {

	private static int nested(int depth) {
		if (depth == 0) {
			return 1;
		}
		List<Future<Integer>> children = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			children.add(Executor.getCpuPool().submit(() -> nested(depth - 1)));
		}
		int[] sum = { 0 };
		Executor.whileWaiting(() -> {
			for (Future<Integer> child : children) {
				try {
					sum[0] += child.get();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}
		});
		return sum[0];
	}

	@Test
	void everyThreadWaitingDoesNotStopThePool() throws Exception {
		ThreadPoolExecutor pool = (ThreadPoolExecutor) Executor.getCpuPool();
		int size = pool.getMaximumPoolSize();
		List<Future<Integer>> jobs = new ArrayList<>();
		for (int i = 0; i < size * 2; i++) { // more than there are threads
			jobs.add(pool.submit(() -> nested(3)));
		}
		for (Future<Integer> job : jobs) {
			assertEquals(27, job.get(50, TimeUnit.SECONDS));
		}
		assertEquals(size, pool.getMaximumPoolSize());
		assertEquals(size, pool.getCorePoolSize());
	}
}
