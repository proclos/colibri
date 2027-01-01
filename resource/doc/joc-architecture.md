# JOC — Architecture

**Living document.** JOC ("Java OLAP Connectivity") is the API colibri programs against for OLAP, the way JDBC is
for SQL databases: the interfaces, exceptions and driver registry in `joc-api`, the value classes and the help for
writing a driver in `joc-core`, and the drivers that implement them (fluxolap, Palo, XMLA). How the embedded fluxolap
driver works inside is in [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md); how colibri uses
the API is in [`etlcore-architecture.md` §7](etlcore-architecture.md#7-olap-support-structures-palojlib). How JOC
came about is recorded in `resource/doc-internal/plans/olap-connector-spi.md`.

## 1. Modules and repositories

```mermaid
flowchart TD
  subgraph JOC["repository proclos/joc (submodule joc/ of colibri)"]
    API["joc-api: com.proclos.joc (JDK only), LGPL"]
    CORE["joc-core: com.proclos.joc.core (+ ICU4J), LGPL"]
    PALO["joc-palo: driver palo, LGPL"]
    XMLA["joc-xmla: driver xmla + XMLA client, MIT OR Apache-2.0"]
  end
  FLUX["joc-flux-embedded (in colibri): driver flux"]
  COL["colibri: etlcore, etlcomponents, colibriweb"]
  CORE --> API
  PALO --> CORE
  XMLA -. "optional" .-> CORE
  FLUX --> CORE
  COL --> CORE
  COL -. "runtime dependency, ServiceLoader" .-> FLUX
  COL -. "runtime dependency, ServiceLoader" .-> PALO
  COL -. "runtime dependency, ServiceLoader" .-> XMLA
```

- **The repository `proclos/joc`** holds the API and the drivers that don't depend on colibri: one Maven project
  (parent `com.proclos:joc`), one version (`1.0.0-SNAPSHOT`, colibri's property `joc.version`), Java 25 (`joc-palo`
  runs its background work on virtual threads, so not below 21). colibri has it as the git submodule `joc/`, a module
  of its Maven build. A change there is committed in the submodule first, then the new pointer in colibri. The
  submodule's CI job token allowlist names `proclos/colibri`, so colibri's pipeline can check it out. Since
  2026-12-09 it is also public on GitHub (`github.com/proclos/joc`, remote `github`, the same commits), with a CI of
  its own (`.github/workflows/ci.yml`: build and tests with coverage, the fluxolap server tests, OSV-Scanner over the
  dependencies; `codeql.yml`; Dependabot; actions pinned to commits) and a `SECURITY.md` (private reporting through
  GitHub). Its README describes JOC on its own, without colibri.
- **`joc-flux-embedded`** stays in colibri, beside the engine it embeds (`native/fluxolap`). The name leaves room for
  another fluxolap driver (`joc-flux-<transport>`). Its Rust crate and native library keep the name
  `fluxolapconnector` (`libfluxolapconnector.so`).

| Module | Package | Depends on | Licence |
|---|---|---|---|
| `joc-api` | `com.proclos.joc` | the JDK only (its pom has no dependencies, so the compiler keeps it that way) | LGPL-2.1-or-later |
| `joc-core` | `com.proclos.joc.core` | `joc-api`, ICU4J | LGPL-2.1-or-later |
| `joc-palo` | `com.proclos.joc.palo`, `.palo.http` | `joc-core`, fastcsv, the OpenTelemetry API, log4j-api | LGPL-2.1-or-later (from Jedox palojlib, §5) |
| `joc-xmla` | `com.proclos.joc.xmla` (driver), `com.proclos.joc.xmla.client` (client, JDK only) | `joc-core`, log4j-api, both optional: the client alone needs neither | MIT OR Apache-2.0 |
| `joc-flux-embedded` | `com.proclos.joc.flux.embedded` (engine binding), `.embedded.driver` (the driver) | `joc-core`, ICU4J, log4j-api | GPLv2 for now; kept free of GPL code so another licence stays possible |

**colibri** depends on `joc-api` and `joc-core` at compile time (etlcore: it builds value classes such as
`CellExportContext`) and has the three drivers as `runtime` dependencies: they are in the image, and no colibri code
can name a driver class (the compiler refuses). Tests may.

## 2. The API

Everything is in one package, `com.proclos.joc`, as `java.sql` is.

- **The object model**: `IConnection` → `IDatabase` → `ICube` and `IDimension` → `IElement`, with `IAttribute`,
  `IConsolidation` (parent, child, weight), `ICell` and the exporters (`ICellsExporter`). The `I…Info` interfaces
  describe a server, database, cube or dimension.
- **Consolidations: replace or add** (2026-11-19). `IDimension.updateConsolidations` replaces the dimension's **whole**
  structure in `TreeDimension`, etlcore's `TreeManager` and the fluxolap driver; only the Palo server replaces just the
  children of the parents given (its API comment used to describe only that). `IDimension.addConsolidations` adds links
  and keeps the rest: a default for every dimension (the current links plus the new ones through `updateConsolidations`),
  `TreeDimension` links directly, the fluxolap driver appends in the engine, the Palo driver sends each affected parent
  with its current children. The cube load's `createUnderDefault` called `updateConsolidations` with the default element's
  children only and emptied every other consolidation on fluxolap; it uses `addConsolidations` now.
- **Attribute values as text** (2026-12-12): `IAttribute.text(Object)` is the one rule for showing an attribute value
  (`""` for none, else `toString()`, so a numeric value reads `10.0`); `IAttribute.evaluate(element, fallbackToId)`
  applies it, with the element's name as fallback. Whatever shows a value (Views, composite attributes, the OLAP REST
  API, the KJUB MCP tools) reads it through `evaluate`; code that needs the value itself (loads, filters, scripts)
  reads `IElement.getAttributeValue`.
