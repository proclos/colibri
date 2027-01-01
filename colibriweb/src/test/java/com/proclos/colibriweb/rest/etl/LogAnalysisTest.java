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

package com.proclos.colibriweb.rest.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class LogAnalysisTest {

	private static final Instant T0 = Instant.parse("2026-12-01T01:00:00Z");

	private static List<LogAnalysis.Message> log(int missing, boolean newError) {
		List<LogAnalysis.Message> m = new ArrayList<>();
		long id = 1;
		m.add(new LogAnalysis.Message(id++, T0, "INFO", "P.loads.Fakten", "Start of load Fakten"));
		for (int i = 0; i < missing; i++) {
			m.add(new LogAnalysis.Message(id++, T0.plusSeconds(i), "WARN", "P.loads.Fakten", "Element 'E" + i + "' not found in dimension Event, row " + (100 + i)));
		}
		m.add(new LogAnalysis.Message(id++, T0.plusSeconds(500), "INFO", "P.loads.Event", "Opened connection to db 12"));
		m.add(new LogAnalysis.Message(id++, T0.plusSeconds(501), "INFO", "P.loads.Event", "Reading 4711 rows"));
		if (newError) {
			m.add(new LogAnalysis.Message(id++, T0.plusSeconds(502), "ERROR", "P.loads.Event", "Connection reset after 30000 ms"));
		}
		return m;
	}

	@Test
	void patterns() {
		assertEquals("Element '…' not found in dimension Event, row #", LogAnalysis.pattern("Element 'X-1' not found in dimension Event, row 17"));
		assertEquals("execution # took # s", LogAnalysis.pattern("execution 43704 took 1.5 s"));
		assertEquals("job # done", LogAnalysis.pattern("job 3f2a9c4e1b7d8a90c3d2 done"));
	}

	@Test
	void groupsStepsAndContext() {
		List<LogAnalysis.Step> steps = List.of(new LogAnalysis.Step("P.loads.Fakten", 125_000.0, 1000L, 990L), new LogAnalysis.Step("P.loads.Event", 800.0, 5L, 5L));
		String out = LogAnalysis.report(log(1284, true), true, steps, "WARN", null, null);
		assertTrue(out.contains("1288 messages: 1 ERROR, 1284 WARN, 3 INFO, 0 DEBUG."), out);
		assertTrue(out.contains("- ERROR ×1: Connection reset after # ms"), out);
		assertTrue(out.contains("- WARN ×1284: Element '…' not found in dimension Event, row #"), out);
		assertTrue(out.contains("e.g. Element 'E0' not found in dimension Event, row 100"), out);
		assertTrue(out.indexOf("P.loads.Fakten | 2 min 5 s | 1000 → 990 | 0 | 1284 | 1") < out.indexOf("P.loads.Event | 800 ms"), out);
		// the messages of the same step before the error
		assertTrue(out.contains("## Before the errors"), out);
		assertTrue(out.contains("INFO Reading 4711 rows"), out);
	}

	@Test
	void againstBaseline() {
		var baseline = LogAnalysis.groups(log(10, false), "WARN");
		String out = LogAnalysis.report(log(1284, true), true, List.of(), "WARN", baseline, "the last run without errors (1, …)");
		assertTrue(out.contains("New:\n- ERROR ×1: Connection reset after # ms"), out);
		assertTrue(out.contains("Much more or fewer:\n- WARN Element '…' not found in dimension Event, row #: 10 → 1284"), out);
		out = LogAnalysis.report(log(11, false), true, List.of(), "WARN", baseline, "the last run without errors (1, …)");
		assertTrue(out.contains("The same patterns in about the same numbers."), out);
		assertFalse(out.contains("New:"), out);
	}

	@Test
	void durations() {
		assertEquals("800 ms", LogAnalysis.duration(800.0));
		assertEquals("12 s", LogAnalysis.duration(12_000.0));
		assertEquals("4 min 2 s", LogAnalysis.duration(242_000.0));
		assertEquals("1 h 1 min", LogAnalysis.duration(3_660_000.0));
	}

	@Test
	void timesInUtc() {
		assertEquals("20:31:29", LogAnalysis.time(Instant.parse("2026-12-01T20:31:29Z")));
		assertEquals("?", LogAnalysis.time(null));
	}
}
