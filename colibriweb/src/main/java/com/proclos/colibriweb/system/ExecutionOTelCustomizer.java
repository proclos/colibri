package com.proclos.colibriweb.system;

import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;

/**
 * Wires {@link ExecutionLogInterceptor} into the OTel SDK's log pipeline by wrapping the exporter-derived {@code LogRecordProcessor} (the one
 * built internally from the CDI-discovered {@link ExecutionLogRecordExporter} bean, per {@code quarkus.otel.logs.exporter=cdi}) rather than
 * registering a second, independent processor - see {@link ExecutionLogInterceptor}'s javadoc for why that distinction matters.
 *
 * <p>
 * Discovered via the plain Java {@code ServiceLoader} mechanism ({@code META-INF/services/io.opentelemetry.sdk.autoconfigure.spi.
 * AutoConfigurationCustomizerProvider}), not CDI - this runs during OTel SDK bootstrap, before the Quarkus Arc container is available.
 */
public class ExecutionOTelCustomizer implements AutoConfigurationCustomizerProvider {

    @Override
    public void customize(AutoConfigurationCustomizer autoConfiguration) {
        autoConfiguration.addLogRecordProcessorCustomizer((processor, config) -> new ExecutionLogInterceptor(processor));
    }
}
