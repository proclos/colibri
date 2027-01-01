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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.olap.OlapReadRegistry.Source;
import com.proclos.joc.OlapReadCancelledException;
import com.proclos.joc.ReadControl;

/**
 * The registry of running OLAP reads: one read per view and session (a newer one cancels the older), the end of a session cancels
 * its reads, an administrator's cancel, the list of stopped reads, and the time limit settings' format.
 */
class OlapReadRegistryTest {

    private final OlapReadRegistry registry = OlapReadRegistry.getInstance();

    @Test
    void aNewerReadOfTheSameViewAndSessionCancelsTheOlderOne() {
        try (OlapReadRegistry.Read first = registry.start(Source.VIEW, "u", "s1", "P", "V", "C", Duration.ofMinutes(2), "VIEW:1");
                OlapReadRegistry.Read otherSession = registry.start(Source.VIEW, "u", "s2", "P", "V", "C", Duration.ofMinutes(2), "VIEW:1");
                OlapReadRegistry.Read otherView = registry.start(Source.VIEW, "u", "s1", "P", "W", "C", Duration.ofMinutes(2), "VIEW:2")) {
            try (OlapReadRegistry.Read second = registry.start(Source.VIEW, "u", "s1", "P", "V", "C", Duration.ofMinutes(2), "VIEW:1")) {
                assertTrue(first.getControl().isCancelled());
                assertEquals(OlapReadRegistry.BY_NEWER_READ, first.getControl().getCancelledBy());
                assertFalse(second.getControl().isCancelled());
                assertFalse(otherSession.getControl().isCancelled(), "another session's read of the same view");
                assertFalse(otherView.getControl().isCancelled(), "another view of the same session");
            }
        }
    }

    @Test
    void theEndOfASessionCancelsItsReadsAndAClosedReadIsGone() {
        OlapReadRegistry.Read kept;
        try (OlapReadRegistry.Read a = registry.start(Source.DASHBOARD, "u", "ending", "P", "D / w1", "C", Duration.ofMinutes(2), "DASHBOARD:1");
                OlapReadRegistry.Read b = registry.start(Source.DASHBOARD, "u", "ending", "P", "D / w2", "C", Duration.ofMinutes(2), "DASHBOARD:2");
                OlapReadRegistry.Read other = registry.start(Source.DASHBOARD, "u", "staying", "P", "D / w1", "C", Duration.ofMinutes(2), "DASHBOARD:1")) {
            kept = other;
            registry.cancelSession("ending", OlapReadRegistry.BY_SESSION_END);
            assertTrue(a.getControl().isCancelled());
            assertTrue(b.getControl().isCancelled());
            assertFalse(other.getControl().isCancelled());
            assertTrue(registry.running().stream().anyMatch(r -> r.id() == other.getInfo().id()));
        }
        long id = kept.getInfo().id();
        assertTrue(registry.running().stream().noneMatch(r -> r.id() == id), "closed reads leave the registry");
        assertFalse(registry.cancel(id, OlapReadRegistry.BY_ADMINISTRATOR), "nothing to cancel any more");
    }

    @Test
    void anAdministratorsCancelRunsTheHookAndTheStopIsListed() {
        AtomicInteger hookRuns = new AtomicInteger();
        try (OlapReadRegistry.Read read = registry.start(Source.REST, "api", null, "P", "/data/query", "Cube", Duration.ofMinutes(4), null);
                ReadControl.Registration hook = read.getControl().onCancel(hookRuns::incrementAndGet)) {
            assertTrue(registry.cancel(read.getInfo().id(), OlapReadRegistry.BY_ADMINISTRATOR));
            assertEquals(1, hookRuns.get(), "the backend's hook stops the native read");
            OlapReadCancelledException e = assertThrows(OlapReadCancelledException.class, () -> read.getControl().check());
            assertFalse(e.timedOut());
            read.stopped(e);
            OlapReadRegistry.StoppedRead stopped = registry.stopped().get(0);
            assertEquals(read.getInfo().id(), stopped.read().id());
            assertEquals(OlapReadRegistry.BY_ADMINISTRATOR, stopped.cancelledBy());
            assertEquals("The query was cancelled by an administrator.", OlapReadRegistry.userMessage(e));
        }
    }

    @Test
    void aPassedLimitTimesTheReadOut() throws InterruptedException {
        try (OlapReadRegistry.Read read = registry.start(Source.VIEW, "u", "s", "P", "V", "C", Duration.ofMillis(1), "VIEW:9")) {
            Thread.sleep(5);
            OlapReadCancelledException e = assertThrows(OlapReadCancelledException.class, () -> read.getControl().check());
            assertTrue(e.timedOut());
            assertTrue(OlapReadRegistry.userMessage(e).startsWith("The query took longer than 0.0 s and was stopped."));
        }
        try (OlapReadRegistry.Read unlimited = registry.start(Source.VIEW, "u", "s", "P", "V", "C", Duration.ZERO, "VIEW:10")) {
            assertNull(unlimited.getInfo().limit());
            unlimited.getControl().check();
        }
    }

    @Test
    void theLimitSettingsTakeTheUsualDurationForms() {
        assertEquals(Duration.ofSeconds(120), OlapReadRegistry.parseDuration("120s"));
        assertEquals(Duration.ofSeconds(120), OlapReadRegistry.parseDuration("120"));
        assertEquals(Duration.ofMinutes(4), OlapReadRegistry.parseDuration("4m"));
        assertEquals(Duration.ofMinutes(2), OlapReadRegistry.parseDuration("PT2M"));
        assertEquals(Duration.ofMillis(500), OlapReadRegistry.parseDuration("500ms"));
        assertEquals(Duration.ZERO, OlapReadRegistry.parseDuration("0"));
        assertThrows(IllegalArgumentException.class, () -> OlapReadRegistry.parseDuration("soon"));
    }
}