- **Value classes**: `Cell`, `PathKey` (a cell path as an immutable `List<Integer>`), `CellLoadContext`,
  `CellExportContext`, `ConnectionConfiguration`, `ClientInfo`, the `…Info` implementations, `Rule`, `UserInfo`,
  `ReadControl` (time limit and cancel of a read), `VirtualElement`.
- **Names and captions**: an element's name identifies it; `IElement.getCaption()` is what to show, the name by
  default. A backend whose names are identifiers gives its caption there (XMLA: `[Store].[USA].[CA]` is shown as
  `CA`); colibri shows the caption (`ElementLabel`), and its own tree cache keeps it.
- **Exceptions**, all unchecked:
    - `OlapException`: an error the OLAP server reported (code, message, description, reason);
    - `JocException`: an error of the client side (wrong arguments, a missing element, no driver for a URL);
    - `OlapReadCancelledException`: a read stopped by its `ReadControl` (time limit or cancel);
    - `StaleElementException` (a `JocException`, 2026-12-11): `ICube.loadCells` met an element its dimension no
      longer has (another job deleted it after the caller read the dimension); it gives the failing cell's index (the
      cells before it are written, it and those after it not), the dimension and the element. Thrown by both fluxolap
      drivers (embedded and server); the cube load recovers from it (`etlcore-architecture.md`, `CubeLoad`).
- **Optional features are capabilities** (§2.1), reached through default methods, not casts: `writePlanCell`,
  `copySlice`, `rollbackLock`, `getLocks`, the rule methods, `IDatabase.setReadOnly`, `IConnection.getEngineStatistics()` and
  the rest. Optimisations and hints stay plain default methods (`getLastModified`, `isChangedSinceBackup`,
  `reserveCells`, `IDimension.preloadAttributes`, `ICellsExporter.getCellCountHint`). Callers ask the object, never check its class.
- **`JocUnsupportedException`** (a `JocException`): a method of a capability the backend lacks; it names the
  capability (`getCapability()`).
- **Connection types** (`IConnectionConfiguration.ConnectionType`): `FLUX` (the embedded engine), `FLUX_HTTP` (a
  fluxolap server, 2026-12-09) and `PALO`. `ConnectionType.parse` accepts `flux`, `flux-http` (or `flux_http`), `palo`
  and `legacy` (the former name of `palo`).

### 2.1 Capabilities

`JocCapability` lists what a backend may or may not offer. colibri asks before it uses one, and takes its own way
where the answer is no.

