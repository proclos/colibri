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

import com.proclos.etl.core.util.Errors;
import com.proclos.colibriweb.system.Security;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.io.JsonStringEncoder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.rest.ApiLimits;
import com.proclos.colibriweb.rest.etl.EtlRestSupport.Scope;
import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.DataChannel;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ResultCodes.DataTargets;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.filter.DataFilter;
import com.proclos.etl.core.source.processor.DataChannelProcessor;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.etl.core.writer.CSVWriter;
import com.proclos.etl.core.writer.XMLWriter;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * Reading a component: its data, its metadata, its output columns, and the test of a component (a connection, for
 * example). Each runs as an execution of its own and is waited for (timeout); 202 with the execution if it takes
 * longer. Not {@code @Transactional} as a whole: the wait must not hold a transaction.
 */
@Path("/api/etl/projects/{project}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "ETL data")
public class DataResource {

    private static final Logger log = LogManager.getLogger(DataResource.class);
    @Inject
    EtlRestSupport support;

    @Inject
    ObjectMapper json;

    @POST
    @Path("/{scope}/{name}/data")
    @Operation(summary = "Read a component's data", description = "lines (default 100, 0 = all), offset, filter, count (only the number of rows), view (tree format; a tree source without it is read as PCWA: parent, child, weight, attributes), format csv (default), xml or json (header and rows), variables. "
            + "count and truncated tell how many rows came and whether lines cut the read short. A read of all rows, of more than colibri.api.limits.inlineRows (10,000), or as xml "
            + "is streamed: it ignores timeout, and execution comes last in the answer, with the final status: check it, a failure can come after the first rows.")
    public Response data(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            EtlPayloads.DataRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.DataRequest request = body != null ? body : new EtlPayloads.DataRequest();
        requireForVariables(request.variables);
        return read(locator(projectName, scope, name), null, request, null, null);
    }

    @POST
    @Path("/adhoc/data")
    @Operation(summary = "Read an ad-hoc extract or transform", description = "A component that is not stored: xml (an extract or a transform, which may "
            + "refer to the project's connections and sources; its tags and active, as a project file has them, are ignored), or connection and query (a relational extract on one of the project's connections). "
            + "Otherwise as a component's data read (lines, offset, filter, count, view, format, variables, timeout; streamed as there). "
            + "It exists only for this read: nothing is stored, the execution is listed under the name adhoc_<id>. A query must be one statement "
            + "that only reads (select, with, values, show, describe; no insert, update, delete, merge, into, lock): 400 otherwise; the database "
            + "session is read-only too (PostgreSQL, MySQL, MariaDB). Loads and jobs are refused. 409 if the component is not valid. Needs the manage "
            + "permission, as writing a component does: a transform can hold a script.")
    public Response adhocData(@PathParam("project") String projectName, EtlPayloads.AdhocDataRequest body) throws Exception {
        support.requirePermission(Security.MANAGE);
        EtlPayloads.AdhocDataRequest request = body != null ? body : new EtlPayloads.AdhocDataRequest();
        Element config = AdhocComponents.config(request);
        String project = QuarkusTransaction.requiringNew().call(() -> support.project(projectName).getName());
        AdhocComponents.Adhoc adhoc = AdhocComponents.prepare(project, config, request.variables);
        try {
            return read(adhoc.locator(), adhoc.context(), request, AdhocComponents::readOnly, () -> AdhocComponents.close(adhoc.context()));
        } catch (Exception e) {
            AdhocComponents.close(adhoc.context());
            throw e;
        }
    }

    /**
     * A data read of the component at {@code loc}: in {@code parentContext} (null: the project's), with {@code prepare} applied
     * to the executable before the read besides the request's settings, and {@code atEnd} run once the execution has ended.
     */
    private Response read(Locator loc, IContext parentContext, EtlPayloads.DataRequest request, Consumer<IExecutable> prepare, Runnable atEnd)
            throws Exception {
        String format = request.format == null ? "csv" : request.format.toLowerCase();
        if (!List.of("csv", "xml", "json").contains(format)) {
            throw EtlApiException.badRequest("format: csv, xml or json");
        }
        int lines = request.lines != null ? request.lines : 100;
        int offset = request.offset != null ? request.offset : 0;
        if (lines < 0 || offset < 0) {
            throw EtlApiException.badRequest("lines and offset must not be negative");
        }
        String filter = filterXml(request.filter);
        boolean count = Boolean.TRUE.equals(request.count);
        Execution execution = Executor.getInstance().createData(loc, Executions.properties(request.variables), request.view, parentContext,
                support.userName());
        execution.setInitializeCallback((IExecutable executable) -> {
            if (prepare != null) {
                prepare.accept(executable);
            }
            // the first offset + lines rows and one more (does the read go on: truncated); the offset is cut here (a file extract
            // applies offset but not sample)
            executable.getParameter().setProperty("sample", String.valueOf(lines > 0 ? Math.min(Integer.MAX_VALUE, (long) lines + offset + (count ? 0 : 1)) : 0));
            if (filter != null) {
                executable.getParameter().setProperty(DataFilter.PARAMETER, filter);
            }
            if (count) {
                executable.getParameter().setProperty(DataFilter.COUNT_PARAMETER, "true");
            }
        });
        if (!count && (lines == 0 || (long) lines + offset > ApiLimits.inlineRows() || "xml".equals(format))) {
            execution.getExecutionState().setDataTarget(DataTargets.STREAM);
            return Response.ok((StreamingOutput) out -> stream(execution, format, lines, offset, out, atEnd)).build();
        }
        execution.getExecutionState().setDataTarget(DataTargets.CSV_INLINE);
        start(execution, atEnd);
        ExecutionState state = Executions.waitFor(execution.getKey(), request.timeout);
        EtlPayloads.Data result = new EtlPayloads.Data();
        result.execution = dto(state);
        result.format = format;
        String data = result.execution.data;
        result.execution.data = null;
        if (!Executions.finished(state)) {
            return Response.status(Response.Status.ACCEPTED).entity(result).build();
        }
        if (data != null && !count) {
            List<List<String>> rows = csv(data);
            List<String> header = rows.isEmpty() ? List.of() : rows.get(0);
            List<List<String>> values = rows.isEmpty() ? List.of() : rows.subList(1, rows.size());
            result.truncated = values.size() > offset + lines;
            if (offset > 0 || values.size() > lines) {
                values = values.subList(Math.min(offset, values.size()), Math.min(offset + lines, values.size()));
                data = null;
            }
            result.count = values.size();
            if ("json".equals(format)) {
                result.header = header;
                result.rows = values;
            } else {
                result.data = data != null ? data : toCsv(header, values);
            }
        } else {
            result.data = data;
        }
        return Response.ok(result).build();
    }

    @POST
    @Path("/{scope}/{name}/metadata")
    @Operation(summary = "Read a component's metadata", description = "What the component tells about itself (for a connection: its tables, for example), as CSV in data; settings as the component type expects them.")
    public Response metadata(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            EtlPayloads.RunRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.RunRequest request = body != null ? body : new EtlPayloads.RunRequest();
        requireForVariables(request.variables);
        Locator loc = locator(projectName, scope, name);
        Properties settings = Executions.properties(request.settings);
        Execution execution = Executor.getInstance().createMetadata(loc, Executions.properties(request.variables), settings, null, support.userName());
        execution.getExecutionState().setDataTarget(DataTargets.CSV_INLINE);
        return answer(run(execution, request.timeout));
    }

    @POST
    @Path("/{scope}/{name}/outputs")
    @Operation(summary = "Read a component's output columns", description = "The columns (name, position, type) the component delivers.")
    public Response outputs(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            EtlPayloads.RunRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.RunRequest request = body != null ? body : new EtlPayloads.RunRequest();
        requireForVariables(request.variables);
        Locator loc = locator(projectName, scope, name);
        Execution execution = Executor.getInstance().createOutputDescription(loc, Executions.properties(request.variables), request.view, null,
                support.userName());
        execution.getExecutionState().setDataTarget(DataTargets.CSV_INLINE);
        return answer(run(execution, request.timeout));
    }

    @POST
    @Path("/{scope}/{name}/test")
    @Operation(summary = "Test a component", description = "As the editor's test (a connection: whether it can be reached); the execution tells the outcome.")
    public Response test(@PathParam("project") String projectName, @PathParam("scope") String scope, @PathParam("name") String name,
            EtlPayloads.RunRequest body) throws Exception {
        support.requirePermission(Security.VIEW);
        EtlPayloads.RunRequest request = body != null ? body : new EtlPayloads.RunRequest();
        requireForVariables(request.variables);
        Locator loc = locator(projectName, scope, name);
        Execution execution = Executor.getInstance().createTest(loc, Executions.properties(request.variables), null, support.userName());
        return answer(run(execution, request.timeout));
    }

    /** Takes the rows of a read on the server, one after the other (the MCP profile). */
    public interface RowSink {
        /** The read's columns, before the first row. */
        void header(Row template);

        void row(Row row);
    }

    /** The outcome of {@link #readRows}: the ended execution, the rows taken, whether more existed, whether the timeout stopped it. */
    public record RowsRead(EtlPayloads.Execution execution, int rows, boolean truncated, boolean timedOut) {
    }

    /**
     * Reads a stored extract or transform ({@code adhoc} null) or an ad-hoc one ({@code adhoc}: xml, or connection and
     * query, as {@link #adhocData}) and hands its rows to {@code sink} on this thread, at most {@code maxRows}. Stopped
     * after {@code timeoutSeconds}: what was read until then counts. Not for loads and jobs (as the data read).
     */
    public RowsRead readRows(String projectName, String scope, String name, EtlPayloads.AdhocDataRequest adhoc, Map<String, String> variables, int maxRows,
            int timeoutSeconds, RowSink sink) throws Exception {
        support.requirePermission(adhoc != null ? Security.MANAGE : Security.VIEW);
        requireForVariables(variables);
        return readChecked(projectName, scope, name, adhoc, variables, maxRows, timeoutSeconds, sink);
    }

    /** As {@link #readRows} for an unsaved component whose XML the server wrote itself, not the caller: the view permission is enough. */
    public RowsRead readOwn(String projectName, EtlPayloads.AdhocDataRequest own, int maxRows, int timeoutSeconds, RowSink sink) throws Exception {
        support.requirePermission(Security.VIEW);
        return readChecked(projectName, null, null, own, null, maxRows, timeoutSeconds, sink);
    }

    private RowsRead readChecked(String projectName, String scope, String name, EtlPayloads.AdhocDataRequest adhoc, Map<String, String> variables, int maxRows,
            int timeoutSeconds, RowSink sink) throws Exception {
        Locator loc;
        IContext context = null;
        Consumer<IExecutable> prepare = null;
        Runnable atEnd = null;
        if (adhoc != null) {
            Element config = AdhocComponents.config(adhoc);
            String project = QuarkusTransaction.requiringNew().call(() -> support.project(projectName).getName());
            AdhocComponents.Adhoc a = AdhocComponents.prepare(project, config, variables);
            loc = a.locator();
            context = a.context();
            prepare = AdhocComponents::readOnly;
            IContext c = context;
            atEnd = () -> AdhocComponents.close(c);
        } else {
            Scope s = Scope.of(scope);
            if (s != Scope.extracts && s != Scope.transforms) {
                throw EtlApiException.badRequest("Only extracts and transforms are read");
            }
            loc = locator(projectName, scope, name);
        }
        Consumer<IExecutable> before = prepare;
        Execution execution;
        try {
            execution = Executor.getInstance().createData(loc, Executions.properties(variables), null, context, support.userName());
        } catch (Exception e) {
            if (atEnd != null) {
                atEnd.run();
            }
            throw e;
        }
        execution.setInitializeCallback((IExecutable executable) -> {
            if (before != null) {
                before.accept(executable);
            }
            executable.getParameter().setProperty("sample", String.valueOf(maxRows + 1));
        });
        execution.getExecutionState().setDataTarget(DataTargets.STREAM);
        ExecutionState state = execution.getExecutionState();
        java.util.concurrent.atomic.AtomicBoolean timedOut = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        LimitedRows rows = new LimitedRows(state.getDataChannel(), () -> Executions.finished(state), state::getMetadata, maxRows);
        try {
            start(execution, atEnd);
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                if (!done.get() && !Executions.finished(state)) {
                    timedOut.set(true);
                    try {
                        Executor.getInstance().stop(execution.getKey());
                    } catch (Exception e) {
                        log.warn("Failed to stop read " + execution.getKey() + " at its timeout: " + Errors.describe(e));
                    }
                }
            }, java.util.concurrent.CompletableFuture.delayedExecutor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS));
            rows.initialize();
            rows.setFirstRow(0);
            rows.setLastRow(maxRows + 1);
            sink.header(rows.current());
            for (Row row = rows.next(); row != null; row = rows.next()) {
                sink.row(row);
            }
        } catch (Exception e) {
            if (!timedOut.get()) {
                log.info("Read " + execution.getKey() + " ended early: " + Errors.describe(e));
            }
        } finally {
            done.set(true);
            try {
                rows.close();
            } catch (Exception e) {
                // nothing left to read
            }
            endStream(execution);
        }
        ExecutionState end = Executions.waitFor(execution.getKey(), 60);
        return new RowsRead(dto(end), rows.count, rows.truncated, timedOut.get());
    }

    /**
     * A request's own values of variables need the manage permission: a variable is put into the component as text, so its
     * value can change a query or a script. Without it a read takes the project's values, as in the ETL UI.
     */
    private void requireForVariables(Map<String, String> variables) {
        if (variables != null && !variables.isEmpty()) {
            support.requirePermission(Security.MANAGE);
        }
    }

    /** The component's locator after the checks (project access, the component exists), in a transaction of its own. */
    private Locator locator(String projectName, String scope, String name) {
        Scope s = Scope.of(scope);
        return QuarkusTransaction.requiringNew().call(() -> {
            Project project = support.project(projectName);
            support.component(project, s, name);
            return EtlRestSupport.locator(project.getName(), s, name);
        });
    }

    private static ExecutionState run(Execution execution, Integer timeout) throws Exception {
        start(execution);
        return Executions.waitFor(execution.getKey(), timeout);
    }

    private static void start(Execution execution) throws Exception {
        start(execution, null);
    }

    /** Starts the execution; once it has ended, its cleanup runs, then {@code atEnd} (if any). */
    private static void start(Execution execution, Runnable atEnd) throws Exception {
        Executor.getInstance().addExecution(execution);
        Executor.getInstance().runExecution(execution.getKey());
        Executor.getIoPool().submit(() -> {
            try {
                cleanUpAtEnd(execution);
            } finally {
                if (atEnd != null) {
                    atEnd.run();
                }
            }
        });
    }

    /**
     * The answer of {@link #data}, written while the execution runs: the same fields as {@link EtlPayloads.Data}, with
     * execution last, because its final status is only known after the last row. Runs on the request's thread once the
     * response is being written, so an execution only starts when someone is there to read it. CSV and XML are written
     * into the JSON string {@code data} as they come.
     */
    private void stream(Execution execution, String format, int lines, int offset, java.io.OutputStream out, Runnable atEnd) throws IOException {
        ExecutionState state = execution.getExecutionState();
        JsonGenerator gen = json.getFactory().createGenerator(out);
        gen.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
        boolean clientGone = false;
        int count = 0;
        boolean truncated = false;
        try (LimitedRows rows = new LimitedRows(state.getDataChannel(), () -> Executions.finished(state), state::getMetadata, lines)) {
            start(execution, atEnd);
            rows.initialize();
            rows.setFirstRow(offset);
            if (lines > 0) {
                rows.setLastRow((int) Math.min(Integer.MAX_VALUE, (long) offset + lines + 1)); // one more: truncated
            }
            gen.writeStartObject();
            gen.writeStringField("format", format);
            if ("json".equals(format)) {
                gen.writeObjectField("header", rows.current().getColumnNames());
                gen.writeArrayFieldStart("rows");
                for (Row row = rows.next(); row != null; row = rows.next()) {
                    gen.writeObject(row.getColumnValues().stream().map(v -> v != null ? v : "").toList());
                }
                gen.writeEndArray();
            } else {
                gen.writeFieldName("data");
                gen.writeRawValue("\""); // the string's text comes from the writer, escaped
                Writer data = new JsonStringWriter(gen);
                if ("xml".equals(format)) {
                    new XMLWriter(data, Recoder.internalCoding).write(rows);
                } else {
                    new CSVWriter(data).write(rows);
                }
                gen.writeRaw('"');
            }
            count = rows.count;
            truncated = rows.truncated;
            gen.flush();
        } catch (Exception e) { // the answer can't be completed any more: nearly always the client has gone
            clientGone = true;
            log.info("Streaming of data request " + execution.getKey() + " ended early: " + e.getMessage());
        } finally {
            endStream(execution);
        }
        if (!clientGone) {
            try {
                ExecutionState end = Executions.waitFor(execution.getKey(), 60);
                gen.writeNumberField("count", count);
                gen.writeBooleanField("truncated", truncated);
                gen.writeObjectField("execution", dto(end));
                gen.writeEndObject();
                gen.flush();
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
    }

    /** The rows of a streamed read: at most {@code lines} (0: all), and whether there was one more. */
    private static final class LimitedRows extends DataChannelProcessor {

        private final int lines;
        private int count;
        private boolean truncated;

        private LimitedRows(DataChannel channel, BooleanSupplier ended, Supplier<Row> emptyTemplate, int lines) {
            super(channel, ended, emptyTemplate);
            this.lines = lines;
        }

        /** A failed stream ends the rows: the answer stays whole, and its execution tells why rows are missing. */
        @Override
        protected boolean fillRow(Row targetRow) throws Exception {
            try {
                return super.fillRow(targetRow);
            } catch (DataChannelProcessor.StreamFailedException e) {
                return false;
            }
        }

        @Override
        public Row next() throws ComponentRuntimeException {
            if (truncated) {
                return null;
            }
            Row row = super.next();
            if (row == null) {
                return null;
            }
            if (lines > 0 && count >= lines) {
                truncated = true;
                return null;
            }
            count++;
            return row;
        }
    }

    /**
     * Whatever is left of a stream the reader has left: rows or the end mark in the channel would keep the execution
     * blocked for good, so it is stopped and the channel emptied until it has ended.
     */
    private static void endStream(Execution execution) {
        ExecutionState state = execution.getExecutionState();
        boolean stopped = false;
        try {
            while (!Executions.finished(state)) {
                state.getDataChannel().pollTemplate(0);
                var row = state.getDataChannel().poll(100);
                if (row != null && row.values() != null && !stopped) {
                    stopped = true;
                    Executor.getInstance().stop(execution.getKey());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Failed to end data request " + execution.getKey() + ": " + Errors.describe(e), Errors.internal(e));
        }
    }

    /** Writes the text of a JSON string. Throws when the client is gone: the engine's writers would hide an IOException. */
    private static final class JsonStringWriter extends Writer {

        private final JsonGenerator target;

        private JsonStringWriter(JsonGenerator target) {
            this.target = target;
        }

        @Override
        public void write(char[] chars, int offset, int length) {
            try {
                char[] quoted = JsonStringEncoder.getInstance().quoteAsString(new String(chars, offset, length));
                target.writeRaw(quoted, 0, quoted.length);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    /**
     * Closes the stores and the internal connection of a data request once it has ended, also when the request itself
     * has timed out by then. Nothing else does: the delayed cleanup of an ExecutionInfo is left to its runner, and here
     * that is this class, not the JobRunner. The result stays with the state.
     */
    private static void cleanUpAtEnd(Execution execution) {
        try {
            // a loop: this returns at once while the execution is queued, its future does not exist yet
            while (!Executions.finished(Executor.getInstance().getExecutionState(execution.getKey(), true))) {
                Thread.sleep(100);
            }
            if (execution.getExecutionState() instanceof ExecutionInfo info) {
                info.doCleanUp();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Failed to clean up data request " + execution.getKey() + ": " + Errors.describe(e), Errors.internal(e));
        }
    }

    private Response answer(ExecutionState state) {
        return Response.status(Executions.finished(state) ? Response.Status.OK : Response.Status.ACCEPTED).entity(dto(state)).build();
    }

    private static EtlPayloads.Execution dto(ExecutionState state) {
        return QuarkusTransaction.requiringNew().call(() -> Executions.dto(state));
    }

    /**
     * The filter of a data request in the syntax of the filter of a view transform, which the source reads from its
     * parameter; null if there is none. An invalid filter is refused here (400), before the execution.
     */
    static String filterXml(EtlPayloads.DataFilter filter) {
        if (filter == null || filter.conditions == null || filter.conditions.isEmpty()) {
            return null;
        }
        Element xml = new Element("filter");
        xml.setAttribute("type", filter.type != null ? filter.type : "and");
        Map<String, Element> inputs = new LinkedHashMap<>();
        for (EtlPayloads.DataFilterCondition c : filter.conditions) {
            if (c == null || c.column == null || c.column.isBlank()) {
                throw EtlApiException.badRequest("A filter condition needs a column.");
            }
            Element input = inputs.computeIfAbsent(c.column, column -> {
                Element e = new Element("input").setAttribute("nameref", column);
                xml.addContent(e);
                return e;
            });
            Element condition = new Element("condition");
            condition.setAttribute("type", c.type != null ? c.type : "accept");
            condition.setAttribute("operator", c.operator != null ? c.operator : "like");
            if (c.value != null) {
                condition.setAttribute("value", c.value);
            }
            if (c.ignoreCase != null) {
                condition.setAttribute("ignoreCase", String.valueOf(c.ignoreCase));
            }
            input.addContent(condition);
        }
        try {
            String result = XMLUtil.jdomToString(xml);
            new DataFilter(result); // validates
            return result;
        } catch (Exception e) {
            throw EtlApiException.badRequest("Filter is not valid: " + e.getMessage());
        }
    }

    /** CSV as the executions write it, from a header and rows. */
    static String toCsv(List<String> header, List<List<String>> rows) {
        StringBuilder out = new StringBuilder();
        List<List<String>> all = new ArrayList<>();
        all.add(header);
        all.addAll(rows);
        for (List<String> row : all) {
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) {
                    out.append(';');
                }
                out.append('"').append(row.get(i).replace("\"", "\"\"")).append('"');
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    /** The rows of the CSV the executions write: fields separated by ';', in double quotes, a quote doubled. */
    public static List<List<String>> csv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
                any = true;
            } else if (ch == ';') {
                row.add(field.toString());
                field.setLength(0);
                any = true;
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                if (any || field.length() > 0) {
                    row.add(field.toString());
                    rows.add(row);
                }
                row = new ArrayList<>();
                field.setLength(0);
                any = false;
            } else {
                field.append(ch);
                any = true;
            }
        }
        if (any || field.length() > 0) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
