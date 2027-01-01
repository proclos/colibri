package com.proclos.etl.core.execution;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

import com.proclos.etl.core.node.Row;

public class DataChannel {

    /** The writer stays this many rows ahead at most: no thread switch per row, and a slow reader still slows the writer. */
    private static final int ROWS_AHEAD = 1024;

    /**
     * One row, or with {@code values} null the end of the stream: the regular end, or with a {@code failure} the reason why the writer
     * stopped before its last row.
     */
    public record Result(List<Object> values, String failure) {

        public Result(List<Object> values) {
            this(values, null);
        }
    }

    public record Template(Row template) {
    }

    private final SynchronousQueue<Template> templateQueue = new SynchronousQueue<>();
    private final BlockingQueue<Result> queue = new ArrayBlockingQueue<>(ROWS_AHEAD);

    // Called by Object A to deliver data
    public void put(List<Object> value) throws InterruptedException {
        queue.put(new Result(value)); // Blocks while the queue is full, until B calls next()
    }

    /**
     * The end of the stream, for a writer that ends stopped or failed: its reader may be gone (a failed union stops the streams it read),
     * so this gives up after the time instead of waiting for good. With a failure the stream ends as failed: the reader learns that rows
     * are missing, not that all of them came.
     *
     * @return false if nobody took the end within the time
     */
    public boolean offerEnd(String failure, long millis) throws InterruptedException {
        return queue.offer(failure == null ? new Result(null) : new Result(null, failure), millis, TimeUnit.MILLISECONDS);
    }

    /** As {@link #setTemplate}, but gives up after the time: see {@link #offerEnd}. */
    public boolean offerTemplate(Row template, long millis) throws InterruptedException {
        return templateQueue.offer(new Template(template), millis, TimeUnit.MILLISECONDS);
    }

    // Called by Object B to request and receive data
    public Result take() throws InterruptedException {
        return queue.take(); // Blocks until A provides the data
    }

    /** As {@link #take()}, but gives up after the time: for a reader that must notice when no writer is left. */
    public Result poll(long millis) throws InterruptedException {
        return queue.poll(millis, TimeUnit.MILLISECONDS);
    }

    public void setTemplate(Row template) throws InterruptedException {
        templateQueue.put(new Template(template));
    }

    public Template getTemplate() throws InterruptedException {
        return templateQueue.take();
    }

    /** As {@link #getTemplate()}, but gives up after the time. */
    public Template pollTemplate(long millis) throws InterruptedException {
        return templateQueue.poll(millis, TimeUnit.MILLISECONDS);
    }
}