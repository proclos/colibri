# etlcore & etlcomponents — Architecture

**Living document.** Started 2026-09-15, sibling to [`colibriweb-architecture.md`](colibriweb-architecture.md). This document covers the ETL engine's two library modules — `etlcore` (the engine core: no Quarkus dependency, kept that way) and `etlcomponents` (concrete component implementations built on etlcore's abstractions). Component tests run whole projects on this engine without the application (`etlcomponents/src/test`, since 2026-12-28; [`development.md`](development.md)). §§2–7 cover etlcore's abstractions; §8 catalogs etlcomponents' registered component types. Deeper etlcomponents-specific mechanics — the `Project`/`IProject` dependency-graph implementation, per-vendor `GenericPersistor` adaptor details — remain a future pass.

How executions are logged and traced (OpenTelemetry) is in [`observability.md`](observability.md).

## 1. What etlcore is

etlcore is the ETL engine's core library — plain Java, no Quarkus/Jakarta EE dependency, embeddable outside colibriweb (it's what makes etlcomponents/colibriweb possible, but also what a future non-web runner could depend on alone). It defines, independent of any UI or persistence technology:

- a **configuration model** — how ETL component types are registered (XSD-declared) and how an XML project file becomes a validated, typed component instance;
- a **component model** — the Locator/Component/Manager composite tree every ETL artifact (connection, extract, transform, load, job, project) is built from;
- a **processor model** — the row-streaming pull pipeline that actually moves data from extract to load;
- an **execution engine** — Execution/ExecutionState/Executor, turning a component into a scheduled, cancellable, observable unit of work;
- an **internal persistence layer** — generic, vendor-abstracted read/write of intermediate working tables;
- an embedded **OLAP client** (`palojlib`) — a Palo/Jedox-protocol client library, the one dependency this module has on a specific external server product today.

Each gets its own section below, in that order — later sections build on earlier ones (execution drives components which drive processors which may use persistence; palojlib is used by both processors and the OLAP-flavored components).

## 2. Configuration model (XSD / XML / IConfigurator)

