package com.proclos.etl.core.source.processor;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.DataChannel;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.node.Row;

public class DataChannelProcessor extends Processor {

    private static final long POLL_MILLIS = 100;

    /** The writer ended the stream as failed ({@link DataChannel#fail}): rows are missing. */
    public static final class StreamFailedException extends ComponentRuntimeException {

        private static final long serialVersionUID = 1L;

        public StreamFailedException(String reason) {
            super(reason);
        }
    }

    private final DataChannel dataChannel;
    private final BooleanSupplier ended;
    private final Supplier<Row> emptyTemplate;
    private Row row;

    public DataChannelProcessor(DataChannel dataChannel) {
        this(dataChannel, () -> false, Row::new);
    }

    /**
     * For a reader outside the producing execution, which may end without writing to the channel at all.
     *
     * @param ended         true once the producer has ended: nothing will come any more
     * @param emptyTemplate the columns when the producer sent no template
     */
    public DataChannelProcessor(DataChannel dataChannel, BooleanSupplier ended, Supplier<Row> emptyTemplate) {
        this.dataChannel = dataChannel;
        this.ended = ended;
        this.emptyTemplate = emptyTemplate;
    }

    @Override
    protected boolean fillRow(Row targetRow) throws Exception {
        List<Object> result;
        ExecutionTimer.pause(); // waiting for the producing sub-execution, whose components charge their own time
        try {
            result = nextValues(); // Blocks until a row is available
        } finally {
            ExecutionTimer.exit();
        }
        if (result == null) {
            return false; // No more rows to process
        }
        for (int i = 0; i < targetRow.size(); i++) {
            targetRow.getColumn(i).setValue(result.get(i));
        }
        return true;
    }

    private List<Object> nextValues() throws InterruptedException, ComponentRuntimeException {
        DataChannel.Result result = dataChannel.poll(POLL_MILLIS);
        while (result == null) {
            if (ended.getAsBoolean()) {
                return null;
            }
            result = dataChannel.poll(POLL_MILLIS);
        }
        if (result.failure() != null) { // the writer stopped before its last row: rows are missing
            throw new StreamFailedException(result.failure());
        }
        return result.values();
    }

    private Row nextTemplate() throws InterruptedException {
        DataChannel.Template template = dataChannel.pollTemplate(POLL_MILLIS);
        while (template == null) {
            if (ended.getAsBoolean()) {
                return null;
            }
            template = dataChannel.pollTemplate(POLL_MILLIS);
        }
        return template.template();
    }

    @Override
    protected Row getRow() throws ComponentRuntimeException {
        try {
            if (row == null) {
                row = nextTemplate(); // Get the template row from the channel
                if (row == null) {
                    row = emptyTemplate.get();
                }
                if (row == null) {
                    row = new Row();
                }
            }
            return row;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ComponentRuntimeException("Thread was interrupted while waiting for template from the channel.", e);
        }
    }

    @Override
    protected void init() throws ComponentRuntimeException {
    }

    @Override
    protected void cleanUp() {
    }

}
