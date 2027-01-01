# Observability: execution logs and traces (OpenTelemetry)

**Living document.** How an ETL execution's log lines reach the database and the UI, and what is traced. It
describes the system as it is; the bugs found while building it are recorded in
`resource/doc-internal/fixes/otel-log-pipeline.md` and `resource/doc-internal/fixes/container-config-phases.md`.

The execution engine itself is described in [`etlcore-architecture.md` §5](etlcore-architecture.md#5-execution-process), the execution entities in
[`colibriweb-architecture.md` §2.2](colibriweb-architecture.md#22-etl-project-job-configuration).

## 1. Summary

- **Logs are the main use.** Every log line written during an ETL execution is stored as an `ExecutionMessage`
  row of that execution, through the OpenTelemetry log pipeline. The UI's live log and the execution history
  read those rows.
- **Baggage carries the execution's identity.** Execution id, locator, log threshold and variables travel as
  OTel Baggage with the context, across thread hops. There is no MDC/ThreadContext anywhere.
- **Traces are optional.** Spans are created (one per dispatched execution, plus database and OLAP calls), but
  nothing is exported unless the `jaeger` profile is active.
- **Metrics** come from Micrometer, not OTel (`quarkus.otel.metrics.enabled=false`).

```mermaid
flowchart LR
  code["ETL code\nlog4j-api logger"] --> jblm["JBoss LogManager"]
  jblm --> otel["OTel log pipeline"]
  otel --> icpt["ExecutionLogInterceptor\nBaggage → record attributes"]
  icpt --> batch["BatchLogRecordProcessor"]
  batch --> exp["ExecutionLogRecordExporter\nthreshold filter, COPY"]
  exp --> db[("executionmessage")]
  db --> ui["live log tail / history"]
```

## 2. Dependencies and configuration

- `colibriweb`: `io.quarkus:quarkus-opentelemetry`, version from `quarkus-bom`. It also brings
  `opentelemetry-jdbc`.
- `etlcore`: `io.opentelemetry:opentelemetry-api` only (compile scope, version from the bom); `etlcomponents`
  gets it transitively. etlcore stays free of Quarkus.

`colibriweb/src/main/resources/application.properties`:

```properties
quarkus.otel.enabled=true
quarkus.otel.traces.enabled=true
quarkus.otel.logs.enabled=true
quarkus.otel.metrics.enabled=false        # Micrometer handles metrics
quarkus.otel.logs.exporter=cdi            # the ExecutionLogRecordExporter bean
quarkus.otel.traces.exporter=none         # no trace export by default
%jaeger.quarkus.otel.traces.exporter=otlp # opt-in: -Dquarkus.profile=jaeger
quarkus.datasource.jdbc.telemetry=true    # spans for the app's own datasource
```

These `quarkus.otel.*` properties and `quarkus.datasource.jdbc.telemetry` are fixed at build time: a deployment's
configuration file or variables cannot change them ([`deployment.md` §3](deployment.md#3-configuration)).

No resource attributes (service name) and no sampler are configured.

## 3. How an execution's identity travels

Attribute keys are constants on `Executor` (etlcore):

| Constant | Key |
|---|---|
| `EXECUTION_ID` | `etl.execution.id` |
| `LOCATOR` | `etl.locator` |
| `EXECUTION_USER` | `etl.execution.user` |
| `EXECUTION_TYPE` | `etl.execution.type` |
| `EXECUTION_LOG_THRESHOLD` | `etl.execution.log.threshold` |
| `EXECUTION_VARIABLES` | `etl.execution.variables` |

1. **`ExecutionController.startSpan(ExecutionState)`** opens an `etl.execution` span (`SpanKind.INTERNAL`) for
   every execution dispatched through `ExecutionController.add()`: root executions and independent parallel
   sub-executions. The span's attributes describe that specific (sub-)execution.
2. **Baggage is inherited, not rebuilt.** `startSpan()` builds from `Baggage.current().toBuilder()` and sets
   `etl.execution.id` only when none is in scope. So a parallel branch keeps the **master execution's id** in
   its baggage: its log lines are stored with the master execution, not with the branch's temporary state row
   (which is deleted after its counters are merged into the parent). Threshold and variables set by an ancestor
   survive the dispatch the same way.
3. **Thread hops:** every submission to a pool wraps the task, `pool.submit(Context.current().wrap(execution))`.
   The same wrap is used at the other async dispatch points: `SFTPHandler`, `PgStreamingPersistence`
   (colibriweb), `TableProcessor`, `StreamUnionProcessor`, `ParallelTransformInputProcessor` (etlcore).
4. **Refinement per step:** `Execution.execute()`, `Load.executeLoad()` and the job components (`Default`,
   `ExternalJob`, `Groovy`, `Loop`, `Parallel`, `Script`, `JobAPI`) put a more specific `etl.locator` (and, where
   set, the log threshold) into the baggage for their scope.
5. **Variables:** `Execution.execute()` serializes the execution's external variables into
   `etl.execution.variables`: one `key=value` per line, sorted, without internal keys (prefix `#`), omitted
   when empty. This covers root executions, serial sub-jobs and parallel branches alike.

Serial (dependent) sub-jobs run as plain nested calls on the parent's thread, do not pass through `add()` and
get no span of their own; they only refine the locator.

**Rule for new code:** an async dispatch that skips `Context.current().wrap(...)` silently loses the execution
id and locator on everything logged behind it.

## 4. The log pipeline

- **Facade and backend.** Application code logs through log4j-api (`LogManager.getLogger(...)`). The runtime
  backend is JBoss LogManager (`log4j2-jboss-logmanager`); `log4j-core` is not in the application. With
  `quarkus.otel.logs.enabled=true`, Quarkus installs a JBoss LogManager handler that forwards every record into
  the OTel log pipeline. `etlcore`'s own `log4j2.xml` is a plain console appender, relevant only outside
  Quarkus.
- **`ExecutionLogInterceptor`** (`colibriweb/.../system/`) is a `LogRecordProcessor` that copies every current
  Baggage entry onto the record as an attribute, then delegates. It wraps the processor that feeds the
  exporter; it is not a second, independent processor. `ExecutionOTelCustomizer`
  (`AutoConfigurationCustomizerProvider`, registered through `META-INF/services`, not CDI: it runs during SDK
  bootstrap) installs it with `addLogRecordProcessorCustomizer`. Quarkus collects CDI beans for
  `LogRecordExporter` and for `SpanProcessor`, but not for `LogRecordProcessor`.
- **`ExecutionLogRecordExporter`** (CDI bean, selected by `quarkus.otel.logs.exporter=cdi`) decides what
  happens to a record:
    - **Threshold filter.** It reads `etl.execution.log.threshold` (a log4j level name, matched against the OTel
      severity's base name) and drops records below it. No or unparseable threshold (`ALL`, `OFF`, none) means
      no filtering. Filtering lives here because one processor cannot veto another's export.
    - **Counters.** It resolves the live `ExecutionState` by execution id and updates its error/warning counts;
      an error fails it (`setFailed`), so its components stop, unless the line carries `etl.execution.failure.handled`: then the engine has failed the run concerned itself. A library's error line that only repeats what the
      component handles itself would fail a run that went on: Spring AMQP's `RabbitTemplate` is switched off
      (`quarkus.log.category`), as the MQ extract reports a lost broker itself and connects again.
    - **Message format.** The stored `message` is `yyyy-MM-dd HH:mm:ss,SSS`, the level right-padded to 5
      characters, ` : `, the body and a newline. `ExecutionMessage.getRawMessage()` strips that prefix for the
      grid; the live tail shows the full line.
    - **Persistence.** One PostgreSQL `COPY` per export batch into `executionmessage`, over a connection from the
      application's own `AgroalDataSource`. Ids come from `executionmessage_seq`
      (`nextval ... generate_series`); column names are read from the database metadata and cached. A batch
      commits on its own, so rows are visible to readers within about a second, not only when the execution
      ends.
- **Flush at the end.** `ExecutionLogInterceptor.flush()` forces the wrapped processor to flush (up to 5 s);
  `ColibriStateManager.save()` calls it when a root execution becomes terminal, so the last batch is stored
  before the state is. Because the counts arrive with the batch, the end of every execution, sub-executions
  included, flushes as well, before its status is derived from the counts (`Execution.endExecution()` through
  `IStateManager.flushLog()`): a warning or error logged in the last moment is in the status, and a job script
  gets the right `isOK()` for a sub-job that failed at its very end.
  `ColibriStateManager.getMessagesText(...)` calls it too, before it reads: a job script
  that asks for the log of the running execution (`state.getLog(...)`) gets every message written so far, and
  the error and warning counts of the state are up to date afterwards.
- **Live log tail.** `ColibriStateManager.getNewMessages(executionId, afterId)` returns the messages after a
  given id. `ETLDataUtil.getMessagesText()` calls it on each tick of the `p:poll` in the log panel
  (`checkMessages()` in `ETLComponentEditor`/`ExecutionModule`) and remembers the last id. `getMessagesText(...)`
  on the state manager serves the REST log endpoint (`/executions/{id}/log`) and the job scripts; its optional
  timestamp is a lower bound.

## 5. Traces

Span creation and export are independent: with `traces.exporter=none`, spans and context propagation work
unchanged and nothing is sent anywhere. With the `jaeger` profile, spans go by OTLP to `localhost:4317`.

| Span | Tracer | Where | Attributes |
|---|---|---|---|
| `etl.execution` | `etl.execution` | `ExecutionController.startSpan()` | execution id, locator, user, type |
| `db.create_table`, `db.drop_table`, `db.query` | `etl.persistence` | `GenericPersistor` | `db.sql.table`, or `db.statement` (capped at 2000 characters) |
| `db.write` | `etl.persistence` | `PersistenceModule`: the batch flush points, not each row | |
| `db.copy` | `etl.persistence` | `PgStreamingPersistence` (colibriweb): one COPY | `db.sql.table`, row count |
| `olap.request` | `etl.olap` | `HttpHandler.httpsend()`, the legacy Palo client's single chokepoint | `olap.operation`, `net.peer.name`, `net.peer.port` |

- **JDBC auto-instrumentation** covers only the application's own Agroal datasource (JPA and the log
  exporter's COPY). ETL target connections are opened through `DriverManager` and are covered by the manual
  spans above.
- **Granularity today:** the trace tree shows structure only where there is parallelism (each parallel branch
  is a nested `etl.execution` span), plus the leaf spans for database and OLAP calls. A retried OLAP request
  shows as two `olap.request` spans.

## 6. Open points

- **Span granularity.** Serial sub-jobs, loads and components have no spans. Undecided: per job step, per
  component or per load; span volume scales with the choice.
- **Persistence paths without spans:** `AbstractStoreBackend.getCurrentRowCount()`,
  `GenericBackend.copyDataAggregated()`, schema create/drop, `copyTable`.
- **OLAP spans** exist only for the legacy Palo client and are deliberately minimal. The embedded fluxolap
  connector ([`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md)) has none.
- **No service name or sampler** is configured.
