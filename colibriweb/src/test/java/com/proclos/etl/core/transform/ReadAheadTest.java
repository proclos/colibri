package com.proclos.etl.core.transform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * The read-ahead of ParallelTransformInputProcessor: rows in source order, and a computed row never waits for the
 * source (the Live service's leftovers: the last rows of a quiet system waited for its next message).
 */
class ReadAheadTest {

	private static final Integer END = Integer.MIN_VALUE;

	private static final class Slot {
		int input;
		int output;
	}

	/** The same work for three workers. */
	private static List<ReadAhead.Work<Slot>> three(ReadAhead.Work<Slot> work) {
		return List.of(work::run, work::run, work::run);
	}

	private static final List<ReadAhead.Work<Slot>> SQUARE = three(s -> {
		if (ThreadLocalRandom.current().nextInt(50) == 0) {
			Thread.sleep(1); // uneven work: later rows finish first
		}
		s.output = s.input * s.input;
	});
	private static final List<ReadAhead.Work<Slot>> QUICK = three(s -> s.output = s.input * s.input);

	/** A source that hands out what the test puts into it; END ends it, a failure fails it. */
	private static ReadAhead.Filler<Slot> from(BlockingQueue<Object> source) {
		return s -> {
			Object next = source.take();
			if (next instanceof Exception e) {
				throw e;
			}
			if (END.equals(next)) {
				return false;
			}
			s.input = (Integer) next;
			return true;
		};
	}

	private static boolean feederAlive(String name) {
		return Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("read-ahead " + name) && t.isAlive());
	}

	@Test
	void rowsComeInSourceOrderAndAllOfThem() throws Exception {
		int rows = 20_000;
		int[] next = { 0 };
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, s -> {
			if (next[0] == rows) {
				return false;
			}
			s.input = next[0]++;
			return true;
		}, SQUARE, "order")) {
			for (int i = 0; i < rows; i++) {
				Slot s = readAhead.take();
				assertEquals(i, s.input);
				assertEquals(i * i, s.output);
			}
			assertNull(readAhead.take());
			assertNull(readAhead.take());
		}
	}

	@Test
	void computedRowsDoNotWaitForTheNextInput() throws Exception {
		BlockingQueue<Object> source = new LinkedBlockingQueue<>();
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), SQUARE, "quiet")) {
			for (int message = 0; message < 3; message++) { // a few messages of 1, 2 and 5 rows, the source quiet after each
				int size = new int[] { 1, 2, 5 }[message];
				for (int i = 1; i <= size; i++) {
					source.add(message * 10 + i);
				}
				assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
					for (int i = 1; i <= size; i++) {
						Slot s = readAhead.take();
						assertEquals(s.input * s.input, s.output);
					}
				}, "a computed row waited for the source");
			}
			source.add(END);
			assertNull(readAhead.take());
		}
	}

	/** Quick work is handed over in blocks; a block that isn't full doesn't wait for the source either. */
	@Test
	void rowsOfABlockThatIsNotFullDoNotWait() throws Exception {
		BlockingQueue<Object> source = new LinkedBlockingQueue<>();
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), QUICK, "blocks")) {
			int next = 0;
			for (int size : new int[] { 5000, 1, 3, 5000, 70, 2 }) {
				for (int i = 0; i < size; i++) {
					source.add(next + i);
				}
				int first = next;
				assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
					for (int i = first; i < first + size; i++) {
						assertEquals(i * i, readAhead.take().output);
					}
				}, "a row waited for the source");
				next += size;
			}
			source.add(END);
			assertNull(readAhead.take());
		}
	}

	/** Slow work must not end up in one worker's block: here each worker waits until all three have a row. */
	@Test
	void slowRowsAreSharedByTheWorkers() throws Exception {
		CyclicBarrier all = new CyclicBarrier(3);
		BlockingQueue<Object> source = new LinkedBlockingQueue<>();
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), three(s -> {
			all.await(10, TimeUnit.SECONDS);
			Thread.sleep(2);
		}), "slow")) {
			for (int i = 0; i < 30; i++) {
				source.add(i);
			}
			source.add(END);
			for (int i = 0; i < 30; i++) {
				assertEquals(i, readAhead.take().input);
			}
			assertNull(readAhead.take());
		}
	}

	@Test
	void theRowsBeforeAFailureInABlockCome() throws Exception {
		int[] next = { 0 };
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, s -> {
			s.input = next[0]++;
			return true;
		}, three(s -> {
			if (s.input == 5000) {
				throw new IllegalArgumentException("function broke");
			}
		}), "failure in a block")) {
			for (int i = 0; i < 5000; i++) {
				assertEquals(i, readAhead.take().input);
			}
			assertEquals("function broke", assertThrows(ExecutionException.class, readAhead::take).getCause().getMessage());
			assertNull(readAhead.take());
		}
	}

	@Test
	void aSourceFailureComesAfterTheRowsBeforeIt() throws Exception {
		BlockingQueue<Object> source = new LinkedBlockingQueue<>(List.of(1, 2, new IllegalStateException("source broke")));
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), SQUARE, "source failure")) {
			readAhead.take();
			readAhead.take();
			assertEquals("source broke", assertThrows(IllegalStateException.class, readAhead::take).getMessage());
			assertNull(readAhead.take());
		}
	}

	@Test
	void aWorkFailureIsThrownForItsRow() throws Exception {
		BlockingQueue<Object> source = new LinkedBlockingQueue<>(List.of(1, 2, 3, END));
		IllegalArgumentException failure = new IllegalArgumentException("function broke");
		try (ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), three(s -> {
			if (s.input == 2) {
				throw failure;
			}
		}), "work failure")) {
			assertEquals(1, readAhead.take().input);
			assertSame(failure, assertThrows(ExecutionException.class, readAhead::take).getCause());
		}
	}

	@Test
	void closeEndsAFeederWaitingForTheSource() throws Exception {
		BlockingQueue<Object> source = new LinkedBlockingQueue<>(List.of(1));
		ReadAhead<Slot> readAhead = new ReadAhead<>(Slot::new, from(source), SQUARE, "close");
		readAhead.take();
		assertTrue(feederAlive("close")); // waits in source.take()
		readAhead.close();
		long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (feederAlive("close") && System.nanoTime() < until) {
			Thread.sleep(10);
		}
		assertTrue(!feederAlive("close"), "the feeder still runs after close");
	}
}
