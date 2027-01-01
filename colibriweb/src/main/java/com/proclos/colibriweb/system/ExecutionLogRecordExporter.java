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

import java.io.StringReader;
import java.io.StringWriter;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;

import io.agroal.api.AgroalDataSource;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.quarkus.runtime.ShutdownEvent;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;
import jakarta.inject.Inject;

/**
 * OTel LogRecordExporter that filters ETL execution log records by the per-execution {@link Executor#EXECUTION_LOG_THRESHOLD} baggage entry
 * (stamped onto the record's attributes by {@link ExecutionLogInterceptor}) and bulk-persists the survivors into the {@code executionmessage}
 * table via Postgres {@code COPY} (one short-lived COPY per export batch, so rows stay queryable within the batch interval instead of only after
 * an execution finishes). Physical column names are discovered from the database rather than assumed, since Hibernate's naming strategy is not
 * hardcoded anywhere else in this class.
 */
@ApplicationScoped
public class ExecutionLogRecordExporter implements LogRecordExporter {

    private static final Logger log = LogManager.getLogger(ExecutionLogRecordExporter.class);

    private static final AttributeKey<String> EXECUTION_ID_ATTRIBUTE = AttributeKey.stringKey(Executor.EXECUTION_ID);
    private static final AttributeKey<String> LOCATOR_ATTRIBUTE = AttributeKey.stringKey(Executor.LOCATOR);
    private static final AttributeKey<String> FAILURE_HANDLED_ATTRIBUTE = AttributeKey.stringKey(Executor.FAILURE_HANDLED);
    private static final AttributeKey<String> LOG_THRESHOLD_ATTRIBUTE = AttributeKey.stringKey(Executor.EXECUTION_LOG_THRESHOLD);
    private static final AttributeKey<String> VARIABLES_ATTRIBUTE = AttributeKey.stringKey(Executor.EXECUTION_VARIABLES);

    private static final String TABLE = "executionmessage";
    private static final String SEQUENCE = "executionmessage_seq";

    // Matches the pre-OTel log4j2 layout ("%d %5p : %m%n") that ExecutionMessage.getRawMessage() strips back off via indexOf(" : ") - restoring
    // this format (rather than storing the raw body alone) fixes both the truncated "Message" grid column and gives the live log tail a
    // readable timestamp+level prefix for free, since it displays getMessage() (this formatted string), not getRawMessage().
    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss,SSS").withZone(ZoneId.systemDefault());

    @Inject
    AgroalDataSource dataSource;

    private volatile List<String> columns;

    /** Set once the application is shutting down - from then on the datasource (and, in dev mode, its classloader) may already be gone. */
    private volatile boolean stopped;

    /**
     * Drains the pending batch while the datasource is still usable, then stops persisting. OTel's {@code BatchLogRecordProcessor} does its own
     * final flush only when the SDK is shut down, which happens after Quarkus has already torn down Arc and Agroal - an export at that point
     * makes the datasource client proxy try to recreate its bean and fails with a {@code ClassNotFoundException} ("Error Occurred After
     * Shutdown"). Runs late (after {@link TaskController}'s default-priority shutdown observers) so that messages logged while running
     * executions are being stopped still make it into this last flush.
     */
    void onStop(@Observes @Priority(Interceptor.Priority.LIBRARY_AFTER) ShutdownEvent ev) {
        ExecutionLogInterceptor.flush();
        stopped = true;
    }

