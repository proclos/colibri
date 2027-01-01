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

package com.proclos.etl.core.source.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.TreeSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;

/** Rows of several sources as they arrive: none is lost, and nobody waits for a reader that is gone. */
@Timeout(60)
class StreamUnionProcessorTest {

	/** Rows 0 to count - 1; failing instead of the row "failAt". */
	private static IProcessor source(int count, int failAt, AtomicInteger read) throws ComponentRuntimeException {
		Row row = new Row();
		row.addColumn(new Column("value"));
		Processor p = new Processor() {
			private int next = 0;

			@Override
			protected boolean fillRow(Row target) throws Exception {
				if (next == failAt) {
					throw new ComponentRuntimeException("the source is gone");
				}
				if (next == count) {
					return false;
				}
				read.incrementAndGet();
				target.getColumn(0).setValue(next++);
				return true;
			}

			@Override
			protected Row getRow() {
				return row;
			}

			@Override
			protected void init() {
				// nothing to prepare
			}

			@Override
			protected void cleanUp() {
				// nothing to release
			}
		};
		p.initialize();
		return p;
	}

	private static IProcessor union(IProcessorsProvider provider) throws ComponentRuntimeException {
		IProcessor union = StreamUnionProcessor.getInstance(provider);
		union.initialize();
		return union;
	}

	private static int count(IProcessor union) throws ComponentRuntimeException {
		int rows = 0;
		while (union.next() != null) {
			rows++;
		}
		return rows;
	}

	@Test
	void everyRowOfEverySource() throws Exception {
		for (int run = 0; run < 300; run++) { // short sources: one may end before the next is started
			List<IProcessor> sources = new ArrayList<>();
			for (int i = 0; i < 20; i++) {
				sources.add(source(i % 3, -1, new AtomicInteger()));
			}
			assertEquals(19, count(union(new ListProcessorsProvider(sources))), "run " + run);
		}
	}

	@Test
	void sourcesThatComeLateAndAProviderThatEndsWhileAskedForOne() throws Exception {
		Queue<IProcessor> waiting = new ConcurrentLinkedQueue<>();
		waiting.add(source(2, -1, new AtomicInteger()));
		AtomicInteger asked = new AtomicInteger();
		IProcessorsProvider provider = new IProcessorsProvider() {
			@Override
			public int size() {
				return waiting.size();
			}

			@Override
			public boolean hasNext() {
				return true; // "maybe": a loop that still runs
			}

			@Override
			public IProcessor next() throws ComponentRuntimeException {
				int n = asked.getAndIncrement();
				if (n == 0) {
					return waiting.poll();
				}
				try {
					Thread.sleep(50); // the sources before have ended by now
				} catch (InterruptedException e) {
					throw new ComponentRuntimeException(e);
				}
				return n < 4 ? source(3, -1, new AtomicInteger()) : null; // the loop has ended
			}

			@Override
			public Queue<IProcessor> getAvailable() {
				return waiting;
			}
		};
		assertEquals(2 + 3 * 3, count(union(provider)));
	}

	@Test
	void aFailedSourceFailsTheUnion() throws Exception {
		IProcessor union = union(new ListProcessorsProvider(List.of(source(5, -1, new AtomicInteger()), source(5, 3, new AtomicInteger()))));
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class, () -> count(union));
		assertTrue(e.getMessage().contains("the source is gone"), e.getMessage());
	}

	@Test
	void sourcesEndWhenTheUnionIsClosedEarly() throws Exception {
		AtomicInteger read = new AtomicInteger();
		IProcessor union = union(new ListProcessorsProvider(List.of(source(1_000_000, -1, read))));
		union.next();
		while (read.get() < 10_000) { // the queue is full, the source waits
			TimeUnit.MILLISECONDS.sleep(5);
		}
		union.close();
		TimeUnit.MILLISECONDS.sleep(500);
		int afterClose = read.get();
		TimeUnit.MILLISECONDS.sleep(300);
		assertEquals(afterClose, read.get());
		assertTrue(afterClose < 1_000_000, "read on to the end: " + afterClose);
	}

	@Test
	void columnsAreMatchedByName() throws Exception {
		List<IProcessor> sources = List.of(new Rows("a,b", new Object[] { "a1", "b1" }), new Rows("b,a", new Object[] { "b2", "a2" }),
				new Rows("b", new Object[] { "b3" }), new Rows("other", new Object[] { "o4" }));
		IProcessor union = union(new ListProcessorsProvider(sources));
		assertEquals("a,b,other", String.join(",", union.current().getColumnNames()));
		Set<String> rows = new TreeSet<>();
		for (Row row = union.next(); row != null; row = union.next()) {
			rows.add(row.getColumn("a").getValue() + "|" + row.getColumn("b").getValue() + "|" + row.getColumn("other").getValue());
		}
		assertEquals(Set.of("a1|b1|null", "a2|b2|null", "null|b3|null", "null|null|o4"), rows);
	}

	@Test
	void aLateSourceWithAnotherNameIsReadByPosition() throws Exception {
		Queue<IProcessor> waiting = new ConcurrentLinkedQueue<>(List.of(new Rows("a,b", new Object[] { "a1", "b1" })));
		Queue<IProcessor> late = new ConcurrentLinkedQueue<>(List.of(waiting.peek(), new Rows("a,renamed", new Object[] { "a2", "b2" })));
		IProcessor union = union(new IProcessorsProvider() {
			@Override
			public int size() {
				return waiting.size();
			}

			@Override
			public boolean hasNext() {
				return !late.isEmpty();
			}

			@Override
			public IProcessor next() {
				return late.poll();
			}

			@Override
			public Queue<IProcessor> getAvailable() {
				return waiting;
			}
		});
		Set<String> rows = new TreeSet<>();
		for (Row row = union.next(); row != null; row = union.next()) {
			rows.add(row.getColumn("a").getValue() + "|" + row.getColumn("b").getValue());
		}
		assertEquals(Set.of("a1|b1", "a2|b2"), rows);
	}
}
