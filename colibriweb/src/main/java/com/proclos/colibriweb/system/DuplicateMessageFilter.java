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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Filter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.LogContext;

import com.proclos.etl.core.execution.Executor;

import io.opentelemetry.api.baggage.Baggage;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Suppresses repeated identical ETL execution log messages (same execution + locator + text) at the JBoss LogManager level. Installed on every
 * {@link Handler} attached to the root {@link org.jboss.logmanager.Logger} - console output and the OTel log bridge that feeds
 * {@link ExecutionLogInterceptor}/{@link ExecutionLogRecordExporter} both hang off handlers there, so this one filter instance covers both,
 * without needing log4j2-core (deliberately not on this project's runtime classpath; see {@code log4j2-jboss-logmanager}). Deliberately NOT
 * installed on the root {@link org.jboss.logmanager.Logger} itself: a {@link Filter} set on a logger is only ever consulted for calls made
 * directly through that exact logger instance - unlike handlers, it does not cascade down to child loggers (e.g. one named after the class doing
 * the actual logging), so a root-logger filter would silently never run for ordinary application code.
 *
 * Scoped to execution context via {@link Baggage#current()}: log records with no {@link Executor#EXECUTION_ID} baggage entry (i.e. anything
 * outside an ETL job execution - HTTP requests, framework logs, admin actions) pass through untouched.
 */
@ApplicationScoped
public class DuplicateMessageFilter implements Filter {

    private static final int CACHE_SIZE_PER_LEVEL = 100;

    private final Map<Level, Map<Long, Boolean>> seenByLevel = new ConcurrentHashMap<>();

    void onStart(@Observes StartupEvent ev) {
        // Filters do not cascade down the logger hierarchy the way levels/handlers do: Logger.log() only ever
        // consults the filter set on the exact logger instance a call was made through (e.g. "...job.Groovy"),
        // never an ancestor's. Handlers DO cascade - every record reaches them regardless of originating logger -
        // so the filter has to be attached to each handler on the root logger, not the root logger itself.
        for (Handler handler : LogContext.getLogContext().getLogger("").getHandlers()) {
            handler.setFilter(this);
        }
    }

    @Override
    public boolean isLoggable(LogRecord record) {
        Baggage baggage = Baggage.current();
        String executionId = baggage.getEntryValue(Executor.EXECUTION_ID);
        if (executionId == null) {
            return true;
        }
        String locator = baggage.getEntryValue(Executor.LOCATOR);
        long key = hash(executionId, locator, record.getMessage());
        Map<Long, Boolean> seen = seenByLevel.computeIfAbsent(record.getLevel(), l -> new BoundedCache());
        synchronized (seen) {
            return seen.put(key, Boolean.TRUE) == null;
        }
    }

    /** Combines all identifying data into one hash rather than retaining the (potentially large) message text itself. */
    private static long hash(String executionId, String locator, String message) {
        long h = 1125899906842597L;
        h = 31 * h + (executionId != null ? executionId.hashCode() : 0);
        h = 31 * h + (locator != null ? locator.hashCode() : 0);
        h = 31 * h + (message != null ? message.hashCode() : 0);
        return h;
    }

    /** FIFO-capped map: once full, inserting a new key evicts the oldest one. Not thread-safe on its own - callers must synchronize. */
    private static final class BoundedCache extends LinkedHashMap<Long, Boolean> {

        private BoundedCache() {
            super(16, 0.75f, false);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
            return size() > CACHE_SIZE_PER_LEVEL;
        }
    }
}
