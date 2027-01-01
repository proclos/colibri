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

import java.util.ArrayList;
import com.proclos.etl.core.node.ColumnNode;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

import io.opentelemetry.context.Context;

/**
 * A variant of {@link UnionProcessor} that reads from all input processors truly in parallel. Each processor runs in its own thread; rows are delivered to the consumer in
 * completion order, whichever processor produces a row first wins.
 * <p>
 * Processors may be added to the {@link IProcessorsProvider} at any time during processing: one task drains it, and its {@code hasNext()}/{@code next()} wait as long as more may
 * come. Processing ends when that task and every producer have put their end into the queue.
 * <p>
 * A producer copies a row's values into the queue, so it may advance while the pipeline still reads an earlier row. When the union is closed before its end (a preview, a stopped
 * execution), the producers end too instead of waiting for a place in the queue.
 */
public class StreamUnionProcessor extends Processor {

    private static final Logger log = LogManager.getLogger(StreamUnionProcessor.class);

    // ── per-producer task ──────────────────────────────────────────────────────

    private final class ProducerTask implements Runnable {
        final IProcessor processor;
        final BlockingQueue<QueueItem> queue;

        private final BooleanSupplier closed;

        ProducerTask(IProcessor processor, BlockingQueue<QueueItem> queue, BooleanSupplier closed) {
            this.processor = processor;
            this.queue = queue;
            this.closed = closed;
        }

