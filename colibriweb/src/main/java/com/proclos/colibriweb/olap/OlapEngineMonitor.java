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

package com.proclos.colibriweb.olap;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.ToLongFunction;

import com.proclos.joc.IConnection;
import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.logging.Log;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Reads the OLAP engine's statistics ({@link OlapEngineStatistics}) every {@value #INTERVAL_SECONDS} seconds and keeps
 * the last {@value #HISTORY} readings, so the OLAP explorer's monitoring has a history from the start, the same for
 * every viewer. A reading costs a few milliseconds (it walks the loaded databases' dimensions and cubes). Rates (calls
 * and cells per second, average time per call) come from the last two readings, as in fluxoterm's stats view. Nothing
 * is read for a connector without statistics (legacy Palo). Each reading also takes the JVM's own memory figures
 * ({@link JvmMemory}), so the process memory the engine reports can be split into Java and native at the same moment.
 */
@ApplicationScoped
public class OlapEngineMonitor {

	public static final int INTERVAL_SECONDS = 5;
	/** 10 minutes. */
	public static final int HISTORY = 120;

	/** One reading: when, the latest statistics and the JVM's memory at that moment. */
	public record Sample(long at, OlapEngineStatistics stats, JvmMemory jvm) {
	}

	/**
	 * The JVM's memory ({@link MemoryMXBean}): the heap in use and committed, and the committed non-heap areas (class
	 * metadata, compiled code). Thread stacks and the garbage collector's own data are in neither.
	 */
	public record JvmMemory(long heapUsed, long heapCommitted, long nonHeapCommitted) {

		static JvmMemory now() {
			MemoryMXBean bean = ManagementFactory.getMemoryMXBean();
			return new JvmMemory(bean.getHeapMemoryUsage().getUsed(), bean.getHeapMemoryUsage().getCommitted(),
					bean.getNonHeapMemoryUsage().getCommitted());
		}

		/**
		 * What of the process's resident memory is neither Java heap nor JVM non-heap: the embedded engine, plus thread
		 * stacks and the collector's data. An estimate (committed heap need not all be resident); null without the
		 * process's figure.
		 */
		public Long nativeBytes(Long rssBytes) {
			return rssBytes == null ? null : Math.max(0L, rssBytes - heapCommitted - nonHeapCommitted);
		}
	}

	/** Per second between the last two readings; {@code avgMillis} null without calls. */
	public record Rate(double callsPerSecond, double cellsPerSecond, Double avgMillis) {
	}

	private final Deque<Sample> history = new ArrayDeque<>();
	private ScheduledExecutorService sampler;

	void onStart(@Observes StartupEvent event) {
		sampler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "olap-engine-monitor");
			t.setDaemon(true);
			return t;
		});
		sampler.scheduleWithFixedDelay(this::sample, INTERVAL_SECONDS, INTERVAL_SECONDS, TimeUnit.SECONDS);
	}

	void onStop(@Observes ShutdownEvent event) {
		if (sampler != null) {
			sampler.shutdownNow();
		}
	}

	/** Takes a reading now (the sampler's task; also called when the explorer needs one before the first tick). */
	public void sample() {
		try {
			IConnection connection = ConnectionManager.getInstance().getConnection(null);
			OlapEngineStatistics stats = connection == null ? null : OlapEngineStatistics.parse(connection.getEngineStatistics());
			if (stats == null) {
				return;
			}
			synchronized (history) {
				Sample last = history.peekLast();
				// a restarted engine (Reboot OLAP) starts its counters over: so does the history
				if (last != null && last.stats().activity().read().calls() > stats.activity().read().calls()) {
					history.clear();
				}
				history.addLast(new Sample(System.currentTimeMillis(), stats, JvmMemory.now()));
				while (history.size() > HISTORY) {
					history.removeFirst();
				}
			}
		} catch (Exception e) {
			Log.debug("OLAP engine statistics not read: " + e.getMessage());
		}
	}

	/** The latest statistics, or null (no engine with statistics, or no reading yet). */
	public OlapEngineStatistics latest() {
		boolean empty;
		synchronized (history) {
			empty = history.isEmpty();
		}
		if (empty) {
			sample(); // first use before the first tick
		}
		synchronized (history) {
			Sample last = history.peekLast();
			return last == null ? null : last.stats();
		}
	}

	/** The JVM's memory of the latest reading, or null (no reading yet). */
	public JvmMemory latestJvm() {
		synchronized (history) {
			Sample last = history.peekLast();
			return last == null ? null : last.jvm();
		}
	}

	public List<Sample> history() {
		synchronized (history) {
			return new ArrayList<>(history);
		}
	}

	/** Reads, writes or structure changes ({@code read}, {@code write}, {@code structure}) per second. */
	public Rate rate(String kind) {
		Sample a, b;
		synchronized (history) {
			if (history.size() < 2) {
				return null;
			}
			var newestFirst = history.descendingIterator();
			b = newestFirst.next();
			a = newestFirst.next();
		}
		OlapEngineStatistics.Kind ka = kind(a.stats(), kind), kb = kind(b.stats(), kind);
		double seconds = (b.at() - a.at()) / 1000.0;
		if (seconds <= 0 || kb.calls() < ka.calls()) {
			return null;
		}
		long calls = kb.calls() - ka.calls();
		return new Rate(calls / seconds, (kb.cells() - ka.cells()) / seconds, calls == 0 ? null : (kb.busyMicros() - ka.busyMicros()) / 1000.0 / calls);
	}

	/** The calls per interval of one kind over the history, for a trend line. */
	public List<Long> callSeries(String kind) {
		List<Sample> h = history();
		List<Long> result = new ArrayList<>();
		for (int i = 1; i < h.size(); i++) {
			result.add(Math.max(0, kind(h.get(i).stats(), kind).calls() - kind(h.get(i - 1).stats(), kind).calls()));
		}
		return result;
	}

	/** The process's resident memory over the history. */
	public List<Long> rssSeries() {
		return memorySeries(m -> m.rssBytes() == null ? 0L : m.rssBytes());
	}

	/** The estimated memory of all cells over the history. */
	public List<Long> dataSeries() {
		return memorySeries(OlapEngineStatistics.Memory::dataBytes);
	}

	private List<Long> memorySeries(ToLongFunction<OlapEngineStatistics.Memory> value) {
		List<Long> result = new ArrayList<>();
		for (Sample s : history()) {
			OlapEngineStatistics.Memory m = s.stats().engine().memory();
			result.add(m == null ? 0L : value.applyAsLong(m));
		}
		return result;
	}

	/**
	 * An SVG polyline's {@code points} for a series in a {@code width} x {@code height} box: the oldest value at the
	 * left, scaled to the series' maximum. Empty for fewer than two values.
	 */
	public static String sparkline(List<Long> series, int width, int height) {
		if (series == null || series.size() < 2) {
			return "";
		}
		long max = Math.max(1, series.stream().mapToLong(Long::longValue).max().orElse(1));
		StringBuilder points = new StringBuilder();
		double step = (double) width / (HISTORY - 1);
		double x = width - step * (series.size() - 1); // the newest value at the right edge, a short history from there
		for (Long v : series) {
			double y = height - (double) v / max * (height - 2) - 1;
			points.append(String.format(java.util.Locale.ROOT, "%.1f,%.1f ", Math.max(0, x), y));
			x += step;
		}
		return points.toString().trim();
	}

	private static OlapEngineStatistics.Kind kind(OlapEngineStatistics s, String kind) {
		return switch (kind) {
			case "write" -> s.activity().write();
			case "structure" -> s.activity().structure();
			default -> s.activity().read();
		};
	}
}