| Capability | What it covers | flux | flux-http | palo | xmla | Where it's missing, colibri… |
|---|---|---|---|---|---|---|
| `EMBEDDED` | the engine runs in this process (backup and restore paths are local) | ✓ | | | | uses the shared directory of a separate server |
| `ENGINE_STATISTICS` | `IConnection.getEngineStatistics()` | ✓ | ✓ | | | shows no engine figures in the OLAP explorer |
| `WRITE` | writes of data and structure | ✓ | ✓ | ✓ | | refuses OLAP loads while the project is initialized |
| `RULES` | cube rules (`addRule`, `getRules`, …) | | | ✓ | | skips rule loads (warning), rule deactivation around loads and rule preservation in `failSave` |
| `VIRTUAL_ELEMENTS` | elements that exist only for a read, summed by the engine | ✓ | | | | calculates dynamic elements in the Java pivot |
| `PLANNING` | `writePlanCell`, `copySlice`, `rollbackLock`, `getLocks` (the cube's locks as `CubeLock`: id, whole, area per dimension, writes journaled; 2026-11-17) | ✓ | | | | doesn't offer planning in Views |
| `LOCAL_FILES` | the file names of `IDatabase.backup` and `IConnection.restoreDatabase` are paths on this machine (the driver writes and reads the file itself; 2026-12-09) | ✓ | ✓ | | | writes the backup into the shared directory, where the server writes it (`colibri.olap.shared`, Palo) |
| `BACKUP_RESTORE` | `IDatabase.backup`, `IConnection.restoreDatabase` | ✓ | ✓ | ✓ | | — (XMLA databases are not backed up) |
| `USER_INFO` | `IConnection.getUserInfo` | | | ✓ | | — (colibri has its own users) |
| `EXPLICIT_ELEMENT_IDS` | `addElements(names, types, ids)` | ✓ | | | | — (only the Palo-to-flux migration uses it, into flux) |
| `READ_ONLY_DATABASES` | `IDatabase.setReadOnly` | ✓ | | | | doesn't offer the read-only switch in the OLAP explorer |

**Three levels**, each at most what the one above allows:

- `JocDriver.capabilities()`: what the driver can offer at most, known before a connection exists. colibri's OLAP
  connection components hand it on (`IOLAPConnection.driverCapabilities()`), so a load is refused while its
  project is initialized, before the extract runs.
- `IConnection.capabilities()`/`supports(c)`: what this connection offers (a server may offer less than its
  driver). `isEmbedded()` is `supports(EMBEDDED)`.
- `IDatabase.supports(c)`, `ICube.supports(c)`: the connection's (`IDatabase.capabilities()`), without the writes
  (`JocCapability.isWrite()`: `WRITE`, `PLANNING`, `EXPLICIT_ELEMENT_IDS`) while the database is read-only.

**A driver** declares its set at all three levels (the defaults are empty: a driver that doesn't say is asked for
nothing optional) and throws `JocUnsupportedException` from the methods of a capability it lacks. Reads that only
list answer empty instead: `getRules()` of a backend without rules is no rules, and removing or switching no
rules does nothing.

## 3. Drivers and URLs

A driver is a jar on the class path, as a JDBC driver is, or a jar in the driver folder (below).

- **URL**: `joc:<driver>:<rest>`. `joc:flux:` is the embedded engine, `joc:palo://host:port` a Palo server.
  `JocUrl` builds and splits them.
- **`JocDriver`**:
    - `name()` is the URL scheme; `acceptsUrl` compares it by default.
    - `connect(url, properties)` hands out a connection. Whether it is open already is the driver's choice; callers
      call `open()`, which does nothing on an open connection.
    - `capabilities()`: what the driver can offer at most (§2.1), for questions asked before a connection exists.
    - `shutdown()` releases what the driver holds; a later `connect` starts afresh.
    - `check(url, properties)` (since 2026-12-12) answers whether `connect` would be allowed, without connecting:
      it throws `JocDriverUnavailableException` (a `JocException` with a `state`, such as the embedded driver's
      `unlicensed`) when the driver may not serve. The default does nothing. colibri asks it to choose its default
      backend (`joc-flux-embedded-architecture.md` §1.2, §5). `connect` throws the same exception.
    - `details()` (since 2026-12-12): the driver's state as text pairs for a status page, empty by default. The
      embedded driver gives its licence there (`licence.*`).
    - **Instances, as with JDBC**: `connect` hands out a new connection, and whoever got it closes it
      (`IConnection.close()`, which ends a Palo server's session). The exception is an engine that exists once per
      process: the flux driver shares its one connection, whose `close()` does nothing; `shutdown()` releases it.
- **`JocConnectionProperties`**: what the URL doesn't say. Standard keys `user`, `password`, `timeout`,
  `sslPreferred`, `ssl`, `client`, `clientDescription`; each driver documents its own. Immutable; `toString()` hides
  the password. `timeout` is in milliseconds. The Palo driver has no TLS and refuses `sslPreferred=true` (since
  2026-12-19; it was ignored before, and the login went out in the clear).
- **`JocTls`** (since 2026-12-17): the TLS context by `ssl`. `verify` (default) is the JVM's default context;
  `trust` a shared context whose trust manager (an `X509ExtendedTrustManager`, so JSSE adds no host name check)
  accepts any certificate for any name; `trustAllManager()` gives that trust manager to clients that take trust
  managers instead of a context (colibri's MQ connection, for ActiveMQ over TLS). The HTTP drivers set it on their own `HttpClient` (XMLA:
  `XmlaClient.Builder.sslContext`, flux-http: `FluxHttpClient`), never as a JVM default. The Palo driver talks plain
  sockets and ignores it. colibri passes `ssl=trust` from a connection's `ssl` option (`OLAPDriverConnection`), and
  etlcore's `SSLUtil` uses the same context for file reads, Soap and `RemoteJob`.
- **`JocDriverManager`**: finds the first driver that accepts a URL.
    - **Discovery**: every class named in a `META-INF/services/com.proclos.joc.JocDriver` file, loaded once through
      the thread's context class loader and the manager's own (`ServiceLoader`). A driver that fails to load is
      logged and skipped; such a lookup, or one that finds no driver, is not kept, so the next use looks again (since
      2026-11-25: before, one failed lookup left every OLAP connection failing until a restart).
    - **Driver folder** (since 2026-12-12): a driver delivered apart from the application, whose class path is fixed
      when it is built (colibri's Quarkus image). This is how the subscription's embedded driver comes into a free
      installation: `resource/doc-internal/plans/subscription-process.md` §3.1.
        - The folder is named by the system property `joc.drivers.dir`, or else the environment variable
          `JOC_DRIVERS_DIR`. Without either, or with a folder that isn't there, nothing changes and nothing is
          reported.
        - Every `*.jar` in it gets a `URLClassLoader` of its own whose parent is the manager's loader, so the driver
          shares `joc-api` and `joc-core` with the application. The jar carries only the driver (and what it alone
          needs, such as a native library): the rest comes from the application.
        - A jar must name the JOC API version it was built against in its manifest (`JOC-API-Version`;
          `joc-flux-embedded` writes `${joc.version}`). It is loaded only for the same major version and a minor
          version no newer than `JocDriverManager.apiVersion()`, which is the Maven version of `joc-api` (resource
          `joc-api.properties`, filled in by the build; unknown in an IDE build, and then the check is skipped with a
          warning). So **bump JOC's minor version when the driver contract grows in a way an older driver can't
          serve, and its major version when it breaks**. JOC has stayed at `1.0.0-SNAPSHOT` so far, so the check
          only starts to mean something with the first bump.
        - The folder is looked at after the class path: a driver class on both is taken from the class path. So our
          full image, which has the driver built in, is unaffected by a folder.
        - A jar that isn't loaded is logged and listed in `rejectedDrivers()` (`"<file>: <reason>"`) for a status
          page. It doesn't make the lookup look again at every use: it is a lasting state.
        - `JocDriverManagerFolderTest` (`joc-api`) compiles a driver at test time, so its class exists only in the
          jar.
    - **Looked up again**: while a driver on the class path can't be loaded, every use looks again. The folder's drivers
      are loaded once all the same (since 2026-12-19): new objects would not know the open connections.
    - **By hand**: `register(driver)` (asked before the discovered ones, the latest first) and `deregister`. For
      tests, and for programs that choose their drivers themselves.
    - `getConnection(url, properties)`, `findDriver`, `getDriver` (fails with "No OLAP driver for …"),
      `drivers()`, `shutdown()` (every driver), `rediscover()`, `apiVersion()`, `driversDir()`, `rejectedDrivers()`.

**Writing a driver**: implement `JocDriver` and the object model (or extend `joc-core`'s classes, §4), list the
class in `META-INF/services/com.proclos.joc.JocDriver`, and add the jar to the application's dependencies, or deliver it into the driver folder with `JOC-API-Version` in its manifest. Read-only
backends declare no `WRITE` and throw `JocUnsupportedException` from the writes.

### 3.1 The drivers

| | flux (`FluxolapDriver`) | flux-http (`FluxHttpDriver`) | palo (`PaloDriver`) | xmla (`XmlaDriver`) |
|---|---|---|---|---|
| URL | `joc:flux:` | `joc:flux-http://host:port` (or `joc:flux-http:https://host/prefix` behind a TLS proxy) | `joc:palo://host:port` | `joc:xmla:<endpoint URL>`, e.g. `joc:xmla:https://server/xmla` |
| Instances | one shared connection per process, opened on the first `connect`; `close()` ignored, released by `shutdown()` | a new one per `connect`, handed out unopened; `close()` forgets the server's lists (no session over HTTP) | a new one per `connect`, handed out unopened (colibri trusts the server's certificate before `open()`); `close()` logs out | a new one per `connect`, handed out unopened; `close()` forgets the catalogs (no session over HTTP) |
| Own properties | `data-dir`, `splash-limit`, `api-port`, `cube-cursor`, `preload` | `batch` (cells or elements per write request; default 100,000); `timeout` limits each request until its answer begins, a streamed read too (since 2026-12-19); connecting takes 10 s at most | `preload`, `preload-delay`, `acceptGzip`, `reuseSockets` (the last two apply to the whole process) | `max-cells` (the most cells one query of a read returns; default 100,000) |
| Capabilities (§2.1) | all but `RULES` and `USER_INFO` | `WRITE`, `BACKUP_RESTORE`, `LOCAL_FILES`, `ENGINE_STATISTICS` | `WRITE`, `RULES`, `BACKUP_RESTORE`, `USER_INFO` | none (read-only) |

**The fluxolap server driver** (`joc-flux-http`, 2026-12-08; for colibri's public release, where the embedded engine is not shipped: `resource/doc-internal/plans/olap-public-engine.md`) talks to a `fluxolap-server` over its JSON REST API (`fluxolap-architecture.md` §6). It is the embedded driver's object model over HTTP, with the same results for the same engine:

- **Structure**: a database reads its dimension and cube lists on first use and again after every structural change. The server creates, renames and deletes a dimension's attribute dimension and cube and its element of `#_DIMENSION_` itself, so the driver reads them back instead of doing it as the embedded driver does. Dimension objects are kept across those reads.
- **Dimensions** extend `TreeDimension`: the tree is read whole (`GET .../elements`, streamed and parsed as it arrives) on first use and after every write, as the embedded driver does. A dimension from the database's list loads itself at the first read too. Readers take no lock: a reload builds a new tree and then puts it in the old one's place, so they see the elements of before or after a write; after a failed reload the next read loads again (2026-12-19). Element writes are one request each: creating and retyping by name (`PUT .../elements`, the embedded append's rules), and consolidations as one `PATCH .../elements` batch (the server applies a batch whole or not at all); replacing the whole structure and removing every consolidation are such batches too. Attribute definitions are the elements of `#_<dim>_`; the values are read once, in one streamed export of the attribute cube, and written as plain cells (`"splash": false`, so that a consolidated element has attributes too).
- **Reads**: base cells (`onlyBases`) through `POST .../cells/export`, NDJSON read line by line (element ids parsed from the bytes), so neither side holds the whole answer; aggregated reads through `POST .../cells/query` with `skip_empty`, in slices of the largest dimensions when an area has more than 1,000,000 combinations (the server's limit per query). As with the embedded driver, only cells with a value come back. The read control (time limit, cancel) is checked every few thousand cells and before each slice, so a read over many empty slices ends too (2026-12-19).
- **Writes**: `PUT .../cells` in batches; a text counts as a number by joc-core's `CellNumbers` (both flux drivers), which leaves Java literals such as `12d` or `0x1p3` text; `"mode": "add"` for a load context's add mode; `POST .../cells/clear` for an area. `ICube.compact()` and `IDimension.compact()` (its attribute cube) ask for a compaction (`POST .../compact`, since 2026-12-28; an older server answers 404, which is ignored: it only compacts later). `save` asks the server to write changed databases to disk (`POST .../save`): the server keeps writes in memory until then. The server checks a batch's coordinates before it writes any of it; when the failing item (the problem's `index`, code `invalid_coordinates`) names an element that is gone (`GET .../elements/{id}` per coordinate answers 404; any other answer is an error of its own), the driver sends the items before it again and throws `StaleElementException` (§2), as the embedded driver does (2026-12-11). Other problem answers stay `OlapException`.
- **Backup and restore**: the database file (`GET .../export`) on the client's disk; a restore imports it (the server takes the name stored in the file), replacing a database of the target name only once the import succeeded and parking one that has the file's name.
- **Not offered** (the embedded engine's, §2.1): planning (cube locks can be taken and committed, not listed or rolled back), virtual elements, read-only databases, explicit element ids. No authentication: the server must be reachable by its clients only.
- **Measured** (2026-12-08, the dev data, the same engine embedded and as a server): a View's aggregated read 159 ms (embedded 189 ms), the tree of an 86,000-element dimension 217 ms (115 ms), all 27.4 million cells of a cube 10.6 s (4.4 s).
- **Needs** the server's REST API with `save`, add mode, plain writes and area clears (upstream since pull request vherolf/fluxolap#3, 2026-12-09).
- **Tests**: `FluxHttpDriverTest` (joc-flux-http) starts the server binary named by `FLUXOLAP_SERVER` on 127.0.0.1 with a data directory of its own (skipped without it): loads, splash and add, exports, slicing, consolidations, attributes, renames, locks, compaction, backup and restore, a restart after a save, readers during element writes. joc's GitHub CI runs it in a job of its own with the server binary of the published image `ghcr.io/vherolf/fluxolap:latest`; the job fails if the test skips itself.

**The flux-http driver's locks** (since 2026-12-19): a database's dimension and cube lists are one immutable snapshot (`FluxHttpDatabase.Structure`), read without a lock and replaced under the database's monitor. So a dimension that holds its write lock can ask for its attribute dimension and cube while another thread adds, removes or unloads (which takes the monitor, then the dimensions' locks), and readers don't wait for a writer's request. Test: `LockOrderTest`, against a stand-in.

**The Palo driver's HTTP client** (`joc-palo`, package `http`; rules since 2026-12-19): an answer counts only when it arrived whole (fewer bytes than announced, a cut chunk or an interrupted thread are errors), and every status but 200 is an error, with or without a Palo error line. A request is sent a second time only if it changes nothing (`HttpHandler.REPEATABLE`) or if no connection was made; the server may have carried out any other one, and an adding `/cell/replace_bulk` sent twice doubles its values. A connection goes back into the pool only after a whole answer, and writes always open a new one. A dimension that can't be read throws. Connecting takes 10 s at most, and `close()` closes the pooled connections. The end of an export is decided on whole numbers (`CubeHandler.isExportComplete`). The debug log hides `password` and `sid`. Tests: `HttpHandlerTest`, against a small server in the test.

**The Palo driver's locks** (since 2026-12-19): each database and each dimension has a read-write lock, always taken in the order database, then dimension. `Dimension.load()` and the attribute methods therefore take the database's read lock before their own write lock. The side threads of a load (elements and attribute cells) take no lock: one that asked for the database's would wait behind a queued writer, which waits for the loading thread, which waits for the side thread. Test: `LockOrderTest`.

**The Palo driver's restore** (since 2026-12-19): with a database of the target name on the server, the backup is imported under a temporary name (`<name>_restore<time>`), then the old database is deleted and the new one renamed, so a file the server can't read leaves the old database as it is (before, it was deleted first). The server holds both during the import. If the old one can't be deleted, the import is removed; if the rename fails, the error names the temporary database, which holds the data. On the server's disk the folder keeps the temporary name until its next start (`renamed.dbs`). Tests: `RestoreDatabaseTest` against a stand-in, `PaloServerTest` against a real server (`PALO_SERVER`, `PALO_SHARED`; skipped without them).

**The XMLA driver** (written new, with its client, in `joc-xmla`; the olap4j adapter it replaced asked for each member's children
separately and delivered no attributes):

- **Metadata**: a catalog is a database. Three Discover requests read its cubes, all dimensions and all member
  properties.
- **Dimensions**: each cube has dimensions of its own (two cubes' dimensions of one name may differ); the database
  lists the first cube's under each name. A dimension is its default hierarchy's members, loaded on first use with
  one MDX query (`<hierarchy>.AllMembers DIMENSION PROPERTIES PARENT_UNIQUE_NAME, <every member property>`), on
  `TreeDimension`. Element names are member unique names, the caption is the attribute `Name` and the element's `getCaption()` (what colibri shows), the member
  properties are attributes (numeric where the server types them as numbers), weights are 1.
- **Cells**: the area's sets cross-joined on one axis (`NON EMPTY` when empty cells are skipped,
  `StripCalculatedMembers` without rules); a null area entry means all elements. With `onlyBases` a
  consolidated element stands for its base elements; an element the dimension doesn't know is an error (both since
  2026-12-19; they were left out silently). Members are matched by their exact unique name first, since the tree's keys
  fold case and letters (`Strasse`, `Straße`). The read control is checked before each slice. Above `max-cells` the largest sets
  are split and the slices queried one after the other while the cells are read, so one slice is in memory.
- **Errors** (`XmlaClient`, since 2026-12-19): a SOAP fault, an error status, a document without a SOAP envelope and an error
  inside a result all throw `XmlaException`. The last is Analysis Services' way of reporting a failure after the answer has
  begun, with HTTP status 200: `Exception` and `Messages/Error` in the namespace `…:xml-analysis:exception`; warnings there are
  ignored. A single cell the server can't calculate doesn't fail the read: its value is the text `#ERR: <description>`.
  A redirect isn't followed, since the login would go along: the error names the address.
- **Read-only**: no capability at all (§2.1); every write fails with "XMLA connections are read-only (…)", a
  `JocUnsupportedException` (`WRITE`, or `BACKUP_RESTORE` for backup and restore).
- **Tests**: `XmlaDriverTest` (colibriweb) and the library's `XmlaServerTest` run against a server named by
  `XMLA_TEST_URL` (eMondrian Community's FoodMart); `XmlaDaanseTest` against Eclipse Daanse, an independent XMLA
  implementation, with a catalog of our own (`XMLA_DAANSE_URL`). How to run both servers: `development.md`.

**In colibri** there are two kinds of OLAP connection:

- **The installation's engine** (ETL connection type `Olap`): `etl.core.olap.ConnectionManager` is the facade. It
  picks the driver from a configuration's connection type (or the application default, `colibri.olap.connectionType`;
  empty: `flux` where the embedded driver is part of the build, else `flux-http` at `colibri.olap.host`/`port`),
  builds the properties from the `colibri.flux.*` and `colibri.olap.*` settings, holds the connections (flux's shared
  one; a fluxolap server's one per server and `ssl` mode; a Palo server's one per server, user, password and TLS
  settings while Palo is the installation's fallback, so a wrong password never gets another's open connection), saves them and shuts the
  drivers down when the application stops.
- **External servers** (`etlcomponents`' `OLAPDriverConnection`): one class for every driver. Each registration in
  `component.xml` presets it with fixed parameters: the JOC driver (`#joc`), the rest of its URL as a template (`#url`,
  placeholders `${host}`, `${:port}`, `${port}`, `${database}`, `${scheme}`; a host that is a URL is taken as it is),
  the option naming the catalog (`#catalog`) and whether reads may be sliced (`#slicing`). The registrations are
  `Palo` (a remote Palo server, user and password), `OlapXmla` (any XMLA server) and `Lucanet` (its own class only for its
  XSD, the option `virtualDB`). The connection has the lifecycle of the ETL component: opened on first use, closed with
  the component when the execution ends. Writing is the driver's capability (§2.1): loads to a `Palo` connection
  write, loads to an XMLA one are refused. In KJUB such a connection is shared by all pages and closed once no page
  holds it and it has been idle a while (`colibriweb-architecture.md` §3.5).

## 4. joc-core

The value classes and the implementation help for drivers, kept out of the API so that it stays interfaces, exceptions
and the registry. A class an interface names in its signatures stays in `joc-api` (`ClientInfo`, `ReadControl`,
`VirtualElement`, `JocCapability`, the exceptions): otherwise `joc-api` would depend on `joc-core`.

- **Value classes**: `Cell`, `PathKey`, `CellLoadContext`, `CellExportContext`, `ConnectionConfiguration`,
  `ConnectionInfo`, `CubeInfo`, `DatabaseInfo`, `DimensionInfo`, `Rule`, `UserInfo`.

- **`ElementTree`**: an in-memory element tree. Elements by key and id, parents and children with weights (a null
  weight is kept), roots and base elements, attributes and their values. An element without a parent is always a
  root; roots keep their order, new ones follow. Links that would close a cycle, self links and duplicates are left
  out with a warning. Not thread-safe for writes: the owner locks. Only the list of attributes is replaced as a whole on a
  change, so a load can add an attribute while others read; a rename changes the tree in place,
  and a name that another element has is refused (since 2026-12-28).
- **Hooks instead of overrides**: the key function (names are looked up by key; `IcuKeys.key` folds case and
  Unicode form and trims, so `Straße`, `STRASSE` and `strasse` are one element) and an `AttributeSource` for
  attribute values a driver loads lazily.
- **`ElementTree.put`** adds an element as a backend reports it: a second element whose name has the same key
  (a backend with case-sensitive names) takes over the name, the first stays reachable by id.
- **`TreeElement`**, **`TreeAttribute`**, **`TreeConsolidation`**: the tree's element, attribute and link. A
  driver can give an element a caption (`setCaption`), returned by `IElement.getCaption()` (default: the name). Elements
  are equal by identity; attribute values are a map from attribute key to value, replaced as a whole on every change.
  `TreeElement.getAttributeValue(String)` (deprecated, not on `IElement`) reads by attribute name, for colibri's ETL
  Groovy scripts, which call `getAttributeValue("Name")` (`etlcore-architecture.md` §8, OlapAPI).
- **`TreeDimension`**: a complete in-memory `IDimension` over an `ElementTree`. Both drivers' dimensions extend it:
  reads come from the tree, writes go to the backend first and then into the tree (or reload it).

Its behaviour was checked against colibri's own tree cache (`TreeManager`) by running the same operations on both
(`ElementTreeMatchesTreeManagerTest` in colibriweb).

## 5. Licence

Each module carries its licence text and a `NOTICE` (both also in the jar's `META-INF`):

- **`joc-api`, `joc-core`, `joc-palo`**: the **GNU Lesser General Public License, version 2.1 or later**
  (`SPDX-License-Identifier: LGPL-2.1-or-later`).
    - **Origin**: parts of the API, the value classes and the Palo client are derived from Jedox's palojlib
      (Copyright 2008–2013 Jedox AG). Jedox AG relicensed palojlib to the LGPLv2 together with all Palo client
      libraries (confirmed by Jedox AG, 2013-07-04), also where a file header still named the GPL. The files derived
      from it name Jedox AG in their headers; the record is kept in `resource/doc-internal/legal/`. The Palo client's
      other changes are proclos's (checked 2026-11-16).
    - **What the LGPL allows**: a driver under another licence can be written and distributed against the API, as a
      JDBC driver is written against `java.sql`.
- **`joc-xmla`**: **MIT OR Apache-2.0**, at the user's option (`LICENSE-MIT`, `LICENSE-APACHE`); written new by
  proclos, client and driver, no third-party code.
- **colibri itself** stays GPLv2; the LGPL and MIT/Apache modules combine with it.

## 6. Keeping this document living

Update it in the same commit as a change to the `joc` submodule (its new pointer in colibri), a driver's URL,
properties or instance policy, or the way colibri finds and uses drivers.
