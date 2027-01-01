package com.proclos.colibriweb.system;

import com.proclos.etl.core.util.Errors;

import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.LogRecordProcessor;
import io.opentelemetry.sdk.logs.ReadWriteLogRecord;

/**
 * Stamps the current OTel {@link Baggage} (execution id, locator, user, type, log threshold, variables) onto every emitted
 * {@link ReadWriteLogRecord} as attributes, then delegates to the real (exporter-wrapping) processor. Does not filter anything itself - a
 * {@code LogRecordProcessor} cannot veto another processor's export of the same record, so threshold-based filtering happens downstream in
 * {@link ExecutionLogRecordExporter}, which reads the attributes stamped here.
 *
 * <p>
 * Wired in as a {@code LogRecordProcessorCustomizer} via {@link ExecutionOTelCustomizer} (plain OTel SDK autoconfigure SPI, not CDI) rather than
 * as a standalone CDI-discovered {@code LogRecordProcessor} bean, for two reasons: (1) Quarkus's {@code quarkus-opentelemetry} extension has no
 * mechanism to auto-register arbitrary {@code LogRecordProcessor} CDI beans onto the {@code SdkLoggerProvider} - unlike spans, which do support
 * extra CDI-discovered {@code SpanProcessor} beans - so a plain {@code @ApplicationScoped} bean here is simply never invoked, with no error to
 * indicate it. (2) Even a correctly-registered *second, independent* processor could still run after the exporter-wrapping
 * {@code BatchLogRecordProcessor} has already taken its immutable snapshot of the record for export (it does so synchronously inside its own
 * {@code onEmit()}), silently discarding anything stamped too late. Wrapping/delegating (this class) sidesteps both problems by construction:
 * it IS the processor the exporter is wrapped in, so stamping always happens immediately before the delegate's {@code onEmit()}.
 */
public class ExecutionLogInterceptor implements LogRecordProcessor {

    private static final Logger log = LogManager.getLogger(ExecutionLogInterceptor.class);

    /** The one instance the OTel SDK actually installed (set by {@link ExecutionOTelCustomizer} at SDK bootstrap) - used only by {@link #flush()}. */
    private static volatile ExecutionLogInterceptor active;

    private final LogRecordProcessor delegate;

    public ExecutionLogInterceptor(LogRecordProcessor delegate) {
        this.delegate = delegate;
        active = this;
    }

    @Override
    public void onEmit(Context context, ReadWriteLogRecord logRecord) {
        Baggage baggage = Baggage.fromContext(context);
        baggage.forEach((key, baggageEntry) -> logRecord.setAttribute(AttributeKey.stringKey(key), baggageEntry.getValue()));
        delegate.onEmit(context, logRecord);
    }

    @Override
    public CompletableResultCode forceFlush() {
        return delegate.forceFlush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }

    /**
     * Blocks until pending log records (e.g. the last batch of an execution's own messages) have been handed off to
     * {@link ExecutionLogRecordExporter}. Called from {@link ColibriStateManager#save} right as a root execution reaches its terminal status, to
     * close the race between OTel's own batch export schedule and the UI's live-log poller stopping as soon as it observes that terminal status -
     * without this, trailing log lines can still be sitting in the batch queue when the poller gives up and never gets another chance to see them.
     */
    public static void flush() {
        ExecutionLogInterceptor instance = active;
        if (instance == null) {
            return;
        }
        try {
            instance.forceFlush().join(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Failed to flush pending execution log records: " + Errors.describe(e), Errors.internal(e));
        }
    }
}
