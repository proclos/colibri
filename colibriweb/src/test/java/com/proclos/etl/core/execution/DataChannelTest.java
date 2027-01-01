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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class DataChannelTest {

	@Test
	void rowsArriveInOrderWithTheEndMarkLast() {
		DataChannel channel = new DataChannel();
		assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
			Thread writer = Thread.ofPlatform().start(() -> {
				try {
					for (int i = 0; i < 5000; i++) {
						channel.put(List.of(i));
					}
					channel.put(null);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			for (int i = 0; i < 5000; i++) {
				assertEquals(List.of(i), channel.take().values());
			}
			assertNull(channel.take().values());
			writer.join();
		});
	}

	/** A slow reader must slow the writer down: rows must not pile up in memory. */
	@Test
	void aWriterWaitsForASlowReader() throws Exception {
		DataChannel channel = new DataChannel();
		AtomicInteger written = new AtomicInteger();
		Thread writer = Thread.ofPlatform().daemon().start(() -> {
			try {
				while (true) {
					channel.put(List.of(1));
					written.incrementAndGet();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		Thread.sleep(300);
		assertTrue(written.get() <= 1024, "rows ahead of the reader: " + written.get());
		writer.interrupt();
		writer.join(5000);
	}
}