        /** Waits for a free place in the queue, unless the union is closed: then nobody takes from it any more. */
        private boolean put(QueueItem item) throws InterruptedException {
            while (!closed.getAsBoolean()) {
                if (queue.offer(item, 200, TimeUnit.MILLISECONDS)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public void run() {
            try {
                int[] positions = null;
                while (true) {
                    Row row = processor.next();
                    if (row == null) {
                        put(QueueItem.done(this));
                        return;
                    }
                    if (positions == null) {
                        positions = positions(row);
                    }
                    if (!put(QueueItem.of(this, row, positions))) {
                        return; // the reader is gone (preview, stop): the union closes the processors
                    }
                }
            } catch (InterruptedException e) {
                try {
                    put(QueueItem.error(this, e)); // rows are missing: not the regular end of this source
                } catch (InterruptedException ie) {
                    // interrupted again: the pool is shutting down
                }
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                try {
                    put(QueueItem.error(this, e));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static final class QueueItem {
        final ProducerTask task;
        final List<Object> values; // null → done or error
        final Exception error;

        private QueueItem(ProducerTask task, List<Object> values, Exception error) {
            this.task = task;
            this.values = values;
            this.error = error;
        }

        /** The row's values in the order of the union's columns; null for a column the source doesn't have. */
        static QueueItem of(ProducerTask task, Row row, int[] positions) {
            List<Object> values = new ArrayList<>(positions.length);
            for (int position : positions) {
                values.add(position < 0 ? null : row.getColumn(position).getValue());
            }
            return new QueueItem(task, values, null);
        }

        static QueueItem done(ProducerTask task) {
            return new QueueItem(task, null, null);
        }

        static QueueItem error(ProducerTask task, Exception e) {
            return new QueueItem(task, null, e);
        }

        boolean isDone() {
            return values == null && error == null;
        }

        boolean isError() {
            return error != null;
        }
    }

    // ── instance state ─────────────────────────────────────────────────────────

    private final IProcessorsProvider processors;
    private final Row schemaRow; // external target schema (may be null)
    boolean typeWarnings = false;

    private Row row;
    private List<String> columnNames; // the names the sources know the union's columns by
    private int firstSize; // the number of columns of the first source that has any
    private Queue<IProcessor> allProcessors; // all processors ever submitted, for accounting
    private ExecutorService executor;
    private BlockingQueue<QueueItem> sharedQueue;
    /** Producers submitted and not finished yet, plus one while the provider is being drained: zero means that all rows are in the queue. */
    private final AtomicInteger open = new AtomicInteger();
    private volatile boolean closed = false;

    // ── factory methods ────────────────────────────────────────────────────────

    public static IProcessor getInstance(IProcessorsProvider processors) throws ComponentRuntimeException {
        return getInstance(processors, true, null);
    }

    public static IProcessor getInstance(IProcessorsProvider processors, boolean typeWarnings, Row targetRow) throws ComponentRuntimeException {
        if (processors.size() == 0)
            throw new ComponentRuntimeException("Nothing to be processed.");
        // No size()==1 shortcut: the provider may grow dynamically, so we always
        // wrap in StreamUnionProcessor to handle late-arriving processors.
        StreamUnionProcessor p = new StreamUnionProcessor(processors, targetRow);
        p.setTypeWarnings(typeWarnings);
        return p;
    }

    protected StreamUnionProcessor(IProcessorsProvider processors, Row targetRow) throws ComponentRuntimeException {
        this.processors = processors;
        this.schemaRow = targetRow;
    }

    private void setTypeWarnings(boolean typeWarnings) {
        this.typeWarnings = typeWarnings;
    }

    // ── internal helpers ───────────────────────────────────────────────────────

    /** Where a source has the union's columns, see {@link ColumnMatch}; -1: the source doesn't have the column. */
    private int[] positions(Row source) {
        int[] result = new int[columnNames.size()];
        boolean byPosition = schemaRow == null && source.size() == firstSize;
        for (int i = 0; i < result.length; i++) {
            result[i] = ColumnMatch.find(source, columnNames.get(i), i, columnNames, byPosition);
        }
        return result;
    }

    /** Whether a source's column is one of the first source under another name: a run's expression without a name. */
    private boolean isRenamed(Row source, int position) {
        return source.size() == firstSize && row.getColumn(source.getColumn(position).getName()) == null
                && source.getColumn(row.getColumn(position).getName()) == null;
    }

    /**
     * Consumes all processors currently available in the provider (via {@code hasNext()} / {@code next()}) and submits a {@link ProducerTask} for each one. Safe to call multiple
     * times: the provider's counter ensures each processor is returned by {@code next()} exactly once, so only genuinely new processors are picked up on subsequent calls.
     */
    private void drainProvider() throws ComponentRuntimeException {
        while (processors.hasNext()) {
            IProcessor p = processors.next();
            if (p == null) { // the provider ended while it was waiting for another one
                break;
            }
            allProcessors.add(p);
            if (closed) { // closed meanwhile: cleanUp() may not have seen this one
                p.close();
                break;
            }
            if (schemaRow == null) {
                for (int i = 0; i < p.current().size(); i++) {
                    IColumn source = p.current().getColumn(i);
                    IColumn target = row.getColumn(source.getName());
                    if (target == null) {
                        if (typeWarnings && !isRenamed(p.current(), i))
                            log.warn("Column {} of late-arriving source {} is not present in the union schema and will be skipped.", source.getName(),
                                    p.getName());
                    } else if (!target.getValueType().equals(source.getValueType()) && typeWarnings) {
                        log.warn("Column {} of source {} is of data type {}. Type {} was set for this union by a previous source.", source.getName(),
                                p.getName(), source.getValueType(), target.getValueType());
                    }
                }
            }
            open.incrementAndGet();
            executor.submit(Context.current().wrap(new ProducerTask(p, sharedQueue, () -> closed)));
        }
    }

    // ── Processor overrides ────────────────────────────────────────────────────

    @Override
    protected void init() throws ComponentRuntimeException {
        allProcessors = new ConcurrentLinkedQueue<>();
        sharedQueue = new LinkedBlockingQueue<>(10000);
        executor = Executor.getIoPool();
        open.set(1); // the draining below

        if (schemaRow != null) {
            row = schemaRow.clone();
        } else {
            // Build schema from the processors currently in the provider (non-consuming
            // iteration via getAvailable()); drainProvider() below will submit them.
            row = new Row();
            for (IProcessor p : processors.getAvailable()) {
                if (firstSize == 0) {
                    firstSize = p.current().size();
                }
                boolean first = row.size() == 0;
                for (int i = 0; i < p.current().size(); i++) {
                    IColumn source = p.current().getColumn(i);
                    if (!first && isRenamed(p.current(), i)) {
                        continue;
                    }
                    IColumn target = row.getColumn(source.getName());
                    if (target == null) {
                        CoordinateNode cn = ColumnNodeFactory.getInstance().createCoordinateNode(source.getName(), source);
                        row.addColumn(cn);
                    } else {
                        if (!target.getValueType().equals(source.getValueType()) && typeWarnings)
                            log.warn("Column {} of source {} is of data type {}. Type {} was set for this union by a previous source.", source.getName(),
                                    p.getName(), source.getValueType(), target.getValueType());
                    }
                }
            }
        }

        columnNames = row.getColumns().stream().map(c -> c instanceof ColumnNode n ? n.getInputName() : c.getName()).toList();

        CompletableFuture.runAsync(() -> {
            try {
                drainProvider();
                new ProducerTask(null, sharedQueue, () -> closed).put(QueueItem.done(null));
            } catch (Exception e) {
                log.error("Failed to drain provider", e);
                try {
                    new ProducerTask(null, sharedQueue, () -> closed).put(QueueItem.error(null, e)); // unblock consumer with error
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }, Executor.getIoPool()); // pick up any late-arriving processors asynchronously
    }

    /**
     * Blocks until any producer delivers the next row. Returns {@code false} only when every submitted producer has finished and the draining of the provider, which waits for
     * late processors, has ended too. Both put their end into the queue after the last row they contribute, so no row can come later.
     */
    @Override
    protected boolean fillRow(Row targetRow) throws Exception {
        while (true) {
            QueueItem item;
            ExecutionTimer.pause(); // waiting is nobody's work: the producers' processors charge their own time
            try {
                item = sharedQueue.take(); // blocks until any producer delivers
            } finally {
                ExecutionTimer.exit();
            }
            if (item.isError()) {
                throw item.error;
            }
            if (item.isDone()) {
                if (open.decrementAndGet() == 0) {
                    return false;
                }
                continue;
            }
            for (int i = 0; i < targetRow.size(); i++) {
                targetRow.getColumn(i).setValue(item.values.get(i));
            }
            return true;
        }
    }

    @Override
    protected Row getRow() throws ComponentRuntimeException {
        return row;
    }

    @Override
    protected void cleanUp() {
        closed = true;
        if (sharedQueue != null) {
            sharedQueue.clear();
        }
        if (allProcessors != null) {
            for (IProcessor p : allProcessors) {
                if (!p.isClosed())
                    p.close();
            }
        }
        if (processors != null) {
            processors.cleanUp();
        }
    }

    public Row getOutputDescription() throws ComponentRuntimeException {
        if (schemaRow != null) {
            return schemaRow.clone();
        }
        return super.getOutputDescription();
    }

}