Two independent schema concerns exist here, easy to conflate: a **type registry** schema (what component types exist at all) and a **per-instance validation** schema (is this one component's XML config well-formed).

The global settings are `Settings` (singleton, values from the host's `ISettingsProvider`). Its directories (root, data directory of the file connections, config) are set once by the host at startup, `Settings.initDirectories` (colibriweb: `TaskController.onStart`, from `colibri.etl.datadir`/`colibri.etl.configdir`), and stay fixed: a second call is ignored with a warning, a deliberate change goes through `Settings.changeDirectories(…, reason)`, logged. They don't depend on the instance, so a `getInstance()` before startup is done does no harm; reading the data directory before it is set fails with a clear message. Until 2026-11 the setters silently did nothing once any code had called `getInstance()`, and one such start left the data directory unset for a whole run on stage.

### 2.1 The type registry: `component.xsd`

`etlcore/src/main/resources/com/proclos/etl/core/component/component.xsd` (namespace `http://schemas.proclos.com/component`) is the schema for `component.xml` registry files. Shape: a root `<components>` wraps `<projects>`/`<jobs>`/`<extracts>`/`<transforms>`/`<loads>`/`<functions>`/`<connections>`/`<scriptapis>`/`<prototypes>` — each a `managerType` (sequence of `<component>`, `@name`-unique). A `<component>` element (`componentType`) declares one registered component *type*: `class` (implementation class, required), `name`, `label`, `status` (production/experimental/deprecated/inactive; all but production are left out of the lists of types for new components, in the editor, the API and the MCP server, while stored components of such a type keep working), `modes`, plus `<parameter name="...">value</parameter>` default values. Registering a new component type is adding one `<component>` entry to the right block of a `component.xml` file — no code change needed for a pure config-driven variant (e.g. a new JDBC-flavored relational connection).

### 2.2 The registry loader: `ComponentFactory` / `ComponentDescriptor`

`ComponentFactory` (`.../component/ComponentFactory.java`) is a singleton, built once at startup: it discovers every `component.xml` under `META-INF/resources/WEB-INF/config/**` plus any bundled `META-INF/com.proclos.etl/component.xml` in jars, SAX-parses and validates each against `component.xsd`, and populates `componentMap<String qname, ComponentDescriptor>` keyed `scope.name`. `ComponentDescriptor` is the resulting plain data holder (`getClassName()`, `getScope()`, `getParameters()`, `getAllowedConnectionTypes()`, `isDefault()/isProductional()/isExperimental()/isDeprecated()/isInactive()`). `ComponentFactory.createConnection/createLoad/createExtract/createFunction/createTransform/createProject/createJob(...)` look up the descriptor, then delegate to a per-scope factory (`ConnectionFactory`, `LoadFactory`, `ExtractFactory`, …) — `ComponentFactory` is a **Factory-of-factories / Registry** combined. A registry file that can't be read or is not valid makes `getInstance()` fail with the file and line, and colibri doesn't start (`TaskController.onStart` asks for the factory first; since 2026-12-28): before, only a log line told that its types were missing in every project.

### 2.3 Per-instance translation: `IConfigurator`

`IConfigurator` (`.../config/IConfigurator.java`, base impl `BasicConfigurator extends Locatable`) is the anti-corruption layer between raw XML and a component's fields — a component never touches JDOM directly. Contract: `setXML(Element, resolvedVariables)`/`getXML()`, `configure()` (build internal structures from XML), `getParameter()/addParameter(Properties)`, `getVariables()/getOwnVariables()`, `getDescriptor()/setDescriptor(ComponentDescriptor)`. One `IConfigurator` subtype per component family (`ConnectionConfigurator`, `LoadConfigurator`, `FilterConfigurator`, `TableSourceConfigurator`, `JobConfigurator`, `FunctionConfigurator`, …) — a **Strategy** pattern, swapped per component type but driven through one uniform interface.

### 2.4 Per-instance validation: `ConfigValidator`, and the persisted tree: `ConfigManager`

`ConfigValidator` (singleton) validates one component's XML against **its own XSD**, co-located next to the implementing class (`<SimpleClassName>.xsd`, falling back to `default.xsd` next to an implemented interface) — distinct from the type-registry `component.xsd` above. `getSchema(className)` reflectively loads a class and returns its XSD (used by tooling/UI to show a type's expected shape). Every per-scope factory calls `ConfigValidator.validate(implClass, config)` right before `initialize()`, gated by `Settings.isValidationEnabled()`. `validateAgainstSchema(implClass, config)` does the same check without that gate, for examples (the component reference's, checked by colibriweb's `EtlReferenceExamplesTest`). A type's XSD that includes `resource.xsd` must not define a type of it again: the schema then doesn't compile and every component of the type fails validation (the `Ldap` extract's `cacheType`, until 2026-12-02).

`ConfigManager` (singleton, backed by a `ConfigPersistor`) is the top-level API over the **persisted XML project tree**: `findElement(Locator)`, `get(Locator)`, `add/removeElement`, `getProject(name)`, `getComponent(Locator, context)` (builds a live component on demand), `createComponent(...)` (cycle detection via a visited-set), and dirty-tracking (`setDirty/isDirty`). `ConfigConverter` handles small ad hoc XML-shape upgrades (legacy→current); `ConfigResolver` does `${var}` variable substitution over an `Element` before it reaches a configurator. Its base is the built-in variables of `DefaultVariables` (`currentYear`, `currentMonth`, `currentDay` from the calendar; another set through `setInstance`), under the caller's extra variables and the context's; a context variable with an empty value takes the built-in one. So a run and a check of a component (a default context, as the editor's save and the ETL API's validate use) both see them, declared or not.

### 2.5 XML → live component, end to end

```mermaid
sequenceDiagram
  participant CM as ConfigManager
  participant Mgr as IManager
  participant CF as ComponentFactory
  participant XF as e.g. LoadFactory
  participant CR as ConfigResolver
  participant Cfg as IConfigurator
  participant CV as ConfigValidator
  participant C as Component

  CM->>Mgr: createComponent(locator, config)
  Mgr->>CF: createXxx(name, manager, context, config)
  CF->>CF: lookup ComponentDescriptor by qname
  CF->>XF: newXxx(descriptor, parent, context, config)
  XF->>C: reflective instantiate (Class.forName)
  XF->>Cfg: addParameter(descriptor/parent defaults)
  XF->>Cfg: setLocator(parent.getLocator(), context)
  XF->>CR: resolve(config, context)
  CR-->>XF: variable-substituted Element
  XF->>Cfg: setXML(resolvedElement, variables)
  XF->>CV: validate(implClass, config) [if validation enabled]
  XF->>C: initialize()
  C->>C: init(), then configurator.configure(), then postInit()
```

Registering a brand-new component *type* only touches `component.xml`/`component.xsd` (§2.1); a new component *instance* (a connection, a job, …) walks the chain above every time it's loaded from a project's XML.

## 3. Component model

Confirmed **Composite** pattern: `IComponent`'s own javadoc describes the project→manager→component tree, and `Locator` paths alternate manager/component segments (`isManager()`: even path length, `isComponent()`: odd length) — the addressing scheme mirrors the tree shape structurally, not incidentally.

```mermaid
classDiagram
  class ILocatable {
    <<interface>>
    +getName()
    +getParameter()
    +getContext()
    +setLocator(Locator, IContext)
    +getLocator()
  }
  class Locatable {
    <<abstract, extends EventSender>>
  }
  class IComponent {
    <<interface>>
    +initialize()
    +getManager(type)
    +getDependencies()
    +isDirty(checkDependencies)
    +test()
    +initProcessor(IProcessor, Facets)
  }
  class Component {
    <<abstract>>
    -Map~String,IManager~ managers
    +addManager(IManager)
    +getPersistentSignature()
  }
  class IManager {
    <<interface>>
    +add(Element)
    +add(IComponent)
    +get(name)
    +getAll()
  }
  class Manager {
    <<abstract>>
    -Map~String,IComponent~ lookup
  }
  class IProject { <<interface>> }
  class IExecutable {
    <<interface>>
    +execute()
    +isExecutable()
  }
  class IConfigurator { <<interface>> }

  ILocatable <|.. Locatable
  Locatable <|-- Component
  Locatable <|-- Manager
  IComponent <|.. Component
  IManager <|.. Manager
  IComponent <|-- IProject
  IComponent <|-- IExecutable
  Component "1" o-- "*" IManager : managers
  Manager "1" o-- "*" IComponent : lookup
  Component ..> IConfigurator : configurator
```

- **`Locator`** (`.../component/Locator.java`) — the universal address (`Vector<String> path`), used for execution identity, caching, persistence table naming, and UI navigation alike (see also [`colibriweb-architecture.md` §3.2](colibriweb-architecture.md#32-xhtml-wiring-convention)). `parse(String)`/`toString()` are the dot-path codec; `isManager()/isComponent()/isRoot()/isEmpty()`, `getRootName()/getRootLocator()/getParentLocator()`, `getPersistentName()/getPersistentSchema()/getPersistentTable()` (cache/persistence key derivation).
- **`Component`** (abstract, implements `IComponent`) holds a `Map<String,IManager>`; `getDependencies(list, recursive)` is the actual **dependency-graph traversal** — it walks every child manager's `getAll()` recursively, guarding against revisits — feeding both `isDirty(checkDependencies)` and `getPersistentSignature(...)` (the cache-key fingerprint: dependencies + resolved variable values + locator's persistent name). `initialize()` is a **Template Method**: it sequences `init()` → `configurator.configure()` → subclass-overridable `postInit()`.
- **`Manager`** (abstract, implements `IManager`) holds a synchronized `LinkedHashMap<String,IComponent>`; `add(Element)` is the creation path (throws `CreationException`); replace/remove fires `fireConfigChanged` (Observer, via `EventSender`/`IChangeListener` — the same mixin `Locatable` inherits, so every component and manager can be listened to for config changes).
- **Component exceptions** (`etl.core.component`), checked, one per phase: `CreationException` (a component made from its XML), `ConfigurationException`, `InitializationException`, and **`ComponentRuntimeException`** for the run phase (a component's run, a connection's `open()`, adding a context). Until 2026-11-10 the last was named `RuntimeException`, which shadowed `java.lang.RuntimeException` in every file that imported it (300+): code there wrote `java.lang.RuntimeException` for the unchecked one, and a `catch (RuntimeException e)` caught the checked one. Renamed; nothing outside the Java sources (ETL Groovy scripts, variables) named it.
- **Errors and logging in ETL code** (rules of 2026-11-25, `resource/doc-internal/plans/error-handling-and-messages.md`):
  every log line of an execution is a line of its execution log, which project authors read, and an ERROR line fails the
  run, so the level is a statement about the run (WARN: skipped or incomplete, counted as a warning). An exception that
  is wrapped keeps its cause: the four component exceptions have `(String, Throwable)` constructors. Texts for authors
  use `util/Errors.describe(e)` (a bug becomes "internal error (…), details in the server log", an empty message the
  type); a log line passes `Errors.internal(e)` as its throwable, so the server log gets the stack of a bug but not of
  every expected failure. The execution log stores only the message; the stack goes to the server log. No `printStackTrace()` or
  `System.out` (they bypass the execution log): `LoggingRulesTest` (colibriweb) checks etlcore, etlcomponents and
  all of colibriweb. A catch that ignores an exception says why in a comment; a fallback that is not the normal case
  logs at DEBUG. A child execution's first error becomes its parent's when the parent has
  none (`ParallelExecutor`).
- **A run fails by `fail`, not by its log** (since 2026-12-28, plan `resource/doc-internal/plans/etl-audit.md`, E1). After an error that
  leaves data out or a step undone, a component calls `getContext().fail(log, reason, cause)` (`IContext`; `Processor.fail` in a processor): it logs
  the ERROR line and calls `ExecutionState.fail(reason)`, which keeps the run's first reason, marks it failed and stops its components at once. Before,
  only colibriweb's log export did that by counting ERROR lines, in batches: a later step could start in between, and etlcore alone ended such a run as
  completed. The count still fails a run for every ERROR line that is only logged. A persistor doesn't know the run: it keeps the reason why rows were
  refused (`IStore.getFailure`), and `Processor.commit` passes it on; `GenericBackend.commit` restores the former table on it. Covered: loads,
  persistence, processors, jobs, and since 2026-12-30 the script APIs (`ScriptAPI.fail`; in a job with `failStatus` `none` the script's next steps still run) and row filters:
  a condition that can't be evaluated, or names a column the source doesn't have, is an exception (before, the row was taken and the condition left out). Contradicting settings are
  refused at the start. `StateManager.flushLog()` stays before the steps that delete or replace data (`ElementLoad`, `CubeLoad`, `GenericBackend`, `Execution`): a project's script may
  report an error with `LOG.error`, which only the log knows. Tests: `FailedRunTest`, `ScriptApisTest`, `FilterErrorsTest` (etlcomponents), with nobody counting the log.
- **Stopping** (`Executor`). `stop` asks a run to end (`statusStopping`, its components see `isExecutable()` false) and after a limit interrupts its thread; one that still waits for a
  thread is aborted. `stopAll`, `reboot` and `shutdown` first abort the waiting runs, which would otherwise start as soon as the others make room (since 2026-12-30). `reboot` and
  `shutdown` then interrupt the rest at once, after `Execution.interrupt()` has told each run so, with the reason: a script that is only interrupted ends without an error, and until
  2026-12-30 such a run was stored as completed. A `Groovy` job closes its script APIs also after an error, which waits for what the script has started in parallel. Tests: `StopTest`.
  The line `fail` writes carries the baggage `Executor.FAILURE_HANDLED`: it is counted as an error but fails no run, since the line of a parallel
  step belongs to its master's log.
- **`failStatus`** (`Execution.FailStatus.of(job)`: the job's own option, else the setting; not handed down to sub-jobs). A job asks
  `Execution.goesOnAfterStep(job, warningsBefore)` after each step, and the end of every job's execution asks it too, for the job that runs it. With
  `none`, `ExecutionState.goOnAfterFailure()` makes the state, which all sub-executions share, executable again and remembers the failure, so the run ends as failed;
  a stopped run stays stopped. `ParallelExecutor` gets the same as `goOn`. The option had no effect from 2026-08-31, when the log moved to OpenTelemetry, to
  2026-12-28; before, `none` also held for all sub-jobs. Aborting a sub-execution no longer sets the shared state to aborted. Tests: `FailStatusTest`.
- **Stored secrets** (`core/util`): `EncryptionUtil` writes `aes1:` + Base64(salt, nonce, ciphertext), AES-256-GCM with a key
  derived (PBKDF2-HMAC-SHA256, 210,000 rounds) from `colibri.etl.encryption.password`. One salt per run of the application;
  derived keys are cached, so a value read often costs one derivation. A missing password, another installation's password or a
  changed value throws with a message that says so; nothing falls back to plain text. `StoredSecrets.protect(xml)` encrypts the
  elements `password` and `clientSecret` still in plain text, except references to variables; colibriweb calls it on every save.
- **`ComponentFactory`** is Factory-of-factories/Registry (§2.2) — an **Abstract Factory** split by component scope, each sub-factory (`ConnectionFactory`, `LoadFactory`, …) itself a singleton.
- **`IExecutable extends IComponent, IExecutableStatus`** — adds `execute()`/`isExecutable()` (cooperative cancellation flag). etlcore's only in-core implementer is `execution.wrapper.Wrapper`; concrete executable types (jobs, loads-as-standalone-executables) live in `etlcomponents`.
- **Dependency graph, split across modules**: the generic recursive walk (`Component.getDependencies`) is etlcore's; the **named, qualified** project-level graph (`IProject.getDirectDependencies/getAllDependencies/getDirectDependents/getAllDependents`) has its contract in etlcore (`.../project/IProject.java`) but its concrete implementation in etlcomponents' `Project` class — worth remembering for the etlcomponents chapter: this is a case where etlcore defines the interface and etlcomponents supplies the only implementation.
- **Patterns in this section**: Composite (Component/Manager/Locator tree), Singleton (`ComponentFactory`, per-scope factories, `ConfigManager`, `ConfigValidator`), Factory Method/Abstract Factory (`ComponentFactory` → per-scope factories), Template Method (`Component.initialize()`), Strategy (`IConfigurator` per family), Observer (`EventSender`/`IChangeListener`/`IConfigurationChangeListener`).

## 4. Processor model

Distinct from the Component/Manager tree above: the processor model is how **data rows** actually flow at runtime. It's a pull-based, decorator-chained cursor abstraction — closer to a lazy iterator chain than a reactive stream.

```mermaid
classDiagram
  class IProcessor {
    <<interface, extends AutoCloseable>>
    +initialize()
    +current() Row
    +next() Row
    +run()
    +getSourceProcessor() IProcessor
    +addPersistor(PersistorDefinition)
    +getOutputDescription() Row
  }
  class Processor {
    <<abstract>>
    #fillRow(Row) bool
    #getRow() Row
    #init()
    #cleanUp()
  }
  class TableProcessor
  class RecodingProcessor
  class FilterProcessor
  class UnionProcessor
  class StreamUnionProcessor
  class TransformInputProcessor
  class ParallelTransformInputProcessor
  class ITreeProcessor {
    <<interface>>
    +getManager() IDimension
  }
  class TreeBuildProcessor
  class TreeManagerProcessor
  class TreeViewProcessor
  class Row
  class IColumn
  class ColumnNode
  class IAliasElement

  IProcessor <|.. Processor
  Processor <|-- TableProcessor
  Processor <|-- RecodingProcessor
  Processor <|-- FilterProcessor
  Processor <|-- UnionProcessor
  Processor <|-- StreamUnionProcessor
  Processor <|-- TransformInputProcessor
  Processor <|-- ParallelTransformInputProcessor
  IProcessor <|-- ITreeProcessor
  ITreeProcessor <|.. TreeBuildProcessor
  ITreeProcessor <|.. TreeManagerProcessor
  ITreeProcessor <|.. TreeViewProcessor
  IProcessor --> Row : produces
  Row "1" *-- "*" IColumn
  IColumn <|.. ColumnNode
  ColumnNode <|-- CoordinateNode
  ColumnNode <|-- ValueNode
  ColumnNode <|-- LevelNode
  ColumnNode <|-- AttributeNode
  ColumnNode <|-- RelationalNode
  IColumn --> IAliasElement
```

- **`IProcessor`** (`.../source/processor/IProcessor.java`, `extends AutoCloseable`): `initialize()`, `current()`/`next()` (advance-and-return, `null` on exhaustion, auto-closes), `run()` (drain for side effects only), `getSourceProcessor()`/`getProcessorChain()` (each processor wraps exactly one upstream — a **Decorator** chain, singly linked backwards), `setFirstRow`/`setLastRow` (offset/limit pushed down the chain), `Facets{INPUT,OUTPUT,HIDDEN,CONNECTION}` (execution-monitoring role), `addPersistor(PersistorDefinition)` (tap every row into a datastore as a side effect while still streaming — see §6). Abstract base `Processor` leaves `fillRow(Row)`/`getRow()`/`init()`/`cleanUp()` as **Template Method** extension points.
- **The mutable-row detail that defines "streaming" here**: a `Row` is typically one reused instance — `fillRow` overwrites its `IColumn` values in place rather than allocating a new `Row` per record. One row of live state flows through the whole chain.
- **`Row`/`IColumn`** (`.../node/`): `Row` is both data carrier and schema template (`IProcessor.getOutputDescription()` returns a metadata-only `Row`). `IColumn extends INamedValue<Object>` carries `getValueType()`, `mimic(IColumn)` (structural copy without the live value), and `getAliasElement()` (`IAliasElement.getOrigin()` — the pre-alias physical name). Concrete column kinds differentiate relational (`RelationalNode`) from multidimensional roles (`CoordinateNode`/`ValueNode`/`LevelNode`/`AttributeNode`).
- **`TableProcessor`** — the literal extract-side read boundary: wraps a JDBC `ResultSet`, builds one `RelationalNode` per result column from `ResultSetMetaData`, and `fillRow()` is a thin `rs.next()` + value-copy loop.
- **Representative decorators**: `RecodingProcessor` (character-encoding conversion), `FilterProcessor` (row/column filtering+reprojection), `UnionProcessor`/`StreamUnionProcessor` (sequential vs. parallel-with-per-thread-`Semaphore` concatenation — the one place real backpressure shows up, needed because `IColumn` values can be live references, not copies; both, like `LoopProcessor`, match the sources' columns by name and an unknown one by its position, `ColumnMatch`), `TransformInputProcessor`/`ParallelTransformInputProcessor` (apply a transform's `IFunction`s per row; `TableTransform.buildInputProcessor` picks the parallel variant when no function `isSerial()` — by default a function with `buffered=false` or with a non-OLAP dependency is serial. The parallel variant keeps one copy of the functions per worker thread (3 `Engine`s) and the rows in flight as plain value arrays; a feeder thread reads the source ahead into them (`ReadAhead`), and `fillRow` returns the rows in source order. The rows are handed over in blocks (since 2026-12-28; before, each row was a task of its own, which made cheap functions slower than in series): one row where the functions are slow, so that all threads get some, up to 64 where they are quick (a block should hold about 0.2 ms of work, measured), and at most 16 blocks. A block that isn't full is handed over as soon as the consumer has nothing else to wait for, so the transform never waits for the source while a row is there: until 2026-10-26 it read the next source row before returning one, which on an endless stream held the last rows of a quiet source back until its next message, record `resource/doc-internal/fixes/live-cleanup-leftovers.md`. The source is read by the feeder only; a close may still close it under the feeder, as with `StreamUnionProcessor`'s producers, and the feeder then ends quietly. Both variants prepare a transform's binding once (`BoundInputs`: arrays instead of a map per row), and `Function.getValue` builds a cached function's key, a string of all input values, once per row), `CachedProcessor` (reads back from a persisted `IStore` instead of the live source), `DataChannelProcessor` (inter-thread/inter-component queue bridge). `Row`'s column list is an `ArrayList` (was a `LinkedList` until a live cube-load investigation traced real CPU cost to `ParallelTransformInputProcessor.fillRow`'s indexed `row.getColumn(i)` loop — O(n) per call on a `LinkedList`, O(n²) over the whole row; `addColumn(int, IColumn)` has no real caller anywhere in the codebase, so the swap to indexed-access-friendly `ArrayList` was safe).
- **Pipeline assembly is runtime and lazy, not a static builder**: `ISource.getProcessor()` is the entry point every component exposes; a downstream component calls its upstream's `getProcessor()` and wraps the result again (extract → optional recoding/caching → transform's `TransformInputProcessor` → load's own `RecodingProcessor`). `IComponent.initProcessor(IProcessor, Facets)` registers each node into a `ProcessorRegistry` keyed by owning component — purely for the execution details (rows and calls per component; their runtimes come from the `ExecutionTimer`, §5), not for assembly itself. The **static** Locator/Component tree and the **ephemeral** per-execution processor chain are deliberately separate constructs, connected only by this registration.
- **Trees are not a parallel model** — `ITreeSource extends ISource` produces an `ITreeProcessor extends IProcessor` (same pull contract, plus `getManager(): IDimension` for whole-tree access); `TreeBuildProcessor`/`TreeManagerProcessor`/`TreeViewProcessor` flatten a hierarchy into `Row`s on demand via an `IModelView` strategy (`ParentChildView`, `FullHierarchyView`, …), so the exact same downstream transform/load processors can consume tree-shaped or relational data alike. Any view carrying attribute columns (`EA`, `PCWA`, `NCWA`, `PCWAT`, `LEWTA`) goes through `TreeViewProcessor.getAttributeRow()`, which -- once it has resolved the attribute selection (every dimension attribute, or the source's explicit subset) -- calls `IDimension.preloadAttributes(Collection<? extends IAttribute>)` (a no-op default, same family as `compact()`/`reserveCells()` below) before the view starts reading per-element values, so a backend with lazily-resolved attribute values ([`joc-flux-embedded-architecture.md` §4](joc-flux-embedded-architecture.md#4-palojlib-interface-adapter-layer)/§6) can bulk-load exactly the requested columns up front instead of paying for each one on first access mid-loop.
- **Attribute keys are ICU-sanitized names, cached per `Attribute`**: element attribute values are stored and looked up by `IAttribute.getKey()` (`IcuCollationUtil.sanitize(name)`), so every `getAttributeValue`/`addAttributeValue` asks for it -- `TreeManager.sort`'s comparator twice per comparison. `Attribute.getKey()` used to recompute it on every call (each allocating a 1 KB buffer, gone since 2026-12-28); it now caches it (`setName` resets it). Found 2026-10-02 by thread-dump sampling a dashboard table sorted in `colibriweb`'s `OlapDataUtil.blockSort` (a `TreeManager` per row block): about half the sort time was key sanitizing; the dashboard load went from ~10.4 s to ~6.9 s. `TreeManager.getElement(name)` still sanitizes the element name per lookup.
- **`TreeManager.addSubtree` commits what is pending**, its own links and any link added before it, whatever the auto-commit; a commit copies each parent's children so far. A loop that alternates `addSubtree` and a link to the same parent is therefore quadratic in the number of subtrees: add all subtrees first, then the links in one call (`addConsolidations`, or `addConsolidation` with auto-commit off and one `commitConsolidations`). Found 2026-11-25 in colibriweb's ranking trees (75,000 members: 14 s, now 0.17 s; plan `resource/doc-internal/plans/dynamic-element-performance.md`); the same was changed in `TreeJoin` (the hook's links; the outputs of dev's four joins identical row by row), colibriweb's Element Selection and Composition. `BatchedLinksTest` (colibriweb) checks that both orders give the same tree.
- **`TreeManager` visits each element once** when it checks for circles, counts levels or collects descendants, links and subtrees (since 2026-12-28; before, once per path, which doubled with every level of a tree with two parents per element). Only the public `getAncestors` still lists an element once per path, as the drivers' dimensions do.
- **`TreeManager` leaves out a link that would put an element below itself**, directly or over its ancestors, with a warning. It compares keys, not
  objects: in a `TreeJoin` the two ends of a link can come from different trees. Tests: `TreesTest` (etlcomponents).
- **Reading a run's details can run the pipeline**: `ProcessorRegistry.getExecutionDetails` asks a tree processor for its elements, and a tree that
  failed is then built again and registers new processors, so it iterates over a copy. `Execution.cleanUp` logs a warning if the details can't be
  collected and goes on: before 2026-12-28 such a run kept the status "running".
- **The dimension filter's result keeps the dimension's order without sorting** (since 2026-11-25): `DimensionFilter.getElementSet` unites the blocks' results in a `HashSet` and walks the dimension's elements once, keeping those in it. Before, a `TreeSet` ordered them with a comparator over a map of every element's position, built per filter, two lookups per comparison: 38 % of a Filter Compilation's time on a 75,000-element dimension; now about 21 % less per build.

```mermaid
flowchart LR
  E["TableProcessor (extract / JDBC ResultSet)"] --> R1[RecodingProcessor]
  R1 --> Cache{Cached?}
  Cache -->|read back| CP[CachedProcessor]
  Cache -->|live| TI["TransformInputProcessor (apply IFunctions)"]
  CP --> TI
  TI --> R2[RecodingProcessor]
  R2 --> L["Load target (processor.run() drives the chain)"]

  subgraph Registry [" per node: IComponent.initProcessor() registers into ProcessorRegistry "]
  end
```

## 5. Execution process

Turns a `Component` (specifically an `IExecutable`) into a scheduled, observable, cancellable unit of work — `com.proclos.etl.core.execution`.

### 5.1 Core contracts

- **`IExecutable extends IComponent, IExecutableStatus`**: `void execute()`, `boolean isExecutable()` — no checked exceptions, no return value; `isExecutable()` is the cooperative-cancellation flag long-running loops are expected to poll.
- **`Execution` (`extends EventSender implements Callable<ExecutionState>`)**: `execute()` does the real work (open state, run the executable, close state); `call()` is a two-line `Callable` adapter (`execute(); return getExecutionState();`) — this is what lets `Execution` be submitted directly to any `ExecutorService`, with the `Future<ExecutionState>` as the caller's handle.
    - **Types:** `ExecutionTypes{STANDARD,TEST,METADATA,OUTPUTDESCRIPTION,DATA}`; the `dependent` flag distinguishes a sub-execution (shares the parent's `ExecutionState`) from an independent one (its own persisted row).
    - **The executable is created lazily** (`getExecutable()`, first use inside `execute()`), never in the constructor: callers register per-run settings -- the preview/test line limit `sample`, `offset`, `format` -- with `setInitializeCallback(..)` after creating the execution and before running it, and the callback is applied to the executable right after it is initialized. With eager creation a callback registered afterwards would never run, and previews would read their whole source.
    - **Consequences:** a configuration error surfaces when the execution starts (state `Invalid`), not when it is created; `isFinished()` means "cleaned up", not "has no executable yet". An `Invalid` run is never cleaned up, so `Executor.getUnfinishedExecutions()` leaves it out by its status.
- **`ExecutionState`** (abstract, `extends EventSender implements IPersistable`) — the run ledger: `isExecutable`, `details: Map<String,IExecutionDetail>`, `objectCache`, `internalConnection`; `open()/close()/cleanUp()/stop()/interrupt()/abort()`; abstract accessors (`getStatus/setStatus`, `getErrors/getWarnings`, `getStartDate/getStopDate`, `getId`, `getParentId`) left to concrete subclasses — etlcore's own `TransientExecutionState` (in-memory) and colibriweb's JPA `ExecutionInfo` (see [`colibriweb-architecture.md` §2.2](colibriweb-architecture.md#22-etl-project-job-configuration)).

### 5.2 `Executor` — factory methods and execution types

`Executor` (singleton, `Hashtable<Long,Execution>` registry) exposes one factory method per `ExecutionTypes`, each building a differently-wrapped `Execution` — a **Factory Method** split by type:

| Method | Type | What it actually runs |
|---|---|---|
| `createExecution(...)` | `STANDARD` | the real `IExecutable`, for effect |
| `createTest(...)` | `TEST` | wrapped in `TestWrapper` — dry-run/validation, no side effects on data targets |
| `createMetadata(...)` | `METADATA` | wrapped in `MetadataWrapper` — column/schema description only |
| `createOutputDescription(...)` | `OUTPUTDESCRIPTION` | wrapped in `OutputDescriptionWrapper` — expected output shape (e.g. UI preview) |
| `createData(...)` | `DATA` | executes a source and returns produced rows inline/streamed |
| `createSubExecution(...)` | `STANDARD`, `dependent=true` | shares an existing parent `ExecutionState` instead of creating a new persisted one |

The four non-`STANDARD` wrapper types are a **Decorator/Adapter** over the target `IExecutable`/`ITreeSource`, and their results stay in memory after completion (`Executor.finishedResults`, a `FinishedResults`): for at most 5 minutes, the most recent 64 and 256 MB characters of data (the newest always stays, however large). Reading does not remove a result, because a state lookup is not a delivery: the log exporter looks up the same execution for its counters and a REST client polls. After that the persisted state answers, without data.

**Data requests: sample, filter, count** (`TableSource.execute()` with `ExecutionTypes.DATA`). The requester
sets parameters on the executable before it runs (`Execution.setInitializeCallback`): `sample` and `offset`
(rows and start), and since 2026-10-09 `dataFilter` and `dataCount`.

- Without a filter the source limits the sample itself where it can (`getProcessor(sample + offset)`). The sample limits the rows read from the sources, so a transform that drops rows can deliver fewer than asked for.
- With the target `STREAM` the rows go through the state's `DataChannel`: a queue of 1,024 rows, so the writer waits for a slow reader and no thread switch happens per row. The source sends a template even when it fails before the first row, because the reader waits for it first. A source that fails ends the stream as failed (`DataChannel.offerEnd` with the reason): its reader, a `DataChannelProcessor`, throws `StreamFailedException` after the rows it got instead of ending as if all had come, and the source marks its own state failed (`setFailed`): the log export counts its error line for the execution the log belongs to, which for a run of a streaming `TableLoop` is the master execution, so the run itself ended as completed (until 2026-12-23: on stage a Live stream stopped during a broker maintenance unnoticed, the other one went on). It offers template and end with a time limit (`offerTemplate`, `offerEnd`, 5 s), as does a source that was stopped, since the reader may be gone; a reader that may come late passes the producer's end as `ended` (the data API, the streaming `TableLoop`). The data API's reader ends its rows at a failed stream, so the answer stays whole and its execution says why rows are missing. The streaming `TableLoop` stops the runs still going when its union ends early (a failed run, a preview, a stop: `ParallelExecutor.stopAll`, not the run that failed itself) and starts no further run; a run waiting for its first row holds the union's start, as the union waits for every run's template. This bounds the rows on their way to the reader, not what a source holds. A cube extract on fluxolap holds one batch of cells for a plain area (`FluxolapCursorExporter`); an area that aggregates still builds its whole result first.
- `dataFilter` is a row filter in the syntax of the filter of a view transform, without scripts
  (`source/filter/DataFilter`). The source then reads without limit, a `FilterProcessor` drops the rows, and
  sample and offset count on the rows that are left. A filter column that does not exist fails the request
  (so does a transform's own filter, since 2026-12-30).
- **Passing the filter on to the database** (`SQLExtract.getRestrictedProcessor`). A relational extract wraps
  its query, `select * from (<query>) data_filter_ where <condition>`, with what `DataFilter.toSqlCondition()`
  gives: of a filter of type "and", per column, numeric ranges and equality with a number (`id >= 10`,
  `id = '5'`), columns with plain names only. That condition is true for every row the filter accepts and may
  be true for more, so the engine still evaluates the whole filter on what arrives; nothing else of a filter
  (text, regular expressions, case, "or", deny) is translated, because databases differ from the engine
  there. If the database rejects the wrapped query, the original one is used. Not for a cached source (its
  cache has to hold all rows) and not with an alias map (the filter names the aliases).
- `dataCount=true` returns the number of rows (of the rows the filter accepts) as the data of the state;
  sample and offset are ignored.
- A failure is put into the state as `firstErrorMessage`, since a data request does not keep its log.
- A table result returned as text is built in memory (`LimitedStringWriter`); one of more than 256 million characters
  fails with a message that asks for fewer rows or a stream. It is never cut off silently.

`DataResource.data` (`POST /api/etl/projects/{project}/{scope}/{name}/data`, colibriweb-architecture.md §3.11)
takes `filter` (`type`, `conditions[]` of `column`, `operator`, `value`, `type`, `ignoreCase`) and `count`, and
rejects an invalid filter before the execution. Only `TableSource` (database sources) reads `sample`; a file extract
applies `offset` but delivers all rows. The API therefore asks for `offset + lines` rows without an offset and cuts
`offset` and `lines` itself, the same for every source.

### 5.3 `ExecutionController` — sync modes and dispatch

`SyncModes{DIRECT,PARALLEL,SINGLE,SERVICE}` back onto three pools: a dedicated single-thread executor (`SINGLE`), the shared CPU pool (`PARALLEL`), the shared IO pool (`SERVICE`). Mode resolution in `add(Execution)`: a job resolves `PARALLEL` if `isParallel()` (or `SERVICE` if forced), else falls back to a context variable or `Settings.getSyncMode()` (global default `SINGLE`) — **most default/legacy sequential executions genuinely serialize on one JVM-wide thread.** `.add()`: open an OTel span/baggage scope → resolve sync mode → dispatch to the matching pool (`Context.current().wrap(execution)` to survive the thread hop) → store the `Future` keyed by execution id. A thread of the CPU pool that waits for other work of the pool does so in `Executor.whileWaiting(...)`, which lets the pool grow by one thread meanwhile: otherwise nested parallel jobs could occupy all threads with waiting.

The pools are static on `Executor`: `IO_POOL` is a virtual-thread-per-task executor (unbounded, for I/O and ad-hoc/test/service work), `CPU_POOL` a fixed platform-thread pool of three times the processor count (parallel jobs). Serial sub-jobs don't use a pool at all: `Default.execute()` runs each child as a nested call on the parent's thread, sharing the parent's `ExecutionState` (`Executor.createSubExecution`). Scheduling of executions is done by colibriweb with Quarkus' scheduler (`TaskController`/`JobRunner`/`CleanupRunner`); Quartz's `CronExpression` is only used to compute next-fire times.

### 5.4 `StateManager`/`IStateManager`

A swappable singleton (`StateManager.setInstance(...)`) over `IStateManager`: `provideState(ExecutionTypes, Locator)` (creates the initial queued-status row), `save()`, `remove()`, `getResult(id)`, `getExecutionDetails(id)`, and `flushLog()` (a no-op by default): `Execution.endExecution()` calls it before `close()` derives the status from the error and warning counts, for an implementation that counts log messages with a delay (colibriweb, see [`observability.md`](observability.md)). **Execution details** (`IExecutionDetail`: rows, calls and runtime per component) are computed from the context's `ProcessorRegistry`. **Runtime is self time from `ExecutionTimer`** (since 2026-10-17; plan `resource/doc-internal/plans/execution-details-timing.md`): every thread keeps a stack of the calls running, and when a call ends its elapsed time minus that of the calls it made is charged to its component's `ExecutionTimer.Account` (`IComponent.getTimeAccount()`, created on first use, which registers the component in its context so it gets a row even without processors). Frames: `Processor.initialize()`/`next()`/`setFirstRow()`/`close()` (the owner's account), `TreeBuildProcessor.run()`, `Load.execute()` (and the two colibriweb loads that don't extend `Load`, `ExcelMultiLoad` and `JasperLoad`), and `Execution.execute()` around the executable, so a job step's own time is its row (scope `jobs`). Work on other threads charges its own accounts (a frame per `ParallelTransformInputProcessor` row calculation and per source read of its feeder, both on the transform's account, the stream union's producers through their processors), and the waiting thread wraps the wait in `ExecutionTimer.pause()` (the parallel transform's next calculated row, the stream union's queue, `DataChannelProcessor`'s channel read, the parallel `TableLoop`'s latches and futures, whose iterations run as sub-executions that charge their own components): the runtimes are **busy time**, their sum can exceed the wall clock. Whatever pulls from whatever, each nanosecond lands on exactly one component; this replaced the processors' own `processingTime` and the per-class subtractions (unions, loops, transform functions, joins, `TableSource`), which made unions negative, charged a lookup's source to the load and lost parallel work. Rows: a tree processor handed over whole (`getManager()`, not iterated) counts its elements, and a load without counted input (OLAP loads read through processors they register as `HIDDEN`) takes the largest row count of its own processors. Accounts are drained when read, so a component registered in two contexts reports its time once. `Execution.cleanUp()` moves them into the state with `IContext.collectDetails()` (once per context, child contexts included) before `fireExecutionFinishing` and the final `save()`, which writes them — so they are part of a parallel child's merge into its master and of the root's final save. `Context.clear()` calls `collectDetails()` too and adds nothing more after it. (Until 2026-10-16 only `clear()` collected them, after the save: the details of components a job ran itself were lost, those of sub-jobs, whose contexts end earlier, were kept.) etlcore's default is the in-memory `TransientStateManager`; colibriweb swaps in a JPA-backed implementation (`ColibriStateManager`, see [`colibriweb-architecture.md` §2.2](colibriweb-architecture.md#22-etl-project-job-configuration)/§3.4) — the same **Strategy**-via-Service-Locator shape as `DatastoreManager` in §6. Errors that are only logged, without `fail` (§3), reach the state with the log, which colibriweb writes in batches: code that decides on `isExecutable()` after its work (the fail-safe swaps of tables and cubes) calls `flushLog()` first.

### 5.5 Triggering flow and cancellation

```mermaid
sequenceDiagram
  participant Caller
  participant Executor
  participant SM as StateManager
  participant Exec as Execution
  participant EC as ExecutionController
  participant Pool as CPU/IO/SINGLE pool
  participant State as ExecutionState

  Caller->>Executor: createExecution(locator, props, ...)
  Executor->>SM: provideState(type, locator)
  SM-->>Executor: ExecutionState (statusQueued)
  Executor->>Exec: initExecutable(), resolves via context.getComponent(locator)
  Caller->>Executor: addExecution(execution)
  Caller->>Executor: runExecution(id)
  Executor->>EC: add(execution)
  EC->>EC: resolve SyncMode
  EC->>Pool: submit(Context.wrap(execution))
  Pool->>Exec: call(), delegates to execute()
  Exec->>State: open() [statusRunning]
  Exec->>Exec: getExecutable().execute()
  Exec->>SM: flushLog()
  Exec->>State: close(), computes final Codes
  Exec->>SM: save(state)
  Exec-->>Executor: fireExecutionFinished (Observer)
  Caller->>Executor: getExecutionState(id, waitForTermination)
  Executor->>EC: getFuture(id).get()
  EC-->>Caller: final ExecutionState
```

**Variables of a job:** before `initExecutable()` creates the context, `Execution` reads the variables the job declares from its configuration alone and adds them to those of the start; a value given with the start wins. Not for an external job, which hands its variables to the other project itself.

Cancellation: `ExecutionState.stop()`/`interrupt()` flip `isExecutable=false` and fire an `executionStopping` event (cooperative — components must poll `isExecutable()`; `ParallelExecutor` uses this to cascade-stop children). A hard-interrupt fallback exists for executions that don't exit: `Executor.removeExecution()`/`stopAndEscalate()` waits up to a timeout, then calls `execution.interrupt()` + `future.cancel(true)`.

Cleanup: `Context.clear()` runs at the end of an execution, part by part (details, processors, child contexts, sources, connections, registration). An error in one part, or in one source or connection, is logged and leaves the others to run (since 2026-12-28), so connections are closed in any case.

Remote jobs: `RemoteJob` runs a job on another installation and `SyncJob` copies project, user, OLAP and portal backups between installations (`RemoteHandler`; all in colibriweb's `com.proclos.etlcomponents.job`). They call that installation's REST APIs with a bearer token of its realm (colibriweb-architecture.md §3.11): one `POST /api/etl/executions`, then `GET /api/etl/executions/{id}` every 5 s until `finished`, its log records after the last message id mirrored into the local execution's log (since 2026-12-30; before by time, which lost lines when the clocks differed). A 401 gets a new token once, so a run may outlast the token's life. A run there that ends other than completed fails the local job. `SyncJob` checks the role stored for the execution's user (`SyncUtil`), which only a web login writes.

Parallel sub-execution: `Parallel.execute()` (etlcomponents) builds a `ParallelExecutor`; each child gets its own independent `Execution`/`ExecutionState` (`setParentId(parent.getId())`), dispatched via the same `Executor.addExecution`/`runExecution` → `ExecutionController.add` path onto the CPU pool. `ParallelExecutor` is itself an `IChangeListener` (**Observer**) merging each child's errors/warnings/details back into the parent on `executionFinished`. On `executionFinishing` the parent takes over the child's stores (delayed removal, read-only reuse) together with the child's internal connection (`ExecutionState.takeOverFrom`); the child still closes that connection when it finishes (no connection stays open during the job), and the parent's cleanup closes the taken-over stores first, one step at a time, closing each step's connection again right after its stores, because dropping a store's table reopens the connection it belongs to; so at most one step connection is open at a time, however many steps there were. Before 2026-11-16 nothing closed it a second time: every parallel step with a cached source left one idle connection to the internal database (`colibristore`) per run (each run of a parallel `TableLoop`, whose runs go through a `ParallelExecutor` since its streaming of 2026-07-31), and stage's nightly job reached PostgreSQL's 400 connections after three nights (`resource/doc-internal/fixes/parallel-store-connection-leak.md`). A context's cleanup with `cacheReuse` NONE drops the tables of its sources' own cache stores, but not the store that is the execution's result (`state.getData()`, a data request with `CSV_PERSISTENCE` such as a run of a parallel `TableLoop` without streaming): the caller reads it afterwards and removes it with the stores it took over (since 2026-11-16; before, such a run whose base source was cached on disk lost its result).

### 5.6 Status lifecycle

```mermaid
stateDiagram-v2
  [*] --> statusQueued
  statusQueued --> statusRunning
  statusRunning --> statusOK
  statusRunning --> statusWarnings
  statusRunning --> statusErrors
  statusRunning --> statusFailed
  statusRunning --> statusStopping
  statusStopping --> statusStopped
  statusRunning --> statusInterrupting
  statusInterrupting --> statusInterrupted
  statusQueued --> statusAborted : never ran
  [*] --> statusInvalid : pre-init failure
  statusOK --> [*]
  statusWarnings --> [*]
  statusErrors --> [*]
  statusFailed --> [*]
  statusStopped --> [*]
  statusInterrupted --> [*]
  statusAborted --> [*]
  statusInvalid --> [*]
```

### 5.7 Design patterns in this section

Command (`Execution` as a `Callable`), State (`ExecutionState`/`ResultCodes.Codes`), Template Method (job types overriding `execute()` around `Execution`'s invariant open/execute/close/cleanUp lifecycle), Observer (`EventSender`/`IChangeListener` for completion callbacks and parallel merge), Singleton/Service-Locator (`Executor`, `StateManager` — swappable instance), Factory Method (`Executor.createXxx`), Decorator/Adapter (`MetadataWrapper`/`OutputDescriptionWrapper`/`TestWrapper`/`ViewSource`).

## 6. Internal persistence layer

etlcore's own generic mechanism for creating/writing/reading **intermediate working tables** during execution — distinct from a user-configured target database connection (that's just a regular `Connection` component). Used for persistent drillthrough stores (so the UI can read source rows back after a cube load finishes), staging tables for joins/lookups that can't be queried directly against their source connection, and iterative/cached reads (`LoopTransform`, `CubeExtract`).

```mermaid
classDiagram
  class IStoreBackend {
    <<interface>>
    +write()
    +commit()
    +close()
    +getCurrentRowCount()
    +populate(IProcessor)
  }
  class IStore {
    <<interface, extends IStoreBackend>>
    +getLocator()
    +getConnectorType()
    +getProcessor()
  }
  class Datastore {
    <<abstract, implements IStore>>
    -PersistorDefinition definition
    -IStoreBackend backend
  }
  class TransientStore
  class IDatastoreManager {
    <<interface>>
    +provide(PersistorDefinition, writeable)
    +get(locator)
    +add(IStore)
  }
  class TransientStoreManager
  class DatastoreManager {
    <<static holder>>
  }
  class AbstractStoreBackend {
    <<abstract, implements IStoreBackend>>
  }
  class GenericBackend
  class IPersistence { <<interface>> }
  class GenericPersistor {
    <<abstract, implements IPersistence>>
    +createTable()
    +insert()/update()/delete()
    +getQueryResult()
  }
  class PersistenceModule {
    <<abstract>>
    +addBatch(stmt)
    +flush(stmt)
  }
  class InsertModule
  class DeleteModule

  IStoreBackend <|-- IStore
  IStore <|.. Datastore
  Datastore <|-- TransientStore
  Datastore --> IStoreBackend : backend
  IStoreBackend <|.. AbstractStoreBackend
  AbstractStoreBackend <|-- GenericBackend
  AbstractStoreBackend --> IPersistence : persistence
  IPersistence <|.. GenericPersistor
  GenericPersistor *-- PersistenceModule
  PersistenceModule <|-- InsertModule
  PersistenceModule <|-- DeleteModule
  IDatastoreManager <|.. TransientStoreManager
  DatastoreManager --> IDatastoreManager : swappable instance
```

- **`IStore extends IStoreBackend`** (`.../persistence/{IStore,IStoreBackend}.java`) splits addressing/read (`getLocator/getSchemaName/getTableName/getConnectorType` — enum `TEMPORARY/PERSISTED_INTERN/PERSISTED_EXTERN/DIRECT`, `getProcessor()/getFilteredProcessor()`) from the writer lifecycle (`write()/commit()/close()/populate(IProcessor)`).
- **`Datastore`** (abstract `implements IStore`) holds a `PersistorDefinition` + a `ReentrantReadWriteLock` + a delegate `IStoreBackend`; `setWriteable()` picks the backend via `PersistenceSelection.select(definition)`; `getKey()` (= `definition.getId()`, else locator string) is the registry key. `setWriteable()` takes the write lock until `commit()`; `abortWrite()` (2026-11-11) ends a write that won't happen (closes the backend, so a streaming COPY ends without rows and is rolled back, and releases the lock). `commit(complete)` (2026-12-28): `Processor` knows whether it read its source to the end with the run still executable; if not (a row failed, the run was stopped or failed), or if rows were lost, a **cache** (transient, mode `TEMPORARY`) is discarded before its lock is released: its table is dropped, it leaves the `DatastoreManager`, and a reader that waited for it gets an error, so the next step reads the source again. A **fail-safe** table is restored then (`PersistorDefinition.isComplete`, asked by `GenericBackend` and `PgStreamingPersistence`; before, the processor committed before anybody had failed the run, and the short table replaced the former one). Other tables keep the rows written so far, and the run fails. Tests: `BrokenOffSourceTest` (etlcomponents), `ApplicationEtlTest.aCacheThatBrokeOffIsReadAgain`, `ApplicationOlapTest.slicesTypesAndPositions`. Two known subclasses: `TransientStore` (etlcore, in-memory) and colibriweb's JPA `StoreInfo` (see [`colibriweb-architecture.md` §2.2](colibriweb-architecture.md#22-etl-project-job-configuration)) — the same **etlcore-defines/consumer-persists** split seen with `ExecutionState`.
- **`DatastoreManager`** is a static holder around a swappable `IDatastoreManager` singleton (default `TransientStoreManager`, an in-memory `Hashtable` keyed by uppercased store id: keys are case-insensitive) — `provide(definition, writeable)` is the factory/lookup entry point every component uses: reuse an existing store or create a fresh `TransientStore`. Reusing it keeps the store's schema and table names where the new definition differs from them only in case (`keepPersistentNames`, since 2026-10-25): names are quoted, so the new case would write a second table and leave the old one behind, which happened when old upper case drill-through stores were reloaded under their cube's case. colibriweb swaps in `ColibriStoreManager`, backing the same interface with JPA-persisted `StoreInfo` rows instead of the hashtable.
- **`GenericPersistor`** (abstract `implements IPersistence`) is the actual SQL-executing backend — **one subclass per DB vendor** (`etlcomponents`: Postgres, Oracle, H2, MySQL, SQL Server, HSQLDB, SQLite), each overriding `setupConnection()`, `getGeneratedKeySyntax()`, `getPrimaryKeySyntax()`. `PersistenceManager.getPersistence(connection)` selects the right subclass reflectively by `connection.getPersistorClassName()` — a **Strategy** pattern for vendor SQL dialects. Table lifecycle: `createTable/clear/dropTable/getTable` (`getTable` creates a missing table and, since 2026-12-30, refuses an existing one that lacks a column of the data, not by case, so mode `update` doesn't empty a table it can't fill; `clear`, since 2026-12-28, empties a table and commits: a delete, in `Postgres` a `TRUNCATE` for ordinary tables from 1 MB on without triggers or rules for deletes, row security or children; if it is refused, or the table isn't free within a second, the rows are deleted; the other databases always delete, as `TRUNCATE` resets generated keys in MySQL and SQL Server; `createTable` replaces a table that exists; `getTable` never drops one: if the table can't be read it only tries to create it, so after a timeout or a lost connection the load fails and the table stays, since 2026-12-28); read: `getQueryResult()`/`getTableResult()` (builds a `TableProcessor`, §4); write: `insert/delete` build/cache `PreparedStatement`s via `InsertModule`/`DeleteModule`, delegating batching to `PersistenceModule.addBatch`. A value that can't be converted leaves out its row with a warning; a batch the database refuses is an error and rolled back.
- **`PersistenceModule.addBatch(stmt)`** is the staging-vs-flush split: rows accumulate in the JDBC statement batch (`stmt.addBatch()`) and only `executeBatch()`+`commit()` every `bulkSize` rows (default 10000, from `PersistorDefinition`); `flush(stmt)` force-executes any remainder at close time.
- **`AbstractStoreBackend`**/**`GenericBackend`**: the sole write-mode strategy implementation (no per-vendor backend — vendor variance lives entirely in `GenericPersistor`). `GenericBackend` adds **aggregation** support: writes into a shadow "temporary" table, then on `commit()` runs a grouped `INSERT...SELECT` (`copyDataAggregated`) merging `sum/min/max/avg/count/first/last` roles back into the real table in one transaction; the table keeps its former rows until then. **Fail-safe**: the table is renamed (or copied, with its own columns) to a backup before the write and comes back when the run fails. If the process dies, the next fail-safe load restores the backup first, unless it is empty (a copy that was not made). A table that is there but can't be kept makes the load fail before anything is changed (since 2026-12-28; test `FormerTableTest`).
- **Data flow**: a component builds a `PersistorDefinition` → `IProcessor.addPersistor(definition)` (§4) → `DatastoreManager.provide(definition, true)` → `store.populate(processor)` pushes rows via `backend.write()` → `GenericBackend.insert()` → `GenericPersistor.insert()` → `PersistenceModule.addBatch` (auto-flushing at `bulkSize`) → `Datastore.commit()` → `backend.commit()` → `persistence.commit(locator)` (final flush + `connection.commit()`).

## 7. OLAP support structures (palojlib)

`com.proclos.palojlib` was an embedded Palo/Jedox-protocol OLAP client (joined by the embedded `fluxolap` connector, [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md)). **Since 2026-11-14 (JOC step 4) its `main` and `http` packages are the Palo driver**, since 2026-11-16 (step 11) the module `joc-palo` of the `joc` submodule (packages `com.proclos.joc.palo`, `.palo.http`, LGPL), which depends on `joc-api`, `joc-core`, fastcsv, the OpenTelemetry API and log4j-api only; Since step 5 it is a JOC driver (`PaloDriver`, `joc:palo://host:port`, found by `ServiceLoader`): etlcore and etlcomponents don't depend on it, colibriweb has it in `runtime` scope, so no colibri code can name a Palo class. `ConnectionManager` asks `JocDriverManager` for every legacy connection (it keeps one per server, user, password and TLS settings; the driver hands the connection out unopened, since `OLAPConnection` trusts the server's certificate before `open()`); the connection's fields go as properties (`user`, `password`, `timeout`, `sslPreferred`, `client`), with the preload settings and `OLAPConnection`'s `acceptGzip`/`reuseSockets` (`OlapConnectionConfiguration.setDriverProperty`; the Palo client keeps them process-wide, as before). Without the module a legacy connection fails with "No OLAP driver for joc:palo://…". `ConnectionManager.shutdown()` shuts every driver down. Three layers: **interfaces** (public API) → **main** (stateful, metadata-caching facades, one per interface) → **http** (stateless wire-protocol handlers) → a single `HttpHandler` socket/CSV chokepoint every operation funnels through.

**The interfaces are a module of their own, `joc-api`** (since 2026-11-13, steps 1 and 2 of `resource/doc-internal/plans/olap-connector-spi.md`): `palojlib.interfaces` and `palojlib.exceptions` live in `joc-api/`, a module with no dependencies at all, so the compiler keeps them to the JDK; etlcore depends on it. The first step towards the JOC API. **Since step 11 (2026-11-16) `joc-api` and the other JOC modules are the `joc` submodule (repository `proclos/joc`), and the value classes moved to `joc-core` (`com.proclos.joc.core`); etlcore depends on both.** **Since step 6 (2026-11-14) everything in `joc-api` is in one package, `com.proclos.joc`** (`palojlib.interfaces`, `.values`, `.exceptions` and the SPI), `PaloException` is `OlapException`, `PaloJException` is `JocException`, `PaloEmptyResponseException` is the Palo driver's (`palojlib.http`, since step 11 `com.proclos.joc.palo.http`), and `joc-api`/`joc-core` are LGPL-2.1-or-later: the contract is [`joc-architecture.md`](joc-architecture.md). The olap4j wrappers, which also see `org.olap4j.OlapException`, name ours `com.proclos.joc.OlapException`. What the earlier steps changed (package names as they were then):

- **Moved into `palojlib.interfaces`**: `ReadControl` and `VirtualElement` (from `palojlib.main`), and own declarations of `IExecutableStatus` (before in `etl.core.execution`) and `IAttributeManager` (before in `etl.core.node.tree`); etlcore uses them from there.
- **`IElement` no longer extends etlcore's `INamed`** (it declares `getName()` itself); the hierarchy views have an `IElement` overload of `fillColumn`.
- **`IDimension` lost `copyOf`, `asTreeManager` and `getExporter`.** `copyOf` and `getExporter` are on `ITreeManager` (etlcore); `TreeManagers.copyOf(dimension, elements, idGenerator)` copies any dimension into a tree manager (a tree manager copies itself, any other dimension through `TreeManager.copyOf(IDimension, …)`, which keeps the ids, links and weights and preloads the values once; since 2026-11-14, before that the copies got new ids). `TreeManagers.exporter(dimension)` gives a tree manager's exporter (the loads use it on what a tree view hands out). `asTreeManager` had no caller.
- **`IDimension.getKey(String)` is abstract**: the ICU key (`IcuCollationUtil.sanitize`, case folding and NFKC, trimmed) was its default and is now implemented by `TreeManager` and the olap4j `DimensionWrapper`, with the same result.
- **`ConnectionType.applicationDefault()`** (it reads `Settings`) moved to `ConnectionConfiguration.applicationDefault()`, with `DEFAULT_PROPERTY`; `IConnectionConfiguration.getConnectionType()`/`setConnectionType` are no longer default methods.
- **Value classes in `palojlib.values`** (`joc-api`, step 3, 2026-11-14): `Cell`, `PathKey`, `CellLoadContext`, `ConnectionInfo`, `DimensionInfo`, `UserInfo` and `ClientInfo` moved there from `palojlib.main`. Plain data with no dependencies; the drivers build them without etlcore.
- **The driver SPI** (`com.proclos.joc`, step 3): `JocDriver` (a driver: its name is its URL scheme, `connect(url, properties)`, `capabilities()`, `shutdown()`), `JocDriverManager` (finds drivers by `ServiceLoader` and takes drivers registered by hand, like `java.sql.DriverManager`), `JocConnectionProperties` (user, password and each driver's own settings) and `JocUrl` (`joc:<driver>:<rest>`).
- **What stayed in colibri** (step 4): `ConnectionManager` (the facade: cache, settings, preload, shutdown) is `etl.core.olap.ConnectionManager`; colibri's configuration with the application default `colibri.olap.connectionType` is `etl.core.olap.OlapConnectionConfiguration`, a subclass of the plain `palojlib.values.ConnectionConfiguration` (joc-api, type flux unless set). `CellExportContext`, `DatabaseInfo`, `CubeInfo` and `Rule` moved to `palojlib.values` too. The Palo `Connection` takes its preload settings as properties (`preload`, `preload-delay`, from `colibri.olap.preload`/`preloadDelay`, `ConnectionManager.paloProperties()`) and runs its background work on virtual threads of its own (`PaloExecutors`) instead of colibri's pools.
- **The Palo `Dimension` extends joc-core's `TreeDimension`** (step 4, like fluxolap's), names looked up by `IcuKeys` (the same ICU keys as before). `PaloDimensionAgainstServerTest` (colibriweb; runs with `PALO_TEST_HOST`/`PALO_TEST_PORT`, e.g. against a Palo server's image) builds a dimension, reloads it from the server and compares it with the cache and with the same dimension on fluxolap. It found that `renameElement` sent the dimension's name and `rename` the current name to the server (fixed 2026-11-14). Palo has no numeric attribute values of its own on consolidated elements: it reads them as the children's weighted sum and spreads a written value over the children; fluxolap stores them as written. Left as it is (numeric attributes are not in use): [`joc-flux-embedded-architecture.md` §6.3](joc-flux-embedded-architecture.md#63-attribute-values-are-loaded-lazily).
- **`joc-core`** (module, step 3 as `joc-support`; step 11 renamed it and moved the value classes there): `ElementTree` and `TreeDimension` (`com.proclos.joc.core`), the element cache drivers build their dimensions on, written new rather than split out of `TreeManager` (whose tree classes come from Jedox's ETL server, plan §7.4). `TreeManager`'s behaviour is the specification, checked by `ElementTreeMatchesTreeManagerTest` (colibriweb) on the same operations. The test found three `TreeManager` bugs, fixed on 2026-11-14 (the same behaviour in both now): `clearConsolidations` (so `updateConsolidations`, `removeAllConsolidations`) didn't make the elements roots again, a rejected link (cycle, self link, duplicate) still took its child out of the roots, and relinking kept a child's old weights. An element without a parent is always a root now; the roots keep their order and new ones follow in element order. Deliberate difference: `setAutoCommit(false)` buffers nothing in `TreeDimension`.

```mermaid
classDiagram
  class IConnectionManager { <<interface>> +getConnection(config) }
  class IConnection { <<interface>> +open() +getDatabaseByName() }
  class IDatabase { <<interface>> +getCubeByName() +getDimensionByName() +load()/isLoaded() }
  class ICube { <<interface>> +getCell(path) +getCellsExporter() +loadCells() }
  class IDimension { <<interface, extends IAttributeManager>> +getElements() +getRootElements() }
  class IElement { <<interface>> +getChildren() +getWeight(parent) }
  class ICellsExporter { <<interface>> +hasNext() +next() }

  class ConnectionManager { <<singleton, etl.core.olap>> }
  class Connection
  class Database
  class Cube
  class Dimension { <<extends TreeDimension>> }

  class ConnectionHandler
  class DatabaseHandler
  class CubeHandler
  class DimensionHandler
  class ElementHandler
  class HttpHandler { +httpsend() +send() }

  IConnectionManager <|.. ConnectionManager
  IConnection <|.. Connection
  IDatabase <|.. Database
  ICube <|.. Cube
  IDimension <|.. Dimension
  ICube --> IDimension : dimensions
  IDimension --> IElement
  ICube --> ICellsExporter

  Connection *-- ConnectionHandler
  Database *-- DatabaseHandler
  Cube *-- CubeHandler
  Dimension *-- DimensionHandler
  Dimension *-- ElementHandler
  ConnectionHandler --> HttpHandler
  DatabaseHandler --> HttpHandler
  CubeHandler --> HttpHandler
  DimensionHandler --> HttpHandler
  ElementHandler --> HttpHandler

  Connection "1" --> "*" Database
  Database "1" --> "*" Cube
  Database "1" --> "*" Dimension
```

- **Domain model** (confirmed): Connection → Database[] → (Dimension[], Cube[]); a Dimension holds Elements in a parent/weight consolidation DAG (`IConsolidation`); a Cube references a Dimension[] and exposes Cells at `IElement[]` coordinate tuples, one element per cube dimension.
- **Cell values** (`main/Cell`): a numeric cell's value is whatever its reader stored, text from Palo's HTTP API, a `Double` from fluxolap's connector. `getValue()` returns a `Double` as it is and parses anything else (since 2026-11-09; before, every read went through `toString()` and `parseDouble`, millions of times in a large colibri View, see `colibriweb-architecture.md` on dynamic elements in a query). A `Float` would be parsed from its text, as before, since its `doubleValue()` differs (0.1f).
- **Facade-over-wire-protocol pattern**: each `main` class (`Connection`, `Database`, `Cube`, `Dimension`) implements exactly one core interface and owns exactly one matching `http` handler doing the actual network calls — `Dimension` (the biggest class, 880 lines) additionally `extends TreeManager`, reusing etlcore's generic tree/attribute machinery (`ITreeManager`/`IAttributeManager`, the same base the `DynamicElement` overlay in [`colibriweb-architecture.md` §3.6](colibriweb-architecture.md#36-dynamic-elements) builds on) rather than a bespoke tree structure.
- **The wire protocol** (`HttpHandler.httpsend()`): opens/reuses a pooled `Socket`, writes a bare `GET <path>?params&sid=... HTTP/1.1` request line (no full HTTP client), parses the response via a custom `HeaderParser`, and reads the body as **semicolon-delimited CSV** — a legacy custom protocol, not XMLA or REST/JSON (a comment in the file notes it's slated for replacement as part of the planned Palo-server-in-Rust rewrite, the embedded `fluxolap` engine, see [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md)). Errors come back as a CSV row prefixed `PALOERROR<code>`. `send()` wraps `httpsend()` with resilience: retries once on I/O failure, and transparently re-logs-in and resends on a `1015` (invalid session) error.
- **Client-side caching at every layer**: `Connection.databases` (loaded once at `open()`), `Database`'s dimension/cube name+id maps (loaded on `load()`), `Dimension`'s inherited tree/consolidation cache — plus `isLoaded()/isDirty()/checkUnload(expiry)` supporting lazy load and time-based eviction (`ConnectionManager.cleanup(dbExpiry, dimExpiry)`).
- **Transferred databases** (`etl.core.connection.TransferredDatabases`, 2026-10-29; in `palojlib.main` until 2026-11-13): a provider the application sets (colibriweb: its `olaptransfer` table, `colibriweb-architecture.md` §3.14) tells whether an OLAP database is a copy taken from another installation; `AbstractOlapLoad.execute` (etlcomponents) skips every OLAP load into such a database with a warning instead of failing on its read-only flag, so a project runs unchanged where the database is calculated and where it is only copied. No provider: no database is a copy.
- **Element meanings for AI models** (2026-11-27): `DimensionMetadataUtil.ATT_MEANING` (`#_meaning_`), a text per element
  where its name doesn't say what it is, loaded by a `DimensionLoad` from a source column of that name like any
  attribute, or from the load's own option `<meanings><meaning element="…">text</meaning></meanings>` (load level: a
  child of `<dimension>` would change `DimensionConfigurator.getImplicitMode`): `DimensionLoad.writeMeanings` writes
  them after the attribute step, so they win over a source column; where the source delivers no such column it also
  removes meanings no longer configured (values read with `preloadAttributes`); unknown elements are a warning.
  Internal (`#`), so KJUB's attribute lists leave it out. Read by colibriweb's KJUB MCP server (cube profile,
  `find_elements`; `colibriweb-architecture.md` §3.17); written in the editor's meanings panel (§3.18 there).
- **Plan dimensions** (2026-10-29, roles from the metadata since 2026-11-11): `DimensionMetadataUtil.DimensionTypes.PLAN`. The actual element (the real data) is the dimension's metadata `MASTER`, written by `DimensionLoad.planActual` (option `master`; without it the former actual element, else the first leaf; a missing or consolidated one fails the load; a replaced actual element is locked); every other leaf is a variant, consolidations are comparisons. `ATT_PLANSTATE` (`#_planstate_` = `open` or `locked`) holds a variant's state, open when missing; `AttributeLoad` never deletes that attribute (modes `create`, `update`). `util.PlanDimension(database, dimension)` reads the roles (actual element, variants, open or not) and sets a variant's state; without a valid actual element nothing is a variant, so nothing is written by users.
- **Cube loads keep plan variants** (`CubeLoad.protectPlans`): for a cube with a plan dimension the cube isn't recreated (`CREATE` on an existing one becomes `UPDATE`, changed dimensions are refused), `CREATE`/`UPDATE` don't `clear()` the cube but clear each plan element's slice when its first row arrives (`clearPlanSlice`, `clearCells` with only the plan dimension given), and `failSave` is off.
- **Planning writes** (2026-10-29): `ICube.writePlanCell(path, value, PlanWriteMode)`, `ICube.copySlice(dimension, from, to, factor)` and `ICube.rollbackLock(lockId)` (undo an area lock's writes), `default` methods that throw `JocUnsupportedException` (capability `PLANNING`, [`joc-architecture.md` §2.1](joc-architecture.md#21-capabilities)); only the embedded engine implements them. `PlanWriteMode` (proportional, set each, add each, equal, percent) is separate from the cube loads' `SplashMode`, which the Palo path uses.
- **Read time limit and cancel** (2026-10-29): `ICellExportContext.getReadControl()` (a `default`, `null` = none, which is what ETL reads get) carries a `ReadControl` (`com.proclos.joc`): the deadline, fixed when the control is created so every read of one user request shares it, and `cancel(by)` from any thread. A backend that reads in one long native call registers a hook with `onCancel(Runnable)` that stops it and throws `OlapReadCancelledException` (`timedOut()` tells deadline from cancel); one that can't stop a read (legacy Palo) ignores the control, and the caller's `check()` between reads still ends the request. colibriweb's `OlapReadRegistry` creates the controls ([`colibriweb-architecture.md`](colibriweb-architecture.md)), the fluxolap connector stops the engine read ([`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md)).
- **`PathKey`** (`com.proclos.joc` in `joc-api` since 2026-11-14, `palojlib.main` since 2026-11-10; before in colibriweb's `olap` package): a cell path as an immutable `List<Integer>` over an `int[]` with its hash computed once, equal to any `List` with the same ids (so it meets `ArrayList` keys in the same map). Backends with many cells use it for `ICell.getPathIds()` (fluxolap), colibriweb's OLAP calculation for its cell maps; `PathKey.at(path, i)` reads an id without boxing.
- **Virtual elements** (2026-11-10): `ICellExportContext.getVirtualElements()` (a `default`, `null` = none) gives per cube dimension elements that exist only for one read (`VirtualElement` in `com.proclos.joc`: the caller's id and name, real child ids, weights; equal by content), summed by the backend like consolidations; the cells name them by the caller's id and name. Only where `ICube.supports(JocCapability.VIRTUAL_ELEMENTS)` is true (fluxolap; `joc-flux-embedded-architecture.md` §3), ignored elsewhere; not with `isOnlyBases()`. ETL reads don't use it; colibriweb's dynamic elements do (`colibriweb-architecture.md` §3.5).
- **Cell markup title** (2026-10-29): `ICellMarkup.getTitle()` (a `default`, `null`) is a text explaining a cell; colibriweb's view table shows it as the cell's tooltip (the forecast of a Time Comparison element, `colibriweb-architecture.md`).
- **Read-only databases**: `IDatabase.isReadOnly()`/`setReadOnly(boolean)` are `default` methods (default `false`, no-op setter) that legacy `Database` never overrides, so a legacy database can never actually become read-only (the fluxolap backend persists the flag in its own registry). `IDatabase.checkWritable()` is a third default (throws `JocException` if `isReadOnly()`) that every write method on `IDatabase`/`ICube`/`IDimension` calls first — see [`joc-flux-embedded-architecture.md` §4](joc-flux-embedded-architecture.md#4-palojlib-interface-adapter-layer) for the one backend (`FluxolapDatabase`) that gives `isReadOnly`/`setReadOnly` a real, stateful override.

```mermaid
sequenceDiagram
  participant Caller as OLAPConnection (etlcomponents)
  participant CM as ConnectionManager
  participant Conn as Connection
  participant CH as ConnectionHandler
  participant HH as HttpHandler
  participant Srv as Palo/Jedox server

  Caller->>CM: getConnection(IConnectionConfiguration)
  Note over CM: picks the backend from the configuration's ConnectionType (palo = this diagram, flux, or flux-http); a configuration that sets none gets the application property colibri.olap.connectionType (if unset: flux when the embedded driver is there and its licence check lets it open, else flux-http) -- see joc-flux-embedded-architecture.md
  CM-->>Caller: cached or new Connection
  Caller->>Conn: open()
  Conn->>CH: open() / getDatabases()
  CH->>HH: send(login) / send(/server/databases)
  HH->>Srv: GET ...&sid=... (raw socket)
  Srv-->>HH: CSV response
  HH-->>CH: parsed rows
  CH-->>Conn: cache databases
  Caller->>Conn: getDatabaseByName(db)
  Note right of Conn: cache hit, no network
  Caller->>Conn: database.getCubeByName(cube)
  Caller->>Conn: cube.getCell(path) / loadCells(...)
  Conn->>CH: (via Cube) CubeHandler.send(...)
  CH->>HH: send(/cube/cell/value ...)
  HH->>Srv: GET (retries/relogin on 1015)
  Srv-->>HH: CSV response
  HH-->>Caller: ICell / ICellsExporter
```

## 8. etlcomponents: component inventory

etlcomponents supplies etlcore's abstract component model (§3) with the concrete, registered implementations a project's XML can actually instantiate. Every entry below is registered in `colibriweb/src/main/resources/META-INF/resources/WEB-INF/config/standard/component.xml` (validated against `component.xsd`, §2.1) — that file, not this list, is the authoritative source; treat this inventory as a snapshot to re-derive from the registry if it drifts. Descriptions are grounded in each implementation class, not just the registry's parameter defaults.

**Which registry.** `standard` names only classes of etlcore and etlcomponents, which run without the application (`StandardRegistryTest` checks it, and that each schema compiles). Components that use colibriweb's code or work only with a colibri installation are in its package `com.proclos.etlcomponents` and in the registry `config/proclos/component.xml`: the connections `ColibriModel` (its settings come from the application), `ColibriDrill` (the installation's drill-through database) and `SAPED` (inactive, one SAP export format), the extract `CubeView`, the load `Jasper`, the jobs `RemoteJob` and `SyncJob`, the script APIs `DrillthroughAPI` and `ProjectAPI`. Until 2026-12-28 the connections `BinaryFile`, `GoogleAnalytics` and `MQ`, the extracts `GoogleAnalytics` and `JsonTree` and the loads `Excel` and `ExcelMulti` were there too, though they needed none of it (the Excel loads only the writing part of `ExcelHelper`, now `ExcelWriter`).

### 8.1 Connections (`com.proclos.etl.components.connection`)

All connection types extend etlcore's abstract `Connection` (implements `IConnection`), giving the shared `open()`/`close()`/`test()` lifecycle and host/port/user/password/timeout handling. `IRelationalConnection.setReadOnlySession` (default: nothing) makes the sessions a relational connection opens from then on read-only: `RelationalConnection` sets the JDBC flag and, for PostgreSQL, MySQL and MariaDB, `SET SESSION … READ ONLY` (committed around it when auto-commit is off) on every JDBC connection it opens; each is its own (`DriverManager`, no pool). Used by the ETL API's ad-hoc reads (`colibriweb-architecture.md` §3.11). The relational family additionally routes through `RelationalConnection`, whose `getPersistorClassName()` reads the registry's `persistorClass` parameter to select its `GenericPersistor` adaptor (§6); file-based connections instead go through `FileLocationManager`, abstracting FILESYSTEM/URL/FILEMANAGER/S3/SFTP access behind a common `IFileLocation`. `URLHandler` keeps one cookie store per login (set as the JVM's default only while the connection is created, which then keeps it); time limits for URL and SFTP come from `Settings.getConnectTimeout`/`getReadTimeout` (`colibri.settings.connections.*`).

#### OLAP connections
- **Olap** (`OLAPConnection`) — the installation's own OLAP engine (fluxolap, or the Palo server while it is the fallback) via `etl.core.olap.ConnectionManager` (§7), which shares one connection per engine; the component names the database.
- **Jedox** — deprecated alias, same implementation as Olap.
- **External OLAP servers** (`OLAPDriverConnection`, since 2026-11-16) — one class for every JOC driver; each registration in `component.xml` presets it with fixed parameters (`#joc`, the URL template `#url`, `#catalog`, `#slicing`; [`joc-architecture.md` §3.1](joc-architecture.md#31-the-drivers)). Registrations: **Palo** (a remote Palo server with user and password, `//${host}${:port}`; writes), **OlapXmla** (any XMLA server; the host is the endpoint URL), **Lucanet** (`LucanetConnection`, a class of its own only for its XSD: `${scheme}://host:port/xmla/database=<database>`, catalog from `virtualDB`). The XMLA ones are read-only (no `WRITE`), so OLAP loads on them are refused at init. The connection is opened on first use and closed with the component (`close()`, which logs out of a Palo server) when the execution's context ends; unlike `Olap`, nothing is shared. Dimension metadata (type, master attribute) is read only where the driver can write (Palo). An OLAP connection component is closed by its owner only (the execution's context; KJUB's holder of external connections, `colibriweb-architecture.md` §3.5): since 2026-11-16 `AbstractOLAPConnection.getDatabases` no longer closes it after listing the databases. The tree cache's `node.tree.Element` keeps an element's caption (`IElement.getCaption()`, XMLA's member caption) on `copyOf()` and on `TreeManager`'s copies. Until 2026-11-16 the XMLA ones were `OLAPXmlaConnection` with the subclasses `JedoxXmlaConnection` and `LucanetConnection`; `JedoxXmla` was removed then (Jedox servers no longer offer XMLA).

#### Relational / JDBC connections

**Drivers.** colibri ships the JDBC drivers whose licences allow it (H2, HSQLDB, MariaDB, MySQL, PostgreSQL, SQL Server, SQLite). Others (Oracle, Db2, MaxDB, Ingres, anything for GenericDB) come from the administrator's directory (`etlcore` `connection/ExternalJdbcDrivers`, since 2026-12-17; `COLIBRI_JDBC_DRIVERS_DIR` or the system property `colibri.jdbc.drivers.dir`, the image sets `/opt/colibri/jdbc-drivers`, `deployment.md` §4.4). `RelationalConnection.connect2Relational` calls `ExternalJdbcDrivers.load(driverClass)` before `DriverManager.getConnection`: a class the application's loader has is used as it is; else the directory's jars, read into a `URLClassLoader` of their own, supply it. Every driver their `META-INF/services/java.sql.Driver` declares, and a class a connection names, is registered with `DriverManager` through a `Shim` (DriverManager hands a driver only to callers whose class loader sees its class). The directory is read again when its jars change (names, sizes, times), the old shims deregistered: a jar added or replaced needs no restart. Until 2026-12-17 the Ingres driver was bundled; its versions from 11 on are under Actian's commercial licence, which forbids redistribution (`resource/doc-internal/legal/README.md`). Tests: `ExternalJdbcDriversTest` (a driver compiled into a jar of a temporary directory).

- **GenericDB** (`GenericDBConnection`) — free-form JDBC connection for arbitrary drivers/URLs; at runtime it looks up a registered connection descriptor whose driver class matches, else one whose URLs start the same (`ComponentDescriptor.getAllProtocols`; driver classes have been renamed, the registry has the old names), and if found borrows that type's server name and persistor for adaptor behavior.
- **Postgresql** (`PostgresqlConnection`) — JDBC connection to PostgreSQL (`jdbc:postgresql://host:port/db`) via `DriverManager`, paired with the `adaptor.Postgres` persistor for batch writes.
- **Mysql** (`MySQLConnection`) — JDBC connection to MySQL, auto-appending `zeroDateTimeBehavior=convertToNull` and `serverTimezone=UTC` unless overridden, with `adaptor.Mysql` for inserts.
- **MariaDB** — same implementation class as Mysql, registered as an alternate driver protocol (`jdbc:mariadb`). Streaming (`fetch` `buffered`) differs: MySQL Connector/J streams on the fetch size `Integer.MIN_VALUE`, which MariaDB Connector/J 3 refuses, so `jdbc:mariadb:` uses 500 (`MySQLConnection.createStatement`).
- **Maxdb** / **Db2** / **Ingres** (`RelationalConnection`) — plain generic JDBC connections (`jdbc:sapdb`, `jdbc:db2`, `jdbc:ingres` respectively) with no vendor-specific overrides beyond the shared `host:port/database` URL builder.
- **Oracle** (`OracleConnection`) — JDBC connection using Oracle's `@host:port/service` (or legacy `:service`) syntax, falling back automatically on connect failure, paired with `adaptor.Oracle`.
- **Sqlserver** (`SQLServerConnection`) — JDBC connection to SQL Server via `;database=` syntax, supporting Windows Integrated Security (falls back to `sqljdbc_auth.dll`) when no credentials/`integratedSecurity=true` is set, paired with `adaptor.Sqlserver`.
- **Hsqldb** (`HsqlConnection`) — JDBC connection to HSQLDB in Embedded, Server, or file-relative modes (auto-appends `shutdown=true`), backed by `adaptor.Hsqldb`.
- **H2** (`H2Connection`) — JDBC connection to H2 in Embedded/Server_Tcp/Memory modes; on open it registers custom `FIRST`/`LAST` SQL aggregate functions and can drop the on-disk database files, using `adaptor.H2`.
- **H2Memory** — same implementation class as H2, registered as an alternate restricted to Memory mode only.
- **Sqlite** (`SqliteConnection`) — JDBC connection to a local SQLite file, embedded-only (no server mode), backed by `adaptor.Sqlite`.

#### The `ssl` option (since 2026-12-17)
etlcore's `SSLUtil` maps a connection's `ssl` option (`SSLModes`: `verify`, `trust`, `off`) to TLS per connection: `apply(URLConnection, mode)` puts the trust-all socket factory and an any-name host name verifier on an `HttpsURLConnection` for `trust` (file reads by `URLHandler`, Soap's WSDL read and call), `context(mode)` gives the `SSLContext` for an `HttpClient` (`RemoteJob`'s `RemoteHandler`, for its OIDC login too); both come from JOC's `JocTls`, and `OLAPDriverConnection` passes `ssl=trust` to the JOC driver (XMLA, flux-http). `verify` and `off` are the JVM's checks. Nothing sets a JVM default. Before, `trust` stored the server's chain in a keystore named by `<configDir>/ssl.properties` and made a context trusting only that keystore the default of every `HttpsURLConnection` (public sites then failed until a restart), and file reads pinned TLS 1.2 (`colibri.settings.encryption.sslContext`, removed); record `resource/doc-internal/fixes/ssl-trust-mode.md`. A private CA belongs in the JVM's trust store (`deployment.md` §4.5). SFTP's `trust` (any host key) is `SFTPHandler`'s own.

**Uploads over SFTP** (colibriweb's `SFTPHandler`, since 2026-12-20): data runs through a pipe to a transfer in a thread of its own. Closing the writer waits for the transfer and fails when it failed, and the end of an interrupted download is an error, not the end of the file. The regular expression of a directory filters files, not the folders a recursive search goes through.

**Is the file there?** `IFileLocation.exists` answers for the file system, SFTP, S3 and the file manager, and throws when the location can't be asked (no connection, wrong login), so a load never replaces a file it only couldn't reach. The loads `Excel` and `ExcelMulti` use it (`ExcelOutput`; `ExcelWriter` writes the rows, and colibriweb's `ExcelHelper` shares its number, clearing and sizing functions): a workbook that is there but can't be opened is an error, and the new content is complete before the file is opened for writing. They write with `ExcelConnection.getOutputSslMode()`: the connection's `ssl`, but `trust` without the option, because `SFTPHandler` checks the host key for every other mode. `FileLoad`, `JsonLoad` and `XMLLoad` add to a file the same way (`exists()` of their connections); `XmlFileConnection.save`, which `XMLTreeLoad` uses too, also fails when the document that is there can't be parsed. Only the file system can append: `FileLoad` writes a remote file anew with its former content first and puts that back on an error. `create` doesn't ask for a remote file, so a login that may only write is enough.

**What a listing tells:** `IFileLocation.getFiles` gives a `FileDescriptor` per entry: name, path, modification date, size and a set of traits (`FOLDER`, `HIDDEN`, `READABLE`, `WRITABLE`, `EXECUTABLE`); a location leaves out a trait it doesn't know (S3 has no hidden files).

#### File-based connections
- **File** (`FileConnection`, default) — reads/writes delimited text (CSV-style) files via `CSVDataDescriptor`/`FileProcessor`/`CSVWriter`; despite extending `RelationalConnection`, it delegates SQL-style querying/caching to an internal relational store rather than a remote server.
- **XmlFile** (`XmlFileConnection`) — parses/writes a local or remote XML document, with optional XSD validation (XML Schema 1.0, the JDK's validator: `SchemaFactory.newDefaultInstance`; until 2026-12-30 it asked for a 1.1 validator that was no longer shipped, and every validation failed; a custom `LSResourceResolver`/`LSInput` finds included schemas). Trees become documents and back in `XMLDeNormalizer`/`XMLNormalizer` (`XmlTree`, `TreeXSLT`): attributes hold plain text, the serializer escapes, and the document is parsed again at the end so that prefixed names have their namespaces. The data may have a DOCTYPE, but nothing it names is read (`XMLUtil.dataDocumentFactory`, also for OData): an external DTD is ignored, an external entity fails the read. Colibri's own XML (components, layouts, project files) is parsed by `XMLUtil.saxBuilder`, which refuses a DOCTYPE. A gzip-compressed upload is unpacked by `XMLUtil.decompressUpload`, at most `UPLOAD_LIMIT` (512 MB).
- **JsonFile** (`JsonFileConnection`) — reads/writes a JSON document from FILESYSTEM/URL/S3/SFTP/file-manager locations, internally normalizing to UTF-8 regardless of source encoding.
- **ExcelFile** (`ExcelSAXConnection`) — streaming (SAX/event-based, memory-optimized) reader of Excel workbooks via Apache POI, supporting encrypted/password-protected files, with a non-optimized fallback mode inherited from `ExcelConnection`.
- **QvxFile** (`QvxFileConnection`) — write-only connection (`IStreamWritable`) that exports data as a QlikView QVX file to the local filesystem via `QvxDefaultWriter`.

#### Directory / LDAP
- **Directory** (`DirectoryConnection`) — lists/reads files under a filesystem (or URL/S3/SFTP/file-manager) directory, with optional regex filtering and recursive traversal; exposes matches as a row stream (filename, size, timestamps, permissions).
- **Ldap** (`LDAPConnection`) — connects to an LDAP directory server via JNDI (`com.sun.jndi.ldap.LdapCtxFactory`) using simple bind authentication over `ldap://host:port/`.

#### Other / protocol connections
- **Soap** (`ServiceConnection`) — calls an operation of a WSDL-described SOAP web service and returns the answer's envelope as an XML DOM `Document` (escaped XML in text content becomes elements). Since 2026-12-17 without wsdl4j (CPL 1.0) and without a JAX-WS runtime. `WsdlDefinition` (own DOM reader) reads the WSDL: target namespace, services and ports in document order (the first service and, without `port`, the first SOAP 1.1 port, else SOAP 1.2, else the first), the port's binding → port type → operations, the binding's `soapAction` and the `soap:address`/`soap12:address`; `wsdl:import` is followed (up to 50 documents), DOCTYPEs are refused. `SOAPAdaptor` builds the envelope (SOAP 1.1 or 1.2 by the port; `headerXML`/`bodyXML` literal, else the header and operation parameters in the target namespace, a parameter without value `xsi:nil`) and posts it with `HttpURLConnection`, with the connection's `ssl` mode (`SSLUtil.apply`, also for the WSDL read and its imports): to `url`, else the port's address, else (as before) the WSDL URL; SOAP action the binding's, else target namespace + `/` + operation; a redirect is followed on the same host only and never from https to http (since 2026-12-19: the call carries the login and the data); basic authentication from `user`/`password`; `timeout` as connect and read timeout; redirects posted again (up to 3: `HttpURLConnection` does not follow http → https). A SOAP fault becomes the error "Soap fault: code: text", any other answer without an envelope "answered HTTP n". Before, the call needed `jaxws-rt`, commented out in the POM since the Jakarta move of 2025: every call failed ("Provider com.sun.xml.ws.spi.ProviderImpl not found"). Tests: `WsdlDefinitionTest`, `SOAPAdaptorTest`.
- **MQ** (`MQConnection`) — reads and writes messages of RabbitMQ, ActiveMQ and AMQP brokers through Apache Camel.
- **BinaryFile** (`BinaryFileConnection`) — a file read or written as it is, for example a report of the `Jasper` load.
- **SAPED** (`PHPObjectConnection`, inactive, colibriweb) — reads a file with a dumped PHP variable (an SAP object export) and has `php` turn it into JSON; needs `php` on the server.
- **ColibriDrill** (`DrillthroughConnection`, a `DelegateConnection`, colibriweb) — the installation's drill-through database, delegating to the connection `InternalConnectionManager` provides.
- **Syslog** (`SyslogConnection`) — acts as both a TCP syslog server (reads incoming log lines as CSV-parsed rows, with read timeout support) and a syslog client/writer, built on Graylog's `syslog4j`. Its event handler has to be a `SyslogServerSessionlessEventHandlerIF`, the only kind the TCP server calls; the client writes unthreaded, so that a line that can't be sent is an error. The columns of the message are added by `StreamExtract` after the four of the header.
- **GoogleAnalytics** (`GAConnection`, with the extract `GAExtract`) — Google Analytics 4 through the Analytics Data API v1beta over REST (`GA4Client`: `java.net.http` + Jackson, OAuth2 tokens by `google-auth-library-oauth2-http` from a `service_account` or `authorized_user` key file, retries of 429/500/503 with backoff). The extract builds the `runReport` body from its XML (`GA4ReportRequest`: dimensions, metrics, date range, filter expressions, order) and pages with `offset`/`limit` (at most 250,000 rows per request) up to `rowCount` or its `limit`; metrics typed by their header (`TYPE_INTEGER` → Long, other numeric types → Double). Until 2026-12 it used the Universal Analytics Reporting API v4, which Google turned off in 2024 (`resource/doc-internal/plans/google-analytics-ga4.md`). Tests: `GA4ClientTest`, `GA4ReportTest` (stub transport, no network).
- **OData** (`ODataConnection`) — HTTP client for OData services (via Apache Olingo's v4 client, which needs `aalto-xml` at run time), supporting Basic or NTLM/Windows authentication. It asks for Atom (`Accept: application/atom+xml, application/xml;q=0.9`) and returns the answer as a parsed DOM `Document` for the `Xml`/`XmlTree` extracts; a JSON-only answer is an error. The operation is appended to the service address with its path and query kept (`ODataConnection.requestUrl`, `ODataRequestUrlTest`).

### 8.2 Extracts (`com.proclos.etl.components.extract`)

#### Relational / file extracts
- **File** (`FileExtract`, default) — Reads a delimited/fixed-format flat file through an `IFileConnection`, reusing `SQLExtract`'s buffered row processor but capping output at a configurable end row; produces flat tabular rows.
- **Relational** (`SQLExtract`) — Executes an arbitrary, user-supplied SQL query against an `IRelationalConnection` and streams the result set as flat rows via a buffered JDBC-backed processor.
- **RelationalTable** (`RelationalTable`) — A constrained subclass of `SQLExtract` that builds its SQL automatically from a configured table/schema name plus declared coordinate/measure columns (optional DISTINCT, GROUP BY, filters, sort, query suffix) instead of letting the user write SQL directly — "pick a table and columns" versus Relational's "write any query" flexibility.
- **Excel** (`ExcelSAXExtract`) — Reads rows from an Excel worksheet, either via streaming SAX parsing (memory-optimized) or by delegating to the base POI path, producing flat rows from a header row plus data rows within an optional cell range.
- **Xml** (`XmlExtract`) — Parses an XML document into DOM, evaluates an XPath 2.0 "level" expression to find repeating record nodes and per-field XPath expressions within each, producing one flat row per matched level node.
- **Json** (`JsonExtract`) — Reads a JSON document/stream through an `IJsonConnection` and a configured query/query-tree, flattening the selected JSON path(s) into tabular rows.
- **XmlTree** (`XmlTreeExtract`) — Opens an XML document and normalizes it directly into a hierarchical `ITreeManager`, exposing the XML's native nesting as a tree rather than flattened rows — the tree-shaped counterpart to `XmlExtract`.
- **Stream** (`StreamExtract`) — Reads rows from a generic push/pull streaming connection (`IStreamReadable`), e.g. a socket or message feed, with configurable read timeout, column count, and row limit.

#### OLAP extracts (Jedox/Palo cube and dimension access via palojlib, §7)
- **Dimension** (`DimensionExtract`) — Reads the element hierarchy of a Palo/Jedox dimension (optionally filtered, with attributes) into a tree manager.
    - **The filter is shared infrastructure.** The "optionally filtered" part is `DimensionFilter`/`TreeCondition` (`com.proclos.etl.components.extract`/`config.extract`), backend-agnostic and not specific to this component: also used by `CubeFilter` and, on the `colibriweb` side, by every `DynamicElement`/`DimensionMeta` of type `FILTER` (`DimensionMeta.getTree()`), i.e. it backs most user-defined "dynamic element" groupings in a project, not just this extract.
    - **Conditions.** A `DimensionFilterDefinition` holds one `TreeCondition` per configured `ElementAccess`/filter rule (element-name or attribute-based, several `Operator`s each backed by an `IEvaluator` -- `etl.core.source.filter`), evaluated as a chain of operations on a set of elements: the conditions are applied in order, `ACCEPT` adds what a condition selects, `DENY` removes it, `RESTRICT` ("keep only", 2026-10) keeps only it; a first `ACCEPT` starts from nothing, a first `DENY` or `RESTRICT` from all elements. What a condition selects is its raw matches expanded up/down the hierarchy by its tree-shape mode (`rootToBases`, `onlyNodes`, `nodesToBases`, ...); the mode functions collect that selection and it is applied once, which `RESTRICT` needs. A definition consists of **blocks**: each `conditions` element is one, and conditions directly under the dimension form one more (the only block of everything configured before 2026-10). The conditions of a block form one list whatever they compare, applied in order as above; the filter evaluates every block from its own starting point and unites the results. This holds in every usage (the OLAP extracts, the tree transforms, KJUB); the XSDs of the three OLAP extracts and the two tree transforms declare `conditions` as the only notation, and KJUB's rule table offers blocks too (`ElementAccess.block`). Conditions directly under `dimension`/`query` in older configurations are wrapped into one block by the configurators' `convertXml` (`ConfigConverter.wrapFilterConditions`), which runs before a component is validated, run or shown in the editor; colibriweb's system migration `M29` converts the stored XML once per database. Until 2026-10 a logical operator (`AND`/`OR`, reachable only from the tree transforms) could group them by attribute instead; it was unused and is removed, and `TreeViewConfigurator.convertXml` drops its attributes from older configurations (`resource/doc-internal/plans/dimension-filter-combination.md`). `RESTRICT` is offered by the XSDs of the three OLAP extracts and the two tree transforms (`condition/@type="restrict"`) and by KJUB's rule table (`ElementAccess.Logic.restrict`, shown as "keep only"). Pinned by `DimensionFilterTest` (in colibriweb's test tree).
    - **Attribute index.** One `DimensionFilter` builds the attribute reverse index (`TreeManager.getAttributeSearch`: attribute value → elements, keyed by the value's string form, also for numeric attributes) once per attribute and shares it across all its conditions.
- **Cube** (`CubeExtract`) — Reads cells from a cube via palojlib's `ICellsExporter` (or, in drillthrough mode, via a registered datastore; a filter that selects no elements gives an empty result with the store's columns, for a distributed store the sharding dimension plus the first readable shard's columns, `DrillthroughProvider.getDistributedColumnTypes`; the time limit, 60 s for a preview and an hour for all rows, holds for the request, not for each shard; shards that aren't ready by then fail the extract when it reads all rows, as in a load (`setAllShardsRequired`, since 2026-12-28), and are left out of a preview with a warning), emitting one flat row per cell coordinate-path plus value, with support for rules, slicing, and bulk export sizing. It tells the backend how many cells it will ever read via `CellExportContext.setLimit(size)` (`ICellExportContext.getLimit()`, default 0 = unlimited; the sample/preview limit plus offset), so a backend that computes its result up front -- the embedded fluxolap connector -- need not produce a whole huge cube for a 1000-line preview; a streaming backend (legacy Palo) ignores it.
- **CubeSlice** (`CubeSliceExtract`) — Does not export actual cell values; generates the cross-product of filtered dimension elements with a fixed constant value column, useful for pre-generating coordinate sets (e.g. for deletion) without a real cube export. The rows are generated lazily, one at a time (index counters, never materialized), so the extract itself is memory-safe; its row count is the product of the per-dimension slices (for `generateRoots`/`generateBases`: every dimension's roots/bases), logged at `init` ("generates N rows"). The danger is downstream: each row is typically a consolidated coordinate for a `Cube` load, which on fluxolap used to expand to the full leaf cross product -- see [`joc-flux-embedded-architecture.md` §6](joc-flux-embedded-architecture.md#6-validation-tooling-what-actually-backs-the-testing-phase) (area clear, splash guard).

#### Tree-shaped / hierarchical extracts
- **Tree** (`TreeExtract`) — An essentially empty subclass of the generic tree-source base with no extra logic of its own; the "plain" tree extract, whose actual tree-building behavior comes entirely from its configured connection.
- **ConstantTree** (deprecated, `ConstantTreeExtract`) — Builds a hierarchical tree from tree data literally embedded in the component's own XML configuration, converting an inline flat table into a tree via `TreeBuildProcessor`.

#### Directory
- **Ldap** (`LDAPExtract`) — Executes an LDAP search (base DN, scope, object-class filter) via JNDI and emits one flat row per entry, with columns dynamically derived from the schema's MUST/MAY attributes plus the entry's `dn`.

#### Generator / utility extracts (no real external source)
- **Count** (`NumberExtract`) — Generates a single-column integer sequence from a start value to an end value with a given step, entirely in-memory.
- **Calendar** (`CalendarExtract`) — Synthesizes a date/calendar hierarchy (years, months, weeks, days, etc. per configured levels and options) as a tree. The calendar's rules (week rules, the name of a date per level with the fiscal `O`-symbols, the date of a name, the year, half-year, quarter, month or week holding a date, the calendar's first and last day) are in `calendar.CalendarModel`, built from the configurator; KJUB's time elements use the same model, from the configuration a `time` dimension's load stores in the dimension's metadata (`INFO`). A fiscal `monthsOffset` acts only through the months level. Without `firstDayOfWeek`/`minDaysInWeek` a week starts on Sunday with one day in week 1, whatever the language (`new Locale(language)` has no country). Plan: `resource/doc-internal/plans/calendar-core.md`.
- **ConstantTable** (`ConstantTableExtract`) — Emits flat rows built directly from a literal `<data>` block embedded in the component's own XML configuration — a hard-coded lookup table.
- **Metadata** (`MetadataExtract`) — Queries the connection's own metadata catalog rather than its data (e.g. tables/columns/schemas exposed by the underlying connection type), filtered via a configured selector. `RelationalConnection` offers `catalog`, `schema`, `table`, `column`, `procedure`, `procedureParameter` and (since 2026-12-01, for the MCP design step) `primaryKey` and `foreignKey` (`getKeys`: JDBC `getPrimaryKeys`/`getImportedKeys`, catalog and schema as names, `*` or none for every table).

### 8.3 Functions (`com.proclos.etl.components.function`)

Scalar, row-level value computations used inside transform components (chiefly `FieldTransform`) — distinct from the extract/transform/load pipeline components. All implement etlcore's `IFunction` and concretely extend the abstract `Function` base, which supplies input/output wiring, parameter/type handling, and a per-input-value result cache (the last 100 different inputs; an empty result is remembered like any other, a failure is not). The registry's `buffered=false` parameter disables that cache and marks a function as row-order-dependent/stateful — used by functions that track a counter or prior-row state and therefore can't be memoized or evaluated on an unordered/parallelized row stream.

**How a name is bound** (`etlcore` `transform/BindingUtil`, used by `TransformInputProcessor` and `ParallelTransformInputProcessor` once per transform): every `nameref` of a transform, whether a function's input or a target level, coordinate, attribute or measure, is looked up **first among the transform's own functions, then among the source's columns**; a constant input is not bound, and a name found in neither fails with "Cannot bind to input … in Transform …" (except a normalization measure, which the normalization builds); since 2026-12-17 the message lists the source's columns and the functions, and says that a name the target gives a column is no input (the usual mistake: an input naming a target coordinate). The one exception is a function's input that carries the function's own name: it binds to the source column of that name. That is how a function redefines a source column, e.g. `blockId` with input `blockId` in a FieldTransform, or `quota` with input `quota`: every other reference in the transform, other functions' inputs included, then gets the function's value, and no reference other than the function's own input can reach the original column. So a function that needs the raw value next to a redefined one cannot have it; give the new value a new name instead (as an English alias beside a German source column of the same meaning in a production project, since 2026-11-21). After all inputs are bound, a second pass rejects cycles between functions ("Cyclic dependency in input of function …"), allowing only this self-named redefinition.

#### Text/string functions
- **DateFormat** — parses a date/time value using a source pattern and reformats it in a target pattern/locale/timezone.
- **DateDuration** (`Duration`) — computes elapsed time between two dates in a configured unit, or adds a numeric offset to a date.
- **Concatenation** — joins multiple input column values into one string, via a template or delimiter.
- **SubString** — extracts a substring between configured begin/end positions, counted from the left or right.
- **UpperLower** — converts the input string to upper/lower case, or normalizes to the first-seen casing variant across rows.
- **Replace** (`RegExp`) — replaces regex-matching substrings of the input with a configured replacement.
- **Split** — tokenizes the input string on a literal separator and returns the Nth token (or a default).
- **NumberFormat** — parses a numeric string and reformats it per a decimal pattern, sign position, and separator/exponent conventions.
- **Hash** — concatenates all input values and returns their MD5 hash as hex, useful for change-detection/surrogate keys.

#### Scripting functions

The `JavaScript` function was retired on 2026-12-17: Java 25 has no JavaScript engine, none was bundled, and no project used it; `ScriptExecutor` knows only Groovy since.

- **Java** — invokes a configured method (optionally on a newly constructed instance) of an arbitrary Java class, passing input values as arguments. `JavaConfigurator` splits the inputs by `@target` (`class` = constructor argument, default `method`, as the XSD declares; `InputInfoTest`).
- **Groovy** (default) — compiles and executes a user-supplied Groovy script with the input columns bound as script variables. The compiled classes are kept by script text (`common/GroovyScripts`, the 1,000 most recently used, shared with the Groovy job), so the copies of a function in a parallel transform and repeated runs in a loop do not compile again; every copy has its own script instance and binding, so only `static` state in a script would be shared.

#### Row-sequence/stateful functions (all `buffered=false`)
- **RowNumber** — returns a sequential row counter, optionally restarting when grouped input values change; requires ordered row processing.
- **Previous** — returns the input value seen a configured number of rows earlier.
- **LastNonEmpty** — carries forward the last non-empty value seen for the input column when the current row's value is empty/blank.
- **Random** — generates a random integer or double within a configured min/max range, independent of the input value.

#### Lookup/mapping functions
- **Map** — translates the input value via a static key→value mapping table, falling back to a default or the original value.
- **Lookup** — looks up a value in another source/table by matching one or more key columns, similar to a SQL join. A combined key has one input per `from` column (`Lookup.xsd` allowed only one input until 2026-12-17, though the code checked for as many as `from` columns).
- **Selector** (`Selection`) — picks and returns the value of one specific input column (by position or name) out of several inputs.

#### Aggregation/OLAP functions
- **Aggregation** — computes a statistical aggregate (sum, min, max, avg, count, count-distinct) across all its input columns for a single row.
- **OlapData** — resolves input values as dimension element coordinates and returns the corresponding cell value from an OLAP cube.

### 8.4 Transforms (`com.proclos.etl.components.transform`)

#### Row/field-level transforms
- **FieldTransform** (default) — Applies field-level formulas/expressions to each row of a single input, producing a new column set without changing row cardinality.
- **FieldList** — Flattens a table's output columns into a single one-column list (one row per source column), useful for pick-lists or metadata-driven column enumerations.

#### Table-shaped transforms
- **TableAggregation** (`AggregationTransform`) — Groups rows by one or more coordinate columns and aggregates value columns using SQL-generated `GROUP BY`/aggregate functions (default `sum`).
- **TableNormalization** (`NormalizerTransform`, extends `AggregationTransform`) — Pivots multiple value columns into a single value column plus an extra "measure name" dimension (wide-to-long), optionally splitting delimited multi-values into separate rows (default `aggregate=none`).
- **TableDenormalization** (`DenormalizerTransform`, extends `AggregationTransform`) — The inverse: spreads one value column across many target columns based on a discriminator (long-to-wide), filling unmatched targets with zero/empty defaults (default `aggregate=sum`); with `none` on all measures nothing is cached and each source row gives one row.
- **TableJoin** — Joins two or more table sources on matching conditions, using either an in-memory/disk-cached persistent join or a streaming lookup join depending on configured caching strategy.
- **TableView** — Unions one or more sources into a single logical view, optionally applying a row filter and row-range windowing.
- **TableUnion** — Concatenates rows from multiple table sources of compatible shape into one output stream, with optional type-mismatch warnings; base class for looping unions.
- **TableLoop** (`LoopTransform`, extends `TableUnion`) — Repeatedly (optionally in parallel, via an `Executor`/latch-coordinated pipeline) re-executes a set of "loop" sources against each row of a base source, unioning the per-iteration results.
- **SQLTransform** — Executes a hand-written or generated SQL query against one or more table sources, optionally cross-linking sources that live in different physical databases via the persistence layer (§6), returning the query result as the output table.

The `aggregate` registry parameter sets the *default* aggregation function (`sum`/`avg`/`count`/`none`) applied to value/measure columns when grouped or pivoted; it can be overridden per individual `<measure>` element in the component's configuration.

#### Tree-shaped transforms
- **TreeFH** — Builds a hierarchy from the Full-Hierarchy (FH) flat format, where each row encodes a full path of level nodes down to a leaf element, with optional weights and attributes.
- **TreePC** — Builds a hierarchy from explicit Parent-Child (PC) pairs (one row per parent/child edge), optionally weighted and with attributes; base class for `TreeLE` and `TreeNC`.
- **TreeLE** — Builds a hierarchy from the Level-Element (LE) format (`LEWTA`: Level, Element, Weight, Type, Attribute).
- **TreeNC** — Builds a hierarchy from the Palo/Jedox "NC" flat format (`NCWA`): rows carry a type marker (`N`/`S` for leaf elements, `C` to open a new consolidated parent, blank to attach as a child of the last `C` node) — structure is implied by row order and type codes, not explicit parent references.
- **TreeJoin** — Merges multiple tree sources into a single combined hierarchy/consolidation structure by matching and joining their elements.
- **TreeView** — Exposes an existing tree/dimension source as a rendered view (with optional sort order); base class other tree transforms extend for output rendering.
- **TreeNodes** (`TreeTransform`, extends `TreeView`) — Applies field/attribute-style transformations to a tree's nodes (renaming, retyping, computing attributes) while preserving hierarchy, rendering the result in different `Views` formats (FH/PC/LE/NC/EA, etc.).

#### Scripting/external transforms
- **TreeXSLT** (`XsltTransform`) — Serializes a tree source to XML (`XMLDeNormalizer`: element names from the attribute `normalizer/xmlelement`, `:element` = the element names; several roots under a new root `Normalizer`), runs it through the XSLT stylesheet given inline in `xslt`, and normalizes the transformed XML back into a tree.
- **RScript** (`RTransform`) — Writes the input table to CSV, invokes an external R engine/script (via JRI `Rengine`), and reads the R script's CSV output back as the transform's result table.

### 8.5 Loads (`com.proclos.etl.components.load`)

#### OLAP loads
- **Cube** (`CubeLoad`) — Bulk-loads fact cells into a cube via palojlib's `ICube.loadCells()`. Closing waits until the writer has stored all queued cells; deactivated rules are activated again even when the load fails.
    - **Write thread.** A `BulkAggregator` collects coordinate/value pairs and hands off fixed-size chunks (`bulkSize`, default 100000) through a bounded queue to one dedicated background write thread. This producer/consumer split is always on; the registered `separateWriteThread` parameter isn't read anywhere in the code, so it is not a toggle.
    - **Drill-through.** If a `<drillthrough>` block is configured, a `CubeProcessorBuilder` additionally persists a row-shaped copy of the loaded facts through etlcore's ordinary persistence layer (§6, the same mechanism `RelationalLoad` uses), batched independently at `drillThroughBulkSize` (store key `<database>.<cube>`, table: `@schemaname` (else the project's root name) and `@tablename` (else the cube name), as written; until 2026-10-25 a configured name was upper-cased, and stores from before 2023 had upper case keys and tables throughout) — so a Cube load can simultaneously write cube cells and a queryable relational drillthrough table.
    - **Id mode.** With `<drillthrough ids="true">` the drillthrough table stores each dimension coordinate as the element's numeric OLAP id instead of its name: `CubeProcessorBuilder` merely sets the `DimensionNode`'s value type to `Integer`, and `TypeConversionUtil.convert` (called by `GenericPersistor` when binding the column) turns the resolved `IElement` into `getId()` for any `Number` target type, `getName()` otherwise. Because those ids live outside the OLAP server, they must stay stable per element: `PaloToFluxMigrator` preserves each element's Palo id on fluxolap, whereas clearing and reloading a dimension reassigns ids and invalidates existing id-mode drillthrough tables. Only normal dimensions take part.
    - **Coordinate resolution.** `getCoordinateElements` takes the row's `DimensionNode`s once for the load, not once per row. Each node resolves element names through its `elementCache` (a synchronized 1000-entry LRU), whose hits and misses are logged per dimension at debug level next to `Coordinate resulution took ms:`.
    - **Rows left out for unknown elements** (2026-12-22). `CubeLoad.getCoordinateElements`, called once per row, counts per input value the rows that resolved to no element (`DimensionNode.countUnresolved`, `getUnresolved`), whatever the default type (not `getValue`: a drillthrough table resolves each value again, which tripled the counts until 2026-12-24); a row with any such coordinate is skipped by `exportData`, which counts the rows read and skipped and ends with one WARN from `CubeLoad.unresolvedSummary` (rows skipped of rows read, per dimension the values with their row counts, most frequent first, at most `UNRESOLVED_VALUES_NAMED` = 20). The per-value warnings stay, but `DuplicateMessageFilter` passes each only once per execution, so before this the log gave no count. The summary is part of the execution's log, so the ETL API reads it with `GET /api/etl/executions/{id}/log`. A stream (`autoflush`) has no end, so it writes the summary only when it is stopped.
    - **Unknown elements (`createUnderDefault`).** `DimensionNode.handleMissing` creates the element (`?` in the default's name stands for the dimension's name); `ConsoldiateDefaultHandler` remembers it and links it below the default element with `IDimension.addConsolidations` — at the end of the load, and with `autoflush` (a stream, which has no end) at every `BulkAggregator.flush()`. Only elements without a parent are linked: a dimension load that ran in between may have placed one, and a second link below the default element would count it twice. Before 2026-11-19 the handler wrote with `updateConsolidations` and only the default element's children, which on fluxolap replaces the whole structure ([`joc-architecture.md`](joc-architecture.md), "Consolidations: replace or add").
    - **Elements deleted under a running load** (2026-12-11). A load that runs for days (the Live stream, `autoflush`) keeps the elements it has looked up while another job's dimension load deletes some of them (the nightly run's Event dimension). When `loadCells` throws `StaleElementException` (joc, [`joc-architecture.md` §2](joc-architecture.md#2-the-api)), the write thread reloads that dimension (`unload`/`load`) and empties the `elementCache` of every `DimensionNode` of it — the coordinate lookup of new rows waits meanwhile (`dimensionRefresh`, a read/write lock) — looks up that dimension's element of every remaining cell of the chunk again by name, handles the cells whose element is gone as a new row naming it would be (`DimensionNode.replaceDeleted`: `createUnderDefault` creates the element again below the default element, `mapToDefault` takes the default element; otherwise the cell is skipped with a warning), and writes the rest; at most 100 reloads per chunk. Before, the first such cell failed the chunk and the job (stage 12-10 and 12-11, `element wire_id not found in dimension`). Both fluxolap drivers throw it (embedded and `flux-http`); legacy Palo does not and fails as before.
    - **Rules in `failSave` mode.** The swap-in step carries the rules of the cube being replaced over to the new one. Only where the cube `supports(JocCapability.RULES)` (not fluxolap, [`joc-architecture.md` §2.1](joc-architecture.md#21-capabilities)). `deactivateRules` around cube and dimension loads is skipped there too. The components `Rule` (extract and load) are gone since 2026-12-30.
- **Dimension** (`DimensionLoad`, default) — Builds/updates a Palo dimension from a tree- or table-based source, delegating to three sub-loaders (`ElementLoad`, `ConsolidationLoad`, `AttributeLoad`) that add/update elements (batched at `elementBulkSize`), consolidation hierarchy edges, and element attributes (batched at `attributeBulkSize`). A dimension gets the type `TIME` only with a calendar (`DimensionLoad.checkCalendar`, 2026-12-24): the XML of a `CalendarExtract` among the dependencies, or the metadata of a copied dimension; a load that doesn't rebuild the elements keeps the stored one (metadata `INFO`); otherwise the type is written as `NORMAL`, `INFO` is cleared and the load warns.
- **Read-only connections** (`AbstractOlapLoad.init`): every OLAP load is refused while its project is initialized when its connection's driver has no `WRITE` (`IOLAPConnection.driverCapabilities()`, an XMLA connection); unknown capabilities (no driver for the URL) refuse nothing.

#### Relational loads
- **Relational** (`RelationalLoad`) — Doesn't issue raw SQL itself: configures a `PersistorDefinition` (target table/schema, mode, per-column update role such as key/first/sum/avg/count, bulk size) and hands the source processor to etlcore's persistence layer (`IStore`, §6), which performs the row-mapped, connection-specific insert/update/delete/upsert logic — the same layer `CubeLoad`'s drillthrough write uses.
- **RelationalSQL** (`RelationalSQLLoad`) — Executes one arbitrary/templated SQL statement directly against the JDBC connection and logs the update count — a raw pass-through SQL execution step (with a `test()` mode that runs and rolls back), no row mapping or batching.

#### File-shaped loads
- **File** (`FileLoad`) — Writes/inserts/updates/appends source rows as delimited text through an `IFileWriter`, buffered at `bufferSizeInKB`; INSERT/UPDATE on an existing file streams it through a temp copy while splicing in new data at a given line. If the source or the writing fails, the former content is put back; `JsonLoad` and `XMLLoad` do the same when they append (`FormerContent`).
- **XmlTree** (`XMLTreeLoad`) — Requires a tree-based source; denormalizes the tree into a DOM `Document` and saves it via the XML file connection, optionally merging at a given root XPath for updates.
- **Xml** (`XMLLoad`) — Writes tabular rows as XML elements via an XSD-driven analyzer, an ad-hoc XPath/attribute column mapping, or a simple column-as-tag structure, buffered and written through `XMLWriter`.
- **Json** (`JsonLoad`) — Serializes source rows to a JSON file, supporting CREATE (overwrite) and ADD (append via temp-file swap), with a configurable root element name.
- **Stream** (`StreamLoad`) — Generic sink for any `IStreamWritable` connection; pipes the processor straight into the connection's writer — used for connection types that don't fit the file-based loads.
- **Qvx** (`QvxLoad`) — Writes rows to a QlikView/Qlik Sense `.qvx` exchange file via the native `QvxDefaultWriter`.

### 8.6 Jobs (`com.proclos.etl.components.job`)

- **Standard** (`Default`, default) — Executes child jobs/loads strictly in declared order, as `SINGLE`-sync sub-executions in the same execution tree; stops on the first failed child.
- **Parallel** — Same ordered list as Standard, but consecutive children flagged parallel in the config are grouped and launched together via a `ParallelExecutor`/`SyncModes.PARALLEL`, then the job waits for that batch before continuing.
- **Loop** — Iterates over the rows of a configured loop source; for each row it binds the row's column values as job variables and re-executes its single child job/load once per row.
- **LoopParallel** — Same row-driven iteration as Loop, but each iteration is dispatched with `SyncModes.PARALLEL`, so multiple iterations run concurrently (throttled by the loop's `bulkSize`, capping in-flight parallel iterations).
- **RemoteJob** (colibriweb) — runs a job on another colibri installation through its REST API and waits for it, see §5.5.
- **ExternalJob** — Does not spawn an OS process or call out over REST/RPC: stays in the same JVM and uses `ExternalRunner`/`ContextManager` to permission-check and switch execution context into a *different* ETL project, then runs the target job there as a sub-execution, passing selected variables across the project boundary.
- **Groovy** (extends `Script`) — Compiles (once per script text, `common/GroovyScripts`, as the Groovy function) and runs the job's Groovy script body, with a `ThreadInterrupt` AST transform (so a stop request cleanly interrupts the script) and a security customizer restricting available operations; binds each registered script API's instance into the script under its `extensionPoint` name (see §8.7).

### 8.7 Script APIs (`scriptapis`)

The facade objects bound into a Groovy script body (job, function, or filter) as a global variable named by the registry's `extensionPoint` parameter.

**Compiling scripts: the class loader.** Every Groovy compile (job, function, filter scripts through the JSR-223
engine of `ScriptManager`) uses etlcore's `LookupCachingClassLoader` as the
parent of Groovy's class loader: one shared instance per context class loader that delegates everything and remembers
the class and resource names its parent did not find. Groovy's compiler tries every unknown name of a script as a
class, in each default import package and star import and as a `.groovy` source: hundreds of misses for a small
script. In the packaged application each miss costs about 1 ms, because Quarkus's `RunnerClassLoader` keeps only four
jars open and reopens one for nearly every miss; with the remembered misses a compile is about 6× faster (PB_Field's
seven scripts: 670 → 105 ms). The loader defines no classes, so the classes a script sees are the parent's; the
JSR-223 engine takes it as parent because `ScriptManager` creates the engine with it as context class loader. Scripts
may not reference it (`GroovySecurity`). `ScriptManager` (filter scripts) is used from parallel execution threads: one instance, its engines in a concurrent map (each created once), its compiled scripts in a synchronized LRU map (`Settings.getCompiledScriptMaxCache`); `common/GroovyScripts` (functions, jobs) keeps one entry per script text with the parent loader it was compiled below and compiles again under another one (a dev mode restart). Investigation: `resource/doc-internal/fixes/groovy-compile-runner-classloader.md`.

**What scripts can use: the Groovy modules.** etlcomponents depends on single Groovy modules (`groovy-bom` in the root
pom), not on `groovy-all`: `groovy`, `groovy-jsr223`, `groovy-json`, `groovy-xml`, `groovy-sql`, `groovy-templates`,
`groovy-datetime`, `groovy-dateutil` (`Date.format`/`Date.parse`) and `groovy-nio`. The scripts of dev and stage used
json and the date extensions when this was chosen (2026-11-25); the desktop and tooling modules (Swing, console,
groovysh, groovydoc, Ant, CLI, JMX, macro, servlet, test, YAML) and their libraries (Ant, Ivy for `@Grab`, JLine,
JavaParser, JUnit, Jackson YAML) are not in the application. A script that needs one of them needs the module
added in `etlcomponents/pom.xml`; `GroovyModulesTest` checks the set.

- **JobAPI** (`API`) — Bound inside a job's Groovy script; exposes methods to trigger and wait on other components from script (`executeJob`/`executeLoad`/`executeSource` and parallel/test/external variants), fetch open connections, obtain the current job's `State`, or set template-derived variables — the workflow-orchestration facade for script-driven jobs.
- **FunctionAPI** (`API`) — Bound inside a scripted transform function; gives access to the function's own execution context (calculation/row counts) and lets the script open extra connections or sources on demand.
- **OlapAPI** (`OLAP`, auto-imports `com.proclos.joc.*`; `com.proclos.palojlib.interfaces.*` until 2026-11-14) — A facade over an ETL project's Palo/Jedox connections for cube/dimension manipulation from script — read/write cell data, rename elements, clear cubes, backup/restore or shut down OLAP databases, convert currencies, compare legacy-vs-flux backend structures and migrate legacy databases into fluxolap.
    - **`compareStructures`** takes an optional `databaseNameRegex` to verify every matched database in one call instead of just the connection's configured one.
    - **`migrateToFlux`** migrates legacy databases into fluxolap by name regex, for data that must be carried over as-is rather than rebuilt by rerunning ETL.
    - **Their two connections:** the named connection is the Palo side and must be of type `Palo` (`OLAPDriverConnection` with the driver `palo`, opened through its own component and closed with the execution; since 2026-11-16, before an `Olap` connection read as Palo by the removed `OLAPConnection.openAsLegacy()`); the flux side is `ConnectionManager.getEmbeddedConnection()`.
    - **Both delegate** to `etlcomponents`' `StructureComparator`/`PaloToFluxMigrator` ([`joc-flux-embedded-architecture.md` §6](joc-flux-embedded-architecture.md#6-validation-tooling-what-actually-backs-the-testing-phase)), which force-load the legacy `Database`/`Dimension` objects they read (`Connection.getDatabases()` hands them back unloaded, unlike `getDatabaseByName`) -- an easy trap to fall into when iterating a connection's databases directly instead of resolving them by name.
    - **Backend hints as default methods.** The shared interfaces carry no-op default methods that only the flux backend implements, so `etlcomponents` needs no dependency on `joc-flux-embedded` and stays backend-agnostic. They are hints, never a correctness requirement:
        - `ICube.reserveCells(long count)`: `PaloToFluxMigrator` reserves native storage for a cube's final size before bulk-loading its cells.
        - `ICube.compact()`/`IDimension.compact()`: a real bulk write just finished and now is a good moment to compact storage. Never triggered from the write path itself (that would cost O(cube size) on every write under fluxolap's single-run compaction). Called from `PaloToFluxMigrator` (per dimension/cube, before `flux.save(true)`), `CubeLoad.executeLoad` (after a successful export) and `AttributeLoad.exportAttributes` (after its mode-dispatch switch), so any ETL job loading into flux benefits, not only the migration.
        - `IDimension.preloadAttributes(Collection<? extends IAttribute>)`: a bulk-read hint for the lazy attribute values, called from `TreeViewProcessor.getAttributeRow()` above.
    - **Elements in bulk.** `migrateElements` creates a dimension's elements via the bulk `IDimension.addElements(String[], ElementType[])`, not a per-element `addBaseElement` loop: the flux backend's `addBaseElement` reloads its entire dimension from the native engine after every call, so a loop over it costs O(N²) for N elements.
    - Storage, compaction, lazy attribute values and the measured memory results: [`joc-flux-embedded-architecture.md` §6](joc-flux-embedded-architecture.md#6-validation-tooling-what-actually-backs-the-testing-phase).
    - **What scripts call on the elements and dimensions it returns.** `getElementByName`/`getElementById`/`getDatabase` hand out the driver's JOC objects: for fluxolap (and Palo) joc-core `TreeElement`s and `TreeDimension`s, no longer etlcore's `Element`/`TreeManager` (JOC step 11). Two calls that scripts have always used are kept for them: `element.getAttributeValue("Name")` (a deprecated String overload on `TreeElement`, by the tree's attribute key) and `dimension.toRow(element, overrides)` (`common/GroovyOlapExtensions`, a Groovy extension method on `IDimension` that `GroovyScripts.create` registers once, by code, because Groovy scans `META-INF/groovy` descriptors only with its own loader, which in dev mode doesn't see etlcomponents). Without them the VVK invoices' `PB_Field` and Reports' `FetchReport` failed with "No signature of method" (stage, 2026-11-23). Test: `FluxolapAttributeByNameTest`.
- **FilterAPI** (`API`, lives in **etlcore**, `com.proclos.etl.core.scriptapi`, not etlcomponents) — Bound in filter-expression scripts; provides `isPresentInSource(source, value, column)`, letting a filter check membership of a value against a cached column-value set pulled from another named source.

## 9. Keeping this document living

Same discipline as [`colibriweb-architecture.md` §5](colibriweb-architecture.md#5-keeping-this-document-living): update this file in the same commit as the code it describes. The commit-time reminder (`.githooks/pre-commit`) and the standing instruction in `CLAUDE.md` now also cover `etlcore`/`etlcomponents` paths. Logging and tracing of executions: [`observability.md`](observability.md).

Next: the `Project`/`IProject` dependency-graph implementation (etlcomponents' concrete side of the contract etlcore defines, §3) and per-vendor `GenericPersistor` adaptor details (§6) — deeper etlcomponents mechanics not covered by §8's inventory.