    @Override
    public CompletableResultCode export(Collection<LogRecordData> records) {
        List<Map<String, Object>> rows = new ArrayList<>(records.size());
        for (LogRecordData record : records) {
            try {
                Long execId = extractExecutionId(record);
                if (execId == null || isBelowThreshold(record)) {
                    continue;
                }
                Map<String, Object> row = toRow(record, execId);
                if (row != null) {
                    rows.add(row);
                }
                updateCounters(execId, record);
            } catch (Exception e) {
                log.warn("Failed to process execution log record: " + e.getMessage(), e);
            }
        }
        if (!rows.isEmpty()) {
            if (stopped) {
                log.warn("Dropped " + rows.size() + " execution log message(s) emitted after shutdown.");
            } else {
                persistRows(rows);
            }
        }
        return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode flush() {
        return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode shutdown() {
        return CompletableResultCode.ofSuccess();
    }

    private Long extractExecutionId(LogRecordData record) {
        String raw = record.getAttributes().get(EXECUTION_ID_ATTRIBUTE);
        if (raw == null)
            return null;
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Compares the record's OTel severity against the per-execution log threshold (a log4j {@link Level} name, e.g. "WARN") set in baggage by
     * job/script components and copied onto the record by {@link ExecutionLogInterceptor}. Records below threshold are dropped here - this is
     * the only place in the pipeline that can actually stop a record from being persisted, since OTel fans a record out to every registered
     * {@code LogRecordProcessor} independently and none of them can veto another's export.
     */
    private boolean isBelowThreshold(LogRecordData record) {
        String thresholdName = record.getAttributes().get(LOG_THRESHOLD_ATTRIBUTE);
        Severity recordSeverity = record.getSeverity();
        if (thresholdName == null || recordSeverity == null) {
            return false;
        }
        Severity threshold = toSeverity(thresholdName);
        return threshold != null && recordSeverity.getSeverityNumber() < threshold.getSeverityNumber();
    }

    private Severity toSeverity(String log4jLevelName) {
        try {
            // log4j's base level names (TRACE/DEBUG/INFO/WARN/ERROR/FATAL) match OTel Severity's base constants exactly.
            return Severity.valueOf(log4jLevelName.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null; // ALL, OFF, or unrecognized -> no filtering
        }
    }

    private void updateCounters(Long execId, LogRecordData record) {
        try {
            ExecutionState state = Executor.getInstance().getExecutionState(execId, false);
            if (state == null)
                return;
            Severity sev = record.getSeverity();
            if (sev == null)
                return;
            int sevNum = sev.getSeverityNumber();
            if (sevNum >= Severity.ERROR.getSeverityNumber()) {
                state.addErrors(1);
                if (record.getAttributes().get(FAILURE_HANDLED_ATTRIBUTE) == null) { // else its run has been told, which need not be this one
                    state.setFailed(true);
                }
                if (state.getFirstErrorMessage() == null || state.getFirstErrorMessage().isBlank()) {
                    // the run's reason: an ERROR line fails the run, and before, only an exception that ended the run
                    // set this (34 of 41 failed runs on stage showed none, error-handling-and-messages.md step 1)
                    state.setFirstErrorMessage(firstLine(record));
                }
            } else if (sevNum >= Severity.WARN.getSeverityNumber()) {
                state.addWarnings(1);
            } else if (sevNum >= Severity.INFO.getSeverityNumber()) {
                state.addInfos(1);
            }
        } catch (ExecutionException e) {
            // expected: this record was emitted right as the execution finished, and the batch export (running
            // asynchronously, on its own delay) caught up only after the execution's state was already torn down
            // (in-memory, cache and persisted state all gone) - nothing left to add counters to.
        } catch (Exception e) {
            log.warn("Failed to update execution counters: " + e.getMessage(), e);
        }
    }

    /** The record's text without a stack trace, at most 1000 characters. */
    static String firstLine(LogRecordData record) {
        String body = record.getBodyValue() != null ? record.getBodyValue().asString() : "";
        String line = body.strip().lines().findFirst().orElse("");
        return line.length() > 1000 ? line.substring(0, 1000) + "…" : line;
    }

    /** Builds a row keyed by normalized (lowercase, no underscores) logical column name - matched against discovered physical columns in {@link #persistRows}. */
    private Map<String, Object> toRow(LogRecordData record, Long executionId) {
        try {
            String type = record.getSeverityText() != null ? record.getSeverityText() : "INFO";
            long ts = record.getTimestampEpochNanos() / 1_000_000L;
            String rawBody = record.getBodyValue() != null ? record.getBodyValue().asString() : "";
            String body = formatMessage(ts, type, rawBody);
            String locatorStr = record.getAttributes().get(LOCATOR_ATTRIBUTE);
            Locator locator = locatorStr != null ? Locator.parse(locatorStr) : new Locator();
            String variables = record.getAttributes().get(VARIABLES_ATTRIBUTE);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(normalize("timestamp"), ts);
            row.put(normalize("type"), type);
            row.put(normalize("intType"), Level.toLevel(type).intLevel());
            row.put(normalize("message"), body);
            row.put(normalize("locator"), locator.toString());
            row.put(normalize("variables"), variables != null ? variables : "");
            row.put(normalize("executioninfo_id"), executionId);
            return row;
        } catch (Exception e) {
            log.warn("Failed to build execution message row: " + e.getMessage(), e);
            return null;
        }
    }

    private static String normalize(String columnName) {
        return columnName.toLowerCase().replace("_", "");
    }

    /** Reproduces log4j2's historical {@code "%d %5p : %m%n"} appender layout: timestamp, level right-padded to 5 chars, " : ", body, newline. */
    private static String formatMessage(long timestampMillis, String level, String body) {
        String time = TIMESTAMP_FORMAT.format(Instant.ofEpochMilli(timestampMillis));
        return time + " " + String.format(Locale.ROOT, "%5s", level) + " : " + body + "\n";
    }

    /**
     * Bulk-inserts a batch via a single short-lived {@code COPY}, so rows commit and become queryable immediately rather than staying invisible
     * for the lifetime of a long-running stream (unlike {@link com.proclos.colibriweb.etl.persistence.PgStreamingPersistence}, which keeps one
     * COPY open for an entire ETL load - fine there since nothing needs to read that target table mid-load).
     */
    private void persistRows(List<Map<String, Object>> rows) {
        try (Connection conn = dataSource.getConnection()) {
            rows = filterFinishedExecutions(conn, rows);
            if (rows.isEmpty()) {
                return;
            }
            List<String> cols = ensureColumns(conn);
            List<Long> ids = allocateIds(conn, rows.size());

            StringWriter buffer = new StringWriter();
            try (CSVPrinter printer = new CSVPrinter(buffer, CSVFormat.POSTGRESQL_CSV)) {
                for (int i = 0; i < rows.size(); i++) {
                    Map<String, Object> row = rows.get(i);
                    row.put(normalize("id"), ids.get(i));
                    row.put(normalize("version"), 0);
                    List<Object> values = new ArrayList<>(cols.size());
                    for (String col : cols) {
                        values.add(row.get(normalize(col)));
                    }
                    printer.printRecord(values);
                }
            }

            BaseConnection pg = conn.unwrap(BaseConnection.class);
            CopyManager copyManager = new CopyManager(pg);
            String columnList = cols.stream().map(c -> "\"" + c + "\"").collect(Collectors.joining(","));
            String sql = "COPY " + TABLE + " (" + columnList + ") FROM STDIN DELIMITER ',' QUOTE '\"' CSV";
            copyManager.copyIn(sql, new StringReader(buffer.toString()));
        } catch (Exception e) {
            log.error("Failed to persist execution log messages: " + e.getMessage(), e);
        }
    }

    /**
     * Drops rows whose {@code executioninfo_id} no longer exists in the database. A batched record can outlive the
     * execution it belongs to - export() runs asynchronously (OTel's BatchLogRecordProcessor, on its own delay)
     * after the execution, and its {@code executioninfo} row, may already be gone. Without this, one such stale row
     * would fail the single {@code COPY} for the whole batch (a foreign key violation aborts it entirely), silently
     * dropping every other, still-valid execution's messages that happened to share this export batch along with it.
     */
    private List<Map<String, Object>> filterFinishedExecutions(Connection conn, List<Map<String, Object>> rows) throws Exception {
        Set<Long> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            ids.add((Long) row.get(normalize("executioninfo_id")));
        }
        Set<Long> existing = new HashSet<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT id FROM executioninfo WHERE id = ANY(?)")) {
            stmt.setArray(1, conn.createArrayOf("bigint", ids.toArray()));
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    existing.add(rs.getLong(1));
                }
            }
        }
        if (existing.size() == ids.size()) {
            return rows;
        }
        List<Map<String, Object>> filtered = new ArrayList<>(rows.size());
        int dropped = 0;
        for (Map<String, Object> row : rows) {
            if (existing.contains(row.get(normalize("executioninfo_id")))) {
                filtered.add(row);
            } else {
                dropped++;
            }
        }
        log.warn("Dropped " + dropped + " execution log message(s) for " + (ids.size() - existing.size())
                + " already-finished execution(s) in this export batch.");
        return filtered;
    }

    private List<Long> allocateIds(Connection conn, int n) throws Exception {
        List<Long> ids = new ArrayList<>(n);
        try (PreparedStatement stmt = conn.prepareStatement("SELECT nextval('" + SEQUENCE + "') FROM generate_series(1, ?)")) {
            stmt.setInt(1, n);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }

    private List<String> ensureColumns(Connection conn) throws Exception {
        List<String> cached = columns;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (columns == null) {
                List<String> discovered = new ArrayList<>();
                DatabaseMetaData metaData = conn.getMetaData();
                try (ResultSet rs = metaData.getColumns(null, null, TABLE, null)) {
                    while (rs.next()) {
                        discovered.add(rs.getString("COLUMN_NAME"));
                    }
                }
                if (discovered.isEmpty()) {
                    throw new IllegalStateException("Could not discover columns for table " + TABLE);
                }
                columns = discovered;
            }
            return columns;
        }
    }
}
