# colibriweb — Architecture

**Living document.** Started 2026-09-15 as the first module-level architecture doc (the other docs and what each is for: [`README.md`](README.md)). Update this file in the same commit as any code change it describes — see §4 for the mechanism that helps catch drift.

This doc covers **colibriweb only**: the Quarkus/JSF web application. `etlcore`/`etlcomponents` and `joc-flux-embedded` have their own sibling docs; cross-references to their types below are kept deliberately shallow.

## 1. What colibri is

Colibri ("BI made easy") is a self-hosted Business Intelligence appliance: an ETL engine, an OLAP server integration (Palo/Jedox-compatible today, with `fluxolap` arriving as a second connector), and a web portal on top of both. colibriweb is that portal — it's where an admin authors and runs ETL projects, where end users browse OLAP cubes and build dashboards, and where the whole thing is exposed to other systems via REST.

Capabilities, roughly in the shape end users see them:

- **ETL project authoring** — build connections, extracts, transforms, loads and jobs as config entities, backed by etlcore's component model.
- **Execution & monitoring** — run jobs/loads/extracts, watch a live log tail, inspect per-component run counters, restart/stop in flight.
- **OLAP access control** — manage dimension/element-level read/write restrictions per user group, independent of the raw OLAP server's own permissions.
- **Dashboards & views** — a drag-and-drop editor over OLAP cube data (tables, charts), grouped into dashboards with their own viewer-group restrictions.
- **Scheduling** — jobs run on fetch intervals (cron expressions, Quartz syntax) on `TaskController`'s `ScheduledExecutorService`; Quartz's `CronExpression` only computes *when*. Each run is scheduled once, for the next time of its cron expression in the JVM's time zone, and schedules the following one when it has run (`TaskController.scheduleNextRun`); a cancelled or replaced job (`cancelJob`) schedules nothing more. Until 2026-10-16 a fixed rate (the period between two cron times, computed once at start) was used, so after a daylight saving change a daily job ran an hour early or late until the next restart. `colibri.etl.cron.enabled=false` starts no scheduled job and no service at all (an instance on a copy of another installation's database, e.g. the dry run of a project merge); since 2026-10-23 that holds while it runs too: saving a job's schedule (`JobModule.persist`, the ETL API's `JobScheduleResource`) stores it without scheduling it (before, it was scheduled at once). `Manual` means "never started automatically" for both kinds: since 2026-10-27 a service marked manual is not started at startup either (before, every service was, whatever its manual flag). A service started by hand, manual or not, still reschedules itself after each run (`JobRunner`) until it is stopped. A service switched on later (job editor, ETL API, an import in `file` mode) starts at once, after the commit (before 2026-10-27: at the next start).
- **Extension points for further scopes** — a private part can add scopes with their own entities, pages and APIs (§2.6).
- **Users, roles, groups** — role/permission-based authorization, Keycloak/OIDC-backed authentication.
- **REST API** — a programmatic surface alongside the JSF screens, for external/automated access to the same ETL/execution machinery.

## 2. Data model

All entities live under `com.proclos.colibriweb.entity.*` (plus one housekeeping entity in `com.proclos.colibriweb.system`). The diagrams below group them by domain; §2.1 covers the shared base hierarchy every other diagram builds on, so it's not repeated in each one.

### 2.1 Base hierarchy

Almost every entity traces back to one `@MappedSuperclass`:

```mermaid
erDiagram
  BASEENTITY {
    Long id
    ColibriUser creator
    ColibriUser modificator
    Date creationDate
    Date modificationDate
    boolean active
    int version
  }
  SELECTIONITEM {
    string name
    string label
    string description
    int sortOrder
  }
  COMPONENT {
    string dType
    string name
    XML xml
  }
  LAYOUT {
    string numberFormat
    string language
    int maxRows
  }
  DIMENSIONMETA {
    string script
    DynamicType type
  }

  BASEENTITY ||--|| SELECTIONITEM : "ISA (mapped superclass)"
  BASEENTITY ||--|| COMPONENT : "ISA (mapped superclass)"
  BASEENTITY ||--|| DIMENSIONMETA : "ISA (mapped superclass)"
  COMPONENT ||--|| LAYOUT : "ISA (single-table inheritance)"
```

Notes:

- `BaseEntity` (extends Panache's `PanacheEntityBase`) supplies `id`, `creator`/`modificator` (both `@ManyToOne` → `ColibriUser`), timestamps, `active`, and an optimistic-lock `@Version`. Every domain diagram below implicitly has these two inbound edges to `ColibriUser` on every box, plus an `active` soft-delete flag — neither is redrawn per-diagram.
- `SelectionItem` (→ `BaseEntity`) adds `name`/`label`/`description`/`sortOrder`, used by simple lookup/master-data entities: `ColibriGroup`, `ColibriRole`, `FetchInterval`, `GlobalVariable`.
- `Component` (→ `BaseEntity`) is the root of a **single-table inheritance** tree (`@DiscriminatorColumn(name="dType")`, one physical `component` table) shared by both the ETL config entities *and* the OLAP view entities: `Connection`(1), `Extract`(2), `Transform`(3), `Load`(4), `Job`(5), `View`(101), `DashboardView`(111). `Function` (type 30) is declared in this hierarchy but is **not** `@Entity`-annotated — it's an in-memory-only UI helper (`Transform.functions`, `@Transient`), not a persisted row.
- `Layout` (→ `Component`, itself `@MappedSuperclass`) adds display/format fields shared by `View`/`DashboardView`.
- `DimensionMeta` (→ `BaseEntity`) is the shared shape for `DimensionAccess` and `DynamicElement` (OLAP domain, §2.3). Its `selectedFilter` field carries no JPA annotation — worth a second look if it's meant to be persisted.
- Two colibriweb entities extend a **plain (non-JPA) abstract class from etlcore**, not a colibriweb mapped superclass: `ExecutionInfo` extends `com.proclos.etl.core.execution.ExecutionState`, and `StoreInfo` extends `com.proclos.etl.core.persistence.Datastore`. Both supply their own `@Id` locally since the etlcore parent carries no persistence metadata.

**Indexes on foreign keys.** Since 2026-10-20 the entities declare an index on each foreign key column that deletes and
lookups go through (`@Table(indexes = …)`: `component.connection_id`/`dashboard_id`, `componenthistory`, `componentoutput`
and `executioninfo` by component, `executionmessage`/`executiondetail` by execution, `dynamicelement.view_id`/
`dimension_id`, `elementaccess.element_id`, `manageddimension.connection_id`, `managedattribute`/`dimensionaccess` by
dimension, `chartviewsetting.view_id`, `dashboard.project_id`/`connection_id`, `storeinfo.project_id`); the schema update
creates them. Without them every deleted row made PostgreSQL scan each referencing table (a project delete took minutes).
`component(project_id, dtype)` exists in the databases but was created by hand.

**Project's component lists.** `Project.connections`, `extracts`, `transforms`, `loads`, `jobs` and `views` are
`@OneToMany(mappedBy = "project")` lists typed with the subclass, filtered by `@SQLRestriction("dtype = n")`. They
carry no `targetEntity`: since Hibernate 7.4 (Quarkus 3.40) `targetEntity = Component.class` on a `List<Connection>`
stops the application from starting, and the test suite does not boot the persistence unit, so only a start shows it.

### 2.2 ETL project & job configuration

```mermaid
erDiagram
  PROJECT ||--o{ CONNECTION : "connections (dtype=1)"
  PROJECT ||--o{ EXTRACT : "extracts (dtype=2)"
  PROJECT ||--o{ TRANSFORM : "transforms (dtype=3)"
  PROJECT ||--o{ LOAD : "loads (dtype=4)"
  PROJECT ||--o{ JOB : "jobs (dtype=5)"
  PROJECT ||--o{ VIEW : "views (dtype=101)"
  PROJECT ||--o{ DASHBOARD : dashboards
  PROJECT ||--o{ VARIABLE : variables
  PROJECT }o--o{ COLIBRIGROUP : viewerGroups
  PROJECT ||--o{ STOREINFO : project

  COMPONENT ||--o{ COMPONENTHISTORY : history
  COMPONENT ||--o{ COMPONENTOUTPUT : component
  CONNECTION ||--o{ MANAGEDDIMENSION : dimensions
  JOB }o--|| FETCHINTERVAL : interval

  EXECUTIONINFO }o--o| COMPONENT : component
  EXECUTIONINFO ||--o{ EXECUTIONMESSAGE : executionMessages
  EXECUTIONINFO ||--o{ EXECUTIONDETAIL : executionDetails
  USERFILE }o--|| COLIBRIGROUP : group

  CONNECTION ||--|| COMPONENT : "ISA (dtype=1)"
  EXTRACT ||--|| COMPONENT : "ISA (dtype=2)"
  TRANSFORM ||--|| COMPONENT : "ISA (dtype=3)"
  LOAD ||--|| COMPONENT : "ISA (dtype=4)"
  JOB ||--|| COMPONENT : "ISA (dtype=5)"
```

- `Project` is the top-level container; its `connections`/`extracts`/`transforms`/`loads`/`jobs`/`views` collections are all `@OneToMany(mappedBy="project")` over the *same* `component` table, filtered by an `@SQLRestriction` on `dtype`.
- **XML column.** A component's XML (ETL components and views alike) is stored in `component.xml_native`, PostgreSQL type `xml`; the colibri database needs `xmloption = document` (`deployment.md` §7: under `content`, libxml2's lookup limit refuses documents with a tag past 10 MB). Since 2026-10-23 `Component.prePersist` checks the XML as one well-formed document before it is written (`util.XmlStorage.requireDocument`) and fails naming the component, line and reason; should the database still refuse a value, the project restore (`SyncUtil.restoreProjectBackup`) says so with the project, its largest components and the `xmloption` fix (`XmlStorage.explain`) instead of the bare "invalid XML content".
- `Variable` (project-scoped) is owned unidirectionally from `Project.variables` — it has no FK field of its own back to `Project`.
- `ExecutionInfo`/`ExecutionMessage`/`ExecutionDetail` are the execution ledger: one `ExecutionInfo` row per run, fanning out to its log lines (`ExecutionMessage` — the fixed sink the OTel log pipeline writes into, see [`observability.md`](observability.md)) and per-component counters (`ExecutionDetail`). `parentId` links a sub-execution back to its master by id, not by FK. **Live log of a run that is not persisted (preview, test)**: log lines reach the UI as `ExecutionMessage` rows (log4j -> OTel batch processor, 1 s export delay -> `ExecutionLogRecordExporter` -> `executionmessage`), polled every 1-2 s. Such a run's `ExecutionInfo` (and with it its messages) is removed by `JobRunner.postProcessExecution` only after `TRANSIENT_STATE_RETENTION_SECONDS` (120 s), not on completion -- it used to be removed immediately, which left a fast preview with no log at all and cut the last lines off a longer one (and the exporter drops messages of executions that no longer exist). `ETLDataUtil.getMessagesText()` additionally flushes pending OTel records (`ExecutionLogInterceptor.flush()`) once the run is over, so the final read sees the last lines. **After a run** (`JobRunner.finishExecution`): the bookkeeping in a transaction (`postProcessExecution`), then, outside it, the cleanup that drops the run's stores, then the mail about errors. Until 2027-01-01 the cleanup ran inside that transaction: a NIGHTLY with 84,652 stores needed longer than its 240 s, so the bookkeeping was rolled back, the log said the execution had failed, and a mail would not have been sent.
- `StoreInfo` (extends etlcore's `Datastore`) is the ETL engine's own "persisted intermediate table" bookkeeping entity, scoped to a `Project` and a `creator`. Its `key` (`<database>.<cube>` for a drill-through store) is unique ignoring case (index on `upper(key)`, M36, 2026-10-25): `ColibriStoreManager` looks keys up case-insensitively, in memory (all active entries, loaded at startup) and in the table. Since 2026-11-11: deleting a project (`SyncUtil.preRemoveProject`) also drops its stores from that memory (`forget`), `persist` stores a cached store whose row is gone as a new row, and when `provide` can't persist a store it had just made writeable it aborts the write (`Datastore.abortWrite`). Before, a project deleted and restored under the same name failed its next drill-through load, and the failed load left its COPY open, holding the table (project deletes then hung on `drop table`). `schemaName`/`tableName` must name the table exactly (quoted names); on stage they were made consistent and mixed case on 2026-10-25 (`resource/doc-internal/fixes/drill-store-names.md`). The end of a run sets project and creator in the row (`JobRunner`), not in the cached object; `ColibriStoreManager.persist` keeps them when a store is written again (since 2026-12-28; before, a store belonged to no project while its load ran). A new store has none until its first run has ended.

### 2.3 OLAP & dashboards

```mermaid
erDiagram
  CONNECTION ||--o{ MANAGEDDIMENSION : dimensions
  MANAGEDDIMENSION ||--o{ MANAGEDATTRIBUTE : syntheticAttributes
  MANAGEDDIMENSION ||--o{ DIMENSIONACCESS : dimensionAccess
  MANAGEDDIMENSION ||--o{ DYNAMICELEMENT : dynamicElements
  DIMENSIONACCESS ||--o{ ELEMENTACCESS : "elementFilters (dimension)"
  DYNAMICELEMENT ||--o{ ELEMENTACCESS : "elementFilters (element)"
  DIMENSIONACCESS }o--|| COLIBRIGROUP : group

  VIEW }o--|| CONNECTION : connection
  DYNAMICELEMENT }o--|| VIEW : view
  DASHBOARDVIEW }o--|| DASHBOARD : dashboard
  DASHBOARDVIEW ||--o{ CHARTVIEWSETTING : charts
  DASHBOARD }o--|| PROJECT : project
  DASHBOARD }o--|| CONNECTION : connection
  DASHBOARD }o--o{ COLIBRIGROUP : viewerGroups

  USERSETTING }o--|| COLIBRIUSER : user
  USERFAVORIT }o--|| COLIBRIUSER : user

  DASHBOARDVIEW ||--|| VIEW : "ISA (dtype=111)"
```

- `ManagedDimension` is colibriweb's own metadata layer over a raw OLAP dimension (on a given `Connection`), fanning out to synthetic attributes and two kinds of access-control overlay: `DimensionAccess` (group-scoped restriction) and `DynamicElement` (computed/virtual element, optionally view-scoped). Both share the `DimensionMeta` shape (§2.1) and both independently declare `TABLE_PER_CLASS` inheritance with no further subclasses today.
- `ElementAccess` rows belong to *either* a `DimensionAccess` *or* a `DynamicElement` (both FKs nullable, mutually exclusive in practice) — it's the actual per-element allow/deny/weight rule.
- `View`/`DashboardView` are further links in the `Component` single-table tree (via `Layout`): a `View` belongs to a `Connection`; a `DashboardView` additionally belongs to a `Dashboard` and owns its chart configs (`ChartViewSetting`).
- `Dashboard` itself belongs to a `Project` and a `Connection`, with its own `viewerGroups`. Its `views` collection is `@Transient` — the real FK is the inverse side, `DashboardView.dashboard`. The views' order is `DashboardView.sortOrder` (the collection is loaded in that order); the XML export writes the views in that order and the import takes the order from the document, also for views it reuses by name from an earlier import. Every dashboard has one filter view (`DashboardViewType.FILTER`, `Dashboard.ensureFilters`), which the dashboard editor requires. The export (`Dashboard.toXml`) writes it only once it has a layout (`componentXML`), so `Dashboard.fromXml` adds an empty one when the document has none: for the OLAP API's XML import (`POST /api/olap/dashboards/xml`, since 2026-12-10) and for a project restore (since 2026-12-11; before, such a dashboard could not be opened in the editor). An imported view keeps the whole imported `<view>` element as its `componentXML` (`Layout.fromXml`); the export builds on that text and replaces the blocks it writes from the entities (`<access>` in `Layout`, `<dynamicElements>` in `View`, `<charts>` in `DashboardView`) instead of appending them, so an export of an import gives the same document again. Until 2026-10-14 every export and import added a copy of each, and the import read the first, oldest `<charts>`.
- **No component name twice in a project file** (since 2026-12-27): the import matches components by name, so of two connections of one name the second silently overwrote the first, and the OLAP parts of both went into it. `Project.fromXml` now refuses such a file before it changes anything (`NamingRules.duplicateComponents`), so the restore, the project validation (`Components.validateProject`, which reports it with the other problems) and the UI's import all do. The export writes the component's name from the entity (`Component.toXml`), not the one in its XML: a connection cloned in KJUB kept its source's name there.
- **In a project file** (`Project.toXml`/`fromXml`, 2026-10-24): ETL components (since 2026-12-19), views and dashboards are written in id order and matched on import by name, each existing one once and in id order, so that two of the same name in a project keep their content apart on every restore (before, both went into the first existing one and the second was deleted). A dynamic element of a view is listed in its dimension's section with a `<view>` child naming the view, empty for a view without a name (older dashboards' filter views); before, such an element went out without the child, and every import created it once more as a global element. A View's export template (`Layout.exportTemplateId`, a `UserFile` of this installation) is written as `exportTemplate` (file name), `exportTemplateGroup` and `exportTemplateSize` and resolved on import by `UserFile.resolve` (group and name; of several the one of that size, else the newest); a file without the attributes leaves the target's link alone, one that names a file the target lacks clears it. So the group files go to a new installation before the projects (§3.11).
- `CellFormat` (format-template values: currency, grouping, fraction digits) is referenced only via `Layout.viewFormats`, which is `@Transient` — there's no persisted FK link from a `Layout` to its `CellFormat`s today. A format has no position for the currency sign and no separators of its own: both come from the View's language (`CellFormat.getNumberFormat(locale)`), e.g. `de` gives "1.234 €", `de-AT` "€ 1.234". Where a language groups plain numbers differently from amounts (`de-AT`: a space), numbers and percentages take the amounts' separator, so one View doesn't mix "7 278" and "€ 7.278" (`CellFormatLocaleTest`).

### 2.4 Users & security

```mermaid
erDiagram
  COLIBRIUSER }o--o{ COLIBRIROLE : roles
  COLIBRIUSER }o--o{ COLIBRIGROUP : groups
  COLIBRIUSER ||--o{ USERFILE : "userFiles (creator)"
  COLIBRIROLE ||--o{ ROLEPERMISSION : permissions

  COLIBRIROLE ||--|| SELECTIONITEM : "ISA (mapped superclass)"
  COLIBRIGROUP ||--|| SELECTIONITEM : "ISA (mapped superclass)"
```

**Login sync** (`UserSessionProvider.syncUser`, run by the JSF session once; since 2026-11-30 not by the APIs, see **API caller** below): copies the identity's profile, groups and effective roles onto the `ColibriUser`. It re-loads a caller-supplied user into its own transaction, since changes to a copy loaded outside it were never flushed. It writes roles/groups only when they actually differ; they're bags, and the former clear-and-re-add rewrote every join row on each call (lifetime counters on the dev database: ~1.03M role-row inserts/deletes). It returns the user already `initialize(2)`-ed, so callers without a transaction don't hit lazy-loading errors. Roles come from the token only: `ColibriUser.adminUser` gives none, it names the user scheduled jobs and services run as. A deactivated user (`active` false) has no access: an API or MCP caller gets no roles (`rolesOf`), access tokens stop. A web login whose token holds a role of an enabled scope activates them again (`reactivate`, only here); without one they stay deactivated and end on `/noaccess.html`. A running session goes on until it ends. If the sync fails, the session has no user: it doesn't go on with the roles stored before.

**API caller** (`UserSessionProvider.apiUser`, by `ApiSupport.currentUser` for the ETL and OLAP APIs (and a private part's) and the MCP servers, since 2026-11-30; plan `resource/doc-internal/plans/ai-mcp-integration.md` §5): only the web login stores groups and roles. An API or MCP token, from the API realm, gets the user's row by name (created with the token's profile only when missing) and a copy of it that is never persisted, holding the token's effective roles and the existing active groups the token names (unknown names logged, not created). Before, every API call synced the token into the row like a login and overwrote what the web realm had given a user of the same name. References use the row (`ApiSupport.managedUser`: `stamp`, modificators, executions); `JobRunner` looks the user up by id. Access checks therefore judge a user by **its own groups**: `IAccessControlled.isAllowed(user)` mirrors `getAllowedUsers()` (viewer groups, a dashboard's dynamic access groups, the project's, creators) with `ColibriUser.isInAnyGroup`/`isMemberOf`, and `hasAccess` uses it; a dimension's group restriction (`ManagedDimension.getRestrictedDimension`) applies to `user.isMemberOf(group)`. Before, both read the groups' stored members. For a web login the result is the same; `getAllowedUsers` stays for lists, and the web UI's list queries (`AccessUtil.getAuthCriterion`) still join stored members. The client API (colibri keys, `ClientApiSupport`) reads the stored row.

**Where users come from.** Every caller finds the user with `ColibriUser.findByUsername`, which ignores case: Keycloak delivers usernames in lower case, older users are stored in mixed case. If none is found, the login sync creates the user (`createUser`, never with a blank username). Only two other paths create users: the user backup restore (`SyncUtil.restoreUserBackup`, used by the REST API and `SyncJob`), which matches by the `username` that `ColibriUser.toXml()` writes and skips entries without one; and `TaskController.checkDBInit`, which creates `admin` in an empty database. Usernames are unique whatever their case: `ColibriUser` declares the unique index `colibriuser_username_lower_key` on `lower(username)` (`@Index` with the expression in parentheses), so the schema update creates it in a new database. On the existing servers it was created by hand in 2026-10 after the duplicates were removed (`resource/doc-internal/fixes/duplicate-users.md`); Hibernate leaves an existing index alone and logs one `HHH000475` info line per start, because it cannot read the columns of an expression index. Until 2026-10 the export did not write the username, so each restore created every user again without one (1428 such rows on the dev database, removed 2026-10-06).

`AccessToken` (table `accesstoken`, package `security.token`) belongs to one `ColibriUser`: a personal key for the client API, stored as its hash (§3.12).

`ColibriGroup` is the hub of the authorization model: besides user membership, it's the `viewerGroups` target for `Project`, `Dashboard`, and `Layout`, the `group` FK for `DimensionAccess`. Members beyond users (since 2026-11-26): core asks the bean `extension.GroupMembers` for a group's members, whose external ids a portal role's dimension restrictions match (`IPortalRole.getUniqueExternalIds`), and for the members in a group's XML. A private part may provide it; without one the default `NoGroupMembers` answers: none. The group caches the ids it read (`ColibriGroup.getMembers`, transient), because the dashboard's calculation threads use them without a session; `initialize` reads them, and the provider resets them on a change. A list of groups (`GroupModule.GroupList.initializeResults`, since 2026-12-26) reads the members of all its groups with one call (`GroupMembers.read(Collection, …)`) and their users with one query before it initializes them: a query per group, each after a dirty check of everything loaded, took 5 seconds for the 645 groups of the access rule's group selector. The same package holds the other extension points: `PortalGroups` (portal groups and their dashboards for the OLAP data API) and `PortalSync` (a private part's backup, run by `SyncJob`), each with a `No…` default bean; `extension.Extensions` finds them for code that is not a bean; the beans it looks up must be `@Unremovable` (ArC removes beans that nothing injects, and `Extensions` fails rather than fall back to the default). Core code doesn't import the private part's classes, so that a build without it compiles (`resource/doc-internal/plans/public-distribution.md`). `ColibriRole` carries the actual permission grants (`RolePermission`, scoped by `target`/`action`). Table names are overridden here: `ColibriGroup`→`colibrigroup`.

### 2.5 Admin / system config

```mermaid
erDiagram
  JOB }o--|| FETCHINTERVAL : interval
```

Plain lookup tables (`FetchInterval`, `GlobalVariable`, both `SelectionItem`s; every active global variable goes to every execution, project types and variable scopes were removed in 2026-10 with migration `M31`) plus `SystemMigration` (`entity/system`), a no-relations entity tracking which DB migrations have been applied.

### 2.6 Further scopes

A private part can add scopes of its own, with their entities, pages and REST APIs, through the extension points of §2.4 (`com.proclos.colibriweb.extension`); core code never imports from it. The public tree contains none.

## 3. UI module structure (module → list → editor)

colibriweb's hand-written JSF screens (i.e. everything except the XSD-generated generic ETL component editor internals — see callout below) follow one consistent three-tier shape: a **Module** (one per entity/vertical) exposes a **List** and an **Editor**, both backed by generic abstract classes.

### 3.1 The generic pattern

```mermaid
classDiagram
  class IModule~T~ {
    <<interface>>
    +getList()
    +getEditor()
    +getModuleConfig()
    +init()
    +takeScope()
    +create()
    +open(id, reinit)
  }
  class IResultController~T~ {
    <<interface>>
    +getResults()
    +getAllResults()
    +delete()
  }
  class IModuleList~T~ {
    <<interface>>
    +getConfig()
    +initialize(ModuleConfig)
  }
  class ResultController~T~ {
    <<LazyDataModel~T~>>
  }
  class ModuleList~T~ {
    <<abstract>>
    +preRemove(T, EntityManager)
  }
  class MasterDataList~T~
  class ComponentList~T~

  class IEntityController~T~ {
    <<interface>>
    +select(id)
    +persist()
    +createNewInstance(initializer)
  }
  class EntityController~T~ {
    <<abstract>>
  }
  class BaseEditor~T~ {
    <<abstract>>
  }
  class BaseEditorETL~T~ {
    <<abstract>>
  }
  class ETLComponentEditor~T~ {
    <<abstract>>
    +provideShadowEntity(T)
    +copyToEntity(T)
  }

  IResultController <|.. ResultController
  ResultController <|-- ModuleList
  IModuleList <|.. ModuleList
  ModuleList <|-- MasterDataList
  ModuleList <|-- ComponentList

  IEntityController <|.. EntityController
  EntityController <|-- BaseEditor
  BaseEditor <|-- BaseEditorETL
  BaseEditorETL <|-- ETLComponentEditor

  IModule ..> IModuleList : getList()
  IModule ..> IEntityController : getEditor()
```

- `ResultController<T>` extends PrimeFaces' `LazyDataModel<T>` directly — this is the whole trick behind the generic list: the bean itself binds to `p:dataTable value="#{module}"` in the shared template, no adapter needed. `getMasterData()` loads every active entity the user may see and initializes each (a group: its users and members, §2.4); a page that shows only their number takes `getMasterDataCount()` (since 2026-12-26: the ETL project page loaded all 645 groups for "0 of 645 Groups", over 4 of its 5 seconds).
- `ModuleList<T>` is where the real generic behaviour lives: selection/bulk ops (activate, deactivate, delete, export/import/excel), favourites, column/display-descriptor handling, search and sort — with `preRemove(T, EntityManager)` as the one abstract extension point. `MasterDataList` (default sort by `sortOrder`/`label`, for `SelectionItem` lookups) and `ComponentList` (ETL-specific: scope/project auth filtering, `ConfigManager` XML cleanup on delete) specialize it. The list import (`importTransferable`, the gear menu's "import entities") confirms what it imported in the info growl (`ModuleList.reportImported`: the name, or the count and the first five names) and shows a file of another kind or a failure as an error (`import.*` messages); before 2026-10-16 it said nothing, and a failure was only logged. An uploaded file unpacks to at most 512 MB (`XMLUtil.decompressUpload`, since 2026-12-23): a few megabytes of gzip can unpack to more than the heap.
- **A list that saves an order itself** (drag and drop, `onRowReorder`, in its own transaction) raises the version of every entity it moves. An editor holding detached copies of them must take the new `sortOrder` and `version` over, or its next save fails with "Row was already updated or deleted by another transaction" (`StaleObjectStateException` in `HibernateUtil.checkMerge`) or writes the old order back. The KJUB project page does it through `OlapConnectionList.setReorderCallback` → `OlapProjectEditor.connectionsReordered` (since 2026-11-17: on stage, creating a connection, dragging it and saving failed). A new project is registered with the ETL backend (`BaseEditor.checkETLReady`) when it is first saved, not while it has no name; before, its first connection's metadata failed ("Manager name … not valid in locator"). A connection gets its managed dimensions (`ConnectionEditor.checkDimensions`) when it is selected on the KJUB project page, when its database changes, and when it is created there; until 2026-11-17 selecting it did not, so of the connections added in the ETL scope only the one selected when the project opened got them (stage: the second of two never did).
- `EntityController<T>` is the single-entity CRUD core: holds `instance`, wires `EntityManager`/`Security`/`UserSession`, implements `select(id)` (find + security check + `instanceSelected()` hook) and `persist()` (merge + creator/modificator stamping + `instancePersisted()` hook). `BaseEditor` adds UI-editor concerns shared by every hand-written editor (collapsible panel state, unsaved-changes tracking, `addToBackend(Project)`); `BaseEditorETL` adds ETL-only panels (flow-graph, log, history) and `ETLDataUtil` wiring.
- A **module doesn't extend a common base class** — it's a plain `@Named @ViewScoped` bean implementing `IModule<T>` directly — but it conventionally declares its List and Editor as **private static nested classes**, lazily instantiated via CDI `Instance<>` and initialized from `getModuleConfig()`. Navigation is centralized on the interface: `IModule.create()` and `IModule.open(id, reinit)` both build the `.../edit.xhtml?...` URL a list row or "new" button link to.

`ETLComponentEditor` is also the base for the XSD-generated generic component-config screens (driven by `UIComponentModel`/`UIComponentController`, rendering fields from each component type's XSD descriptor) — see §3.3 for that mechanism. This section covers the surrounding editor lifecycle: `provideShadowEntity`/`copyToEntity` as extension points, `applyChanges`/`saveChanges`/`revertChanges`, clone/move/delete, flow-graph + preview/execute triggering.

### 3.2 `.xhtml` wiring convention

**Facelet paths are absolute** (since 2026-11-26): `ui:include`, `ui:decorate`, `ui:composition` and the `.xhtml`
paths passed in `ui:param` name the file from the web root (`/KJUB/view/elements/settingsEditor.xhtml`), never relative
to the including file. MyFaces 4.1 refuses a relative path that leaves the "application base" (the first resource
root), and dev mode with the private part has two roots (`src/main/resources` and the private part's): every
page failed with "Path escapes application base". Absolute paths are resolved over all roots. `FaceletPathsTest`
keeps it so.

One folder per module/entity, mirroring the scope it lives under:

```
ETL/connection/list.xhtml
ETL/connection/edit.xhtml
ETL/connection/elements/settingsPanel/content.xhtml
ETL/connection/elements/settingsEditor/content.xhtml
```
(repeated for `extract/`, `transform/`, `load/`, `job/`, `project/`, `execution/`, `store/` under `ETL/`, and for `dashboard/`, `project/`, `view/` under the OLAP scope `KJUB/`.)

- `list.xhtml` includes the shared `templates/common/moduleList/moduleListPage.xhtml`, passing `module="#{xModule.list}"` and `target="#{xModule}"` — that template embeds the generic `moduleList.xhtml` (`p:dataTable value="#{module}"`) plus `tableItem.xhtml`/`filterGroups.xhtml`/`columnToggler.xhtml`. A `@UIDisplay(type = "bar")` column renders its value with an inline bar in front (`.inlineBar`, the same as the OLAP monitor's memory column), its share from `ModuleList.barPercent(column, item)`, which a list with such a column overrides. A `@UIDisplay` getter runs for every row of every list that shows the column, inside the request's transaction, so it must not change the entity: sorting a mapped collection in place (`Collections.sort(roles)`) makes it dirty, and Hibernate rewrites the collection and raises the entity's version at commit; sort a copy (`ColibriUser.getRolesString`, `doc-internal/fixes/user-rewrite-and-editor-race.md`).
- `edit.xhtml` includes shared panel fragments (`ETL/panels/{settingsEditor,settingsPanel,logPanel,flowGraph,actionPanel}.xhtml`), each parameterized with `module`, `editor`, `entity`, and a `content` pointer into the module's own `elements/{settingsEditor,settingsPanel}/content.xhtml` — so only that inner partial is hand-written per entity; the chrome around it is shared.
- **Fragments are not pages** (`system/FragmentAccessFilter`, web.xml, 2026-11-11): only pages check their scope, so a direct request (`.xhtml` or `.jsf`) for a Facelets file in a folder `elements`, `panels`, `common`, `templates`, `tags` or under `/layout`, `/resources` gets 404; Faces resources (`/jakarta.faces.resource/`) pass. A new page must not live in such a folder.
- Every list/edit page carries `<f:metadata><f:event type="preValidate" listener="#{xModule.takeScope()}"/> … <f:viewAction action="#{xModule.takeScope()}"/></f:metadata>`. The `preValidate` event (since 2026-11-06) sets the scope in the validation phase, before the view parameters are applied: the `id` loads the entity, and its access check (`postSelectSecurityCheck` → `Security.hasPermission(entity, …)` → `AccessUtil.hasAccess`, which accepts the given scope's admin role) and everything else that reads the current scope during the load then use the page's scope, not the previous page's. Before, a URL opened right after a page of another scope checked against that scope (granting an admin of the other scope access, or refusing a user without a role there). The view action stays as a second, idempotent call. Neither runs on an ajax request: MyFaces publishes the view root's `preValidate` only when it processes the whole view, and a partial request (`process="@this"`) does not. Since 2026-11-21 `UserSession.getCurrentScope()` therefore answers, inside a Faces request, with the scope of the request's page, taken from its top folder (`ETL`, `KJUB`, or a private part's), or with the scope a `setCurrentScope()` of the same request set; the session's value only outside a page (REST, jobs, error pages). Before, the scope was the session's alone, so an ajax request ran in the scope of the page last loaded anywhere in the session: a filter change in one tab after a page of another scope in another tab, or after the browser's Back, was checked in that scope. The scope is per request, not per tab (`@ClientWindowScoped`): a tab's own value would still be wrong after portal → KJUB (app switcher) → Back, where the page comes back from the browser's cache without a request, and a duplicated tab shares its `jfwid`; only the request knows its page. The value lives in `FacesContext.getAttributes()` (keyed by view id, so a forward to another view gets that view's scope). `setCurrentScope()` still writes the session's value too, which menus, the landing page and code outside a page read. **So a page that takes a scope must live in that scope's top folder**, as all do (checked 2026-11-21: every `takeScope()` sets the scope of its page's folder); a page elsewhere gets the session's value on its ajax requests. Ajax requests still get no navigation check (`checkNavigation`) of their own, only the checks inside their listeners, now in the right scope. Every refusal of `Security.checkRestriction`/`checkNavigation` is logged as a warning with user, action, scope and object; the error page ("not authorized") does not say which check refused. An `immediate="true"` view action is no way out: MyFaces calls `renderResponse()` after the last view action of a request (`UIViewAction.broadcast`), so an immediate one as the last skips the view parameters (the immediate `reportWithoutEdit()` works only because `takeScope()` comes after it). The dashboard editor also serves the portal's dashboards, for users who may have no KJUB role (role `producer` only): nothing in its loading may check a KJUB permission. Its edit and report pages without `id` (e.g. restored after a login whose first request was a postback) redirect to the dashboard list; dashboards are created in the OLAP project and always opened by id. Scope ids: `ScopeProvider.ETL`, `KJUB` (0, 1; a private part's scopes after them; the order of the files under `WEB-INF/config/modules`, before `colibri.scopes.enabled` filters them).
- **An edit page without `id`** (`EntityController.setId(null)`) starts a new entity only where that is how one is made, the list's create button (`IModule.create()` goes to `edit.xhtml` without parameter), and only when `allowCreation()` holds (an ETL component needs an active project). Otherwise, and on the pages whose entities are made elsewhere (`createsWithoutId()` false: Views and dashboards, made in the KJUB project; executions; stores), the page redirects to the `list.xhtml` beside it. Before 2026-11-25 such a URL (a bookmark, a page restored after a login whose first request was a postback) ended on the error page: a refused creation, or a View without a connection.
- **Report pages (KJUB Views and dashboards, role reporter).** `KJUB/view/report.xhtml` and `KJUB/dashboard/report.xhtml` are the read-only presentation for users without the `edit` permission of the scope. A reporter holds only `view`, a viewer also `edit` (`TaskController.ensureRole`). The two pages are read-only by what they contain: they include none of the editor's panels, toolbars or commands, only the table (`viewTable.xhtml`) or the dashboard panel (`analyticsPanel.xhtml`, `analyticsChartTree.xhtml`) with the parameter `reportMode`, which leaves out the remote commands for expanding, sorting and drill-through (the cells' click handlers get empty functions), search, column resize, row selection (except in a dashboard's SELECTION and PDF tables, which are read by selecting), the filter inputs (shown as text, `DimensionConfig.getFilterText`), widget drag and the manage tools; scrolling, the xlsx download and the help link remain, and the favourite star. A dashboard has its star in front of the help icon of the dashboard panel (`favoriteStar.xhtml`, every role) and its report page has no left panel, as for a viewer; a View keeps the star in its left panel, and the View report page has a left panel with name, description, filter selections, the star, the help link and the download (the table has no header line there). Project and name are text there, since the project page needs `manage`. The edit pages carry a second view action, `xModule.reportWithoutEdit()` with `immediate="true"`, so it runs before the `id` parameter loads the entity: `Security.reportWithoutEdit` redirects a user without `edit` to the report page. A new control in one of the three shared templates has to respect `reportMode`; a new panel of an editor needs nothing. `reportMode` is unset on the edit and portal pages, so use it in expressions (`not reportMode`, `reportMode eq true`), never as a bare boolean attribute value.
- **Stylesheets.** `css/default/default.css` (application-wide) and PrimeIcons come from `commonHeader.xhtml` for every page of the default template; a page's `head` section adds only its own sheets: `etlcomponent.css` (ETL editors), `viewtable.css` (View and dashboard tables), `analytics.css` (dashboards), `admin.css` (ETL admin), `flowgraph.css`; `icons.css` and the fonts are linked by the header and by a page theme's shell (§3.8). Pages under a theme shell (no `commonHeader`) load `default.css` themselves. The PrimeFaces theme is our copy `resources/primefaces-material-compact/theme.css` (`primefaces.THEME`), a jar theme with about 400 declarations changed: the primary colour as `var(--primary-color)` (so each scope brings its own colour), compact paddings and font size. **Layout classes instead of inline styles:** recurring layouts are classes at the end of `default.css` (`fieldPair`, `editorHead`, `labeledForm`, `dialogActions`, `labelGrid`, `iconText`, `iconOnly`, `actionBar`, `ellipsisLink`, `stackLink`, `treeActions`, `infoHead`, `infoGrid`, `checkboxRow`, each with its meaning), replacing 145 inline `style` attributes (2026-11-06, pixel-identical before and after on 37 page states). Use them instead of a `style` attribute. A class has less weight than an inline style: where a theme rule with `body …` sets the same property, the class needs that weight too (`body .ui-chkbox.checkboxRow`).
- **Page grid and fluid panels.** The default page (`commonBody.xhtml`) lays out `.colibri_container` as a grid of `left`, `center` and `right` (rules in `css/default/default.css`, not in the template; the column rules apply only inside `.colibri_container`, since a portal theme's page carries `colibri_left`/`colibri_center` on its own layout: from 2026-11-06 to 11-08 they reached a theme's main column too, whose `1fr auto` rows pushed a short home dashboard to the bottom of the page); with `panelMode="fixed"` the columns are `auto auto 1fr`, a central editor (`.centralEditor`) is 1000px wide, a right panel (`.rightEditor`) at least 600px (flow graph 380px). `component.js` (`watchPanelColumns`) puts the classes `centerOpen` and `rightOpen` on the container while the center or right column shows a panel (PrimeFaces' `show()`/`close()` only toggle `display`, hence a `MutationObserver`). A page that sets `panelMode="fixed fluid"` gets, while both are open, a central editor that takes the width the right panel leaves instead of 1000px (the center column's `min-content` minimum switched off); the split comes from the custom properties `--fluid-center-min`, `--fluid-center-max` and `--fluid-right`: KJUB project page (`.projectPage`) 560–1000px for the connection editor and `minmax(560px, 1fr)` for the right panel (since 2026-11-13; before, the defaults 560px–1fr against 480–560px gave the connection editor all the width of a large screen while the dimension panel stayed at 560px; up to about 1920px the split is unchanged), ETL editors 1.25fr against `minmax(380px, 1fr)` for flow graph or preview, View editor exactly 660px (the width of the dimension editor and the View settings; narrower, the buttons slide under the table; wider left a gap before the table, until 2026-11-09), the table takes the rest; only while the drill-through panel (no width of its own) is open is it 0.8fr against the table's 1fr (class `drillOpen`, which `watchPanelColumns` sets while a `.drillPanel` in the center column is visible, so the rule doesn't depend on PrimeFaces' inline styles). `panelMode="fixed fluid collapsible"` (KJUB project page and the six ETL editors since 2026-11-06, not the View editor, whose left panel is the dimension layout it works with) adds: below 1700px the left column shrinks to a 78px strip with its tools as icons, the save button and a toggle (`toggleLeftColumn`, class `leftPinned`; the column then lies over the editor as a drawer). The left panel's header carries the class `leftHeader` and the toggle link (`KJUB/project/elements/settingsPanel.xhtml`, `ETL/panels/settingsPanel.xhtml`); its labels shorten with an ellipsis so the save button keeps its place. The View editor collapses its center instead: `watchPanelColumns` also sets `rightDetailOpen` while the right column shows a panel of class `detailEditor` (the dynamic element and attribute panels, `KJUB/project/elements/dynamicPanel.xhtml`, `attributePanel.xhtml`, which on the View page open on the right in place of the table). That panel then takes the right column's width instead of 1000px and the dimension editor stays at 660px; below 2000px (where the dynamic element panel would get less than about 900px) the dimension editor (`KJUB/view/elements/dimensionEdit.xhtml`, class `dimensionEdit`, header `centerHeader`) shrinks to a 52px strip with its name written vertically, the help and close icons (sync and save-and-close, class `notInStrip`, only in the full header) and a toggle (`toggleCenterColumn`, class `centerPinned`; the column then lies over the detail panel as a drawer, z-index above the inline `z-index:1` of `commonBody.xhtml`'s center column). `centerPinned` ends when the detail panel closes, and after a row or create button of the drawer's lists has opened another element (on the next `pfAjaxComplete`). The dashboard editor (`KJUB/dashboard/edit.xhtml`) takes the same layout during the detail edit of a View: its `pageName` adds `viewPage` and its `panelMode` becomes `fixed fluid` while `detailEdit` holds (both `c:set` without scope, so the expressions are evaluated again when `setDetailEdit` renders `bodyContent`). That render replaces `.colibri_container`; `watchPanelColumns` therefore also runs on every `pfAjaxComplete` and watches a container it has not yet seen (`colibriPanelWatch`). Tables inside were made to fit: proportional widths in the filter table (`dynamicPanel/filterPanel.xhtml`) and the composite attribute table, a wrapping header in `ETL/panels/previewTree.xhtml`, the Timespan dynamic element's From and To calendars (`dynamicPanel/timespanPanel.xhtml`, class `timespanPanel`: columns of at most 330px without horizontal padding, day cells sized by a container query on the column, the Years/Months/Days/Dynamic row on one line) and the other types' lists (`dynamicPanel/selectionPanel.xhtml`: `minmax(0, 1fr)` columns, no side padding), with the dynamic element panel's split between configuration and preview as `7fr 3fr` (`70% 30%` plus the gap ran over the right padding) and its preview header (class `dynamicPreview`) keeping search and attribute on one line, narrower cell padding in the dimension panel's lists, and the `@UIDisplay` widths of `DynamicElement`, `ManagedAttribute` and `DimensionAccess` (Tag 15% instead of 150px, so the name column keeps room).
- **Ajax status ("Please Wait")** (`body/pageFeedback.xhtml`, `js/component.js`): a global `p:ajaxStatus` calls `showAjax()`/`hideAjax()`; the layer `#myAjax` covers the page (it stops clicks while a request runs) and shows the box. Since 2026-11-12 both come only after a request has run 500 ms (`AJAX_BLOCK_DELAY`): shown at once, the layer took the click of a button pressed right after typing in a field with an ajax change handler (the button's press blurs the field, its request starts, the layer appears, the mouse is released on the layer), so the button needed a second click. A request under 500 ms never blocks now. The layer had also kept the second click of a double click on a list link (the click selects the row by ajax first) away from the link; since 2026-11-19 a separate guard does that for every link that leaves the page: further clicks on links within 1 s (`NAVIGATION_GUARD_MS`) are dropped in the capture phase, so neither the link nor the row gets them, and the next page is loaded once instead of twice in parallel. Not guarded: clicks with a modifier key or another button, links with `target` or `download`, `#`/`javascript:` links (ajax command links), and a click whose default a handler prevented; `pageshow` clears the guard.
- **Confirmations** (design guideline, 2026-11-17). Ask before an action that destroys or replaces data, throws away
  unsaved work, or reaches beyond the user's own page (other users, running jobs, programs using a token): delete,
  restore, replace a plan variant, undo unsaved plan changes, release a lock, cancel a read, revoke a token. Don't ask
  for what the user can simply take back or for changes of the view only. What the page saves or deletes can
  mostly be taken back since 2026-12-24 (§3.19): it needs no question, the bar offers Undo.
    - **How:** a `p:confirm type="popup" message="…"` inside the command component. It opens at the button. The one
      `p:confirmPopup global="true"` (widgetVar `confirmPopup`, buttons No/Yes) in `body/pageFeedback.xhtml` answers
      every confirmation of the page, the theme shells included. A page or panel declares no popup of its own: until
      2026-11-17 several did (one in a table column, rendered per row), PrimeFaces then answered with whichever came
      last, and pages without one (the View editor) had none to use. The popup works inside a modal `p:dialog`
      (planning's copy dialog) and above it.
    - **Text:** one question that names the object and says the consequence, with the figures the user needs ("Roll back
      lock 3 on Orders: undo its 526 cell write(s)? The planning session of claude ends."). No `header`: the popup shows
      none.
    - **Polls:** a `p:poll` that re-renders more than itself carries `onstart="return !confirmOpen();"`
      (`js/component.js`): while a confirmation is open it skips its runs, so the button the popup answers for is not
      re-rendered away; it resumes afterwards. Until 2026-11-17 the OLAP explorer used native confirms for that reason.
    - **Not used:** the browser's `confirm()`/`alert()` and `p:confirmDialog`. The one native question is the browser's
      own "leave page?" for unsaved changes (`beforeunload`, `unsavedGuard.xhtml`, `component.js`): browsers allow no
      other dialog when a page is left, and they set its text.
- **widgetVars must be unique on the page.** PrimeFaces keeps one widget per widgetVar: a second component with the same widgetVar and widget type does not get its own widget, `createWidget` calls `refresh()` on the existing one with the new id, so the first component loses its widget (context menu, filter, scrolling act on the other one). A name built from an entity name collides when the same entity appears twice, e.g. the dimension editor and the dynamic element panel both showing a dimension's tree and selection table (fixed 2026-11-09). The tree tables (`dimensionTree`, `dimensionTable`, `previewTree`) therefore take their names from `LazyOlapTreeModel.getWidgetVar()`, numbered per instance (`tw_<n>`, the prefix keeps it a valid JSF id for the column toggler; plus `_filter`, `_selection`, `_selectionFilter`).
- **Client window (`jfwid`).** PrimeFaces' client window mode (`PrimeClientWindowLifecycleFactory`, faces-config.xml) gives every tab a window id, kept in `sessionStorage` and carried in the URL as `jfwid`; `@ClientWindowScoped` beans (`CurrentProject`, `PortalModule`) live per tab. A GET without `jfwid` is redirected to a newly generated id. PrimeFaces' own client script reloads a page that arrives under another id than the tab's, after the server has rendered it, and an `@ViewScoped` page renders twice (a dashboard calculates every widget twice). `js/clientwindow.js`, added after PrimeFaces' core.js to every page by `system/ClientWindowScript` (a PreRenderViewEvent listener, so the portal theme's own page shell gets it too), lets a tab take over an id the server has just generated for that request (URL without `jfwid` in a tab that has an id: address bar, bookmark) instead of reloading; the tab then starts with that window's state (no active project), as a new tab does. A URL with an unknown or stale `jfwid` in a new tab still renders twice (PrimeFaces asks for a new id, an id from the URL may belong to another tab). Redirects within the application keep the current id (`Redirect.withClientWindow`), links rendered by JSF carry it. The portal's group is per tab (`PortalModule`'s editor), but the portal role the access checks and data restrictions read is the user's (`ColibriUser.portalRole`, one per session; a scope switch away from the portal clears it): the editor sets it from the tab's group whenever a page reaches a dashboard viewer (`syncPortalRole`). Without a portal role, `ManagedDimension` doesn't restrict at all, so a portal dashboard (`DashboardEditor.portalMode`, set by `PortalDashboardViewer`) refuses selection and calculation without one (`requirePortalRole`, logged as a warning) instead of showing unrestricted data. A filter change in a dashboard (a common filter's search field, its attribute, a time span: `AbstractViewEditor.checkFilterChange`) only changes the editor's state, so in the portal it needs the same access as opening the dashboard (the portal role's group access, `Security.hasGroupAccess`), elsewhere the edit permission. Until 2026-11-11 it always needed the edit permission on the dashboard: a portal manager viewing a group's dashboards (impersonation) is not among their allowed users, so every filter pick there failed with `Not authorized: edit`.
- Bean naming: `@Named("xModule")` is the camelCase class name minus `Module` (`connectionModule`, `executionModule`, `accountModule`, …), referenced directly in EL (`#{connectionModule.list}`, `#{connectionModule.editor.entity}`).

### 3.3 Generic ETL component editor UI (XSD-driven)

`ETLComponentEditor` doesn't hand-code a form per component type — it renders one dynamically from the same per-component-class XSD that etlcore's `ConfigValidator` uses for server-side validation ([`etlcore-architecture.md` §2.4](etlcore-architecture.md#24-per-instance-validation-configvalidator-and-the-persisted-tree-configmanager)). Two colibriweb classes carry this: `UIComponentModel` (schema parsing + the value tree being edited) and `UIComponentController` (the JSF-facing tree/widget driver). `UIComponentModel` parses the XSD itself, directly, via the XSOM library (`com.sun.xml.xsom`).

```mermaid
classDiagram
  class ConfigValidator { <<etlcore singleton>> +getSchemaDocument(class, external) }
  class UIComponentModel {
    +UIComponentModel(implClass, componentType, external)
    +applyValues(Element)
    +generateModelXML() Element
    +initModel(expand)
    +getUIFieldValueRoot() UIFieldValue
  }
  class ComplexType {
    <<schema tree node, one per XSD type>>
    +typeName
    +minOccurs/maxOccurs
    +compositor
    +children
  }
  class SimpleType {
    <<field-type descriptor>>
    +annotation
    +documentation
    +isEnum()/isScript()/isConnectionField()
  }
  class SimpleTypeRestriction {
    +enumeration
    +minValue/maxValue
    +pattern
  }
  class UIFieldValue {
    <<value tree node, one per XML element instance>>
    +type ComplexType
    +children
    +value
    +getSelectionRoot()
  }
  class UIComponentController {
    <<Dependent bean>>
    +configure(UIFieldValue, ETLComponentEditor, TreeModel)
    +init()
    +buildTree()
    +getTreeNodeType(IUIField) String
  }
  class ProxyNode {
    +type String
    +field IFieldProxy
  }
  class ETLComponentEditor~T~ {
    #analyzer UIComponentModel
    #componentController UIComponentController
    +initEditor()
    +applyChanges()
  }

  ConfigValidator --> UIComponentModel : XSD source
  UIComponentModel *-- ComplexType : schema tree
  SimpleType <|-- ComplexType
  SimpleType --> SimpleTypeRestriction : type
  UIComponentModel *-- UIFieldValue : value tree
  UIFieldValue --> ComplexType : type
  UIComponentController --> UIFieldValue : root
  UIComponentController *-- ProxyNode : TreeModel
  ProxyNode --> UIFieldValue : field
  ETLComponentEditor --> UIComponentModel : analyzer
  ETLComponentEditor --> UIComponentController : componentController
```

- **Schema parsing** (`UIComponentModel` constructor): pulls the class's XSD from `ConfigValidator.getSchemaDocument(implementingClass, external)` — the exact same schema etlcore validates against — and walks it with a custom `XSOMParser`/`AnnotationParser` that captures both `<xs:documentation>` (tooltip text) and `<xs:appinfo>` (a small DSL string — `"connection.interface"`, `"script.groovy"`, `"hidden"`, `"expanded"`, …) driving widget choice and semantics, not just display. `getRestriction()` extracts XSD facets (`enumeration`, `min/maxInclusive`, `pattern`, `length`) into `SimpleTypeRestriction`. Certain element names (`connection`, `source(s)`, `executions`, `functions`, `comment`) are special-cased as `hasCustomHandle=true` — these are **not** generically rendered; they delegate to hand-built list/table panels (the same escape hatch a `Connection`/`Source` picker needs).
- **What the XSD may use**: recursive types (a group that refers to itself, as the `GoogleAnalytics` extract's `and`/`or`/`not` filters) render, one level per expanded node, with an "Add" per allowed child. An attribute's inline (anonymous) `<simpleType>` is typed by its nearest named base type (`UIComponentModel.namedType`: an inline enumeration over `string` is a `string`, its values still a choice), because `SimpleType.isBoolean` and the other type checks compare the type's name; until 2026-12-16 an inline type gave null there and the editor did not open the component (NullPointerException, found with the GA4 filters; `AnonymousAttributeTypeTest`).
- **Two parallel trees**: `ComplexType` is the schema (one node per XSD type, shared across instances); `UIFieldValue` is the value tree actually bound to the form (one node per XML element/attribute instance, back-pointing to its `ComplexType`). `applyValues(Element root)` walks persisted/shadow-entity XML into a `UIFieldValue` tree matched against the schema; `generateModelXML()` walks the (possibly edited) `UIFieldValue` tree back into a JDOM `Element` — the inverse conversion, run on save.
- **History**: when a save changes an ETL component's XML, `Component.prePersist()` keeps the version before it as a
  `ComponentHistory`, however the change came (editor, REST API, import). It reads that version from the database: an editor
  saves by merge, after which the entity knows only the new XML (until 2026-12-19 editor saves were therefore not recorded). A component
  keeps 50 versions (`ComponentHistory.MAX_VERSIONS`); the save that adds one deletes the oldest beyond that.
- **Secrets**: `Component.prePersist()` passes the XML of every ETL component, and the version it keeps as history,
  through etlcore's `StoredSecrets.protect`, so no password reaches the database in plain text, whichever way the XML came. It
  works on the column `xml`, not on `getComponentXML()`, which after a merge can still hold the version before it. The form
  never shows a stored secret (`UIFieldValue.isValueHidden`, also in the collapsed row): the input (`secretInput`) is empty and
  replaces the value when filled, "clear" removes it. Other encryptable fields keep the "encrypt" switch; switching it off
  removes the value instead of decrypting it, as for a global variable (`GlobalVariable.toggleEncryption`).
- **Help button**: next to the type selector (`ETL/common/componentHeader.xhtml`) a link opens the component reference in a new tab at the section of the edited type. `ETLComponentEditor.getHelpUrl()` builds it as `/docs/etl-components/<group>.html#<type in lower case>`: the group is the manager name (`connections`, `extracts`, `transforms`, `loads`, `jobs`), which is the page's file name, and the anchor is the heading of the type's section. A component section in `resource/doc/etl-components` must therefore keep the type name as its heading.
- **Messages**: `IUIEntityEditor.error/warn/info` and OmniFaces' `Messages` (`addGlobalError/Warn/Info`, `createError` for a
  `ValidatorException`; since 2026-12-13 instead of the old `at.adaptive` `MessageHandler`) add global faces messages; texts go
  as they are, a key of `messages.properties` only through `Messages.message` (colibri's, `system/config`); they show as overlays
  (`pageFeedback.xhtml`: growl for errors and warnings, 10 s; for infos, 3 s; both `p:autoUpdate`) and errors also in the
  box at the top of the page (`commonBody.xhtml`, `p:messages id="msg"`). Since 2026-11-17 that box is auto-updated too:
  an error stays until the next request, i.e. the user's next action, instead of until an action happened to update
  `:messages` (a planning refusal stayed on the page after later successful writes). Polls that report nothing ignore
  auto-update (`ignoreAutoUpdate`: the keep-alive poll in `userinfo.xhtml`, the OLAP live statistics), so an error isn't
  cleared unread within the minute; the ETL editors' polls report their run's messages and keep it.
- **Panel help (KJUB)**: a panel's help icon is the tag `colibri:helpLink` (`WEB-INF/tags/colibri/helpLink.xhtml`, taglib `WEB-INF/colibri.taglib.xml`) with a topic id. `HelpTopics` (`helpTopics`, `help-topics.properties`, plus the private part's `help-topics-extension.properties` where the build has it) turns the id into the address `/docs/<page>#<topic id>`; the section in `resource/doc/kjub-help` (or a private part's help site) carries the id as its anchor. Templates name topic ids only. `HelpTopicsTest` checks both directions. Where: on every closable panel (one with a close control) in its title bar, always as the leftmost icon (first child where the icons lie in a grid, last child where they float right); on a View next to the xlsx export; on the lists (the shared list template takes the topic as `ui:param helpTopic`) and the home page. Not on the non-closable left panels. Hover colour `--help-color`, not the title bar icons' red. Built: all of KJUB except the admin module.
- **Rendering**: `UIComponentController` doesn't drive a plain `ui:repeat` — it builds a `TreeModel<ProxyNode>` consumed by an OmniFaces `<o:tree>`. `getTreeNodeType(IUIField)` is the widget-selection dispatch: it inspects the field's `isBoolean()/isEnum()/isScript()/isInteger()/isFloat()` etc. (or the special `isConnectionField()/isSourceField()/isMetadataField()` predicates) and returns a node-type string. The xhtml chain: each component type's `elements/settingsEditor/content.xhtml` includes the shared `ETL/common/componentEditor.xhtml` (the `<o:tree>`), whose leaf nodes include `ETL/common/componentEditor/fields.xhtml` — a flat table of `<ui:fragment rendered="#{data.type == '...'}">` blocks, one per node-type string (checkbox for `boolean`, `p:inputText` for `string`, `p:spinner` for `integer`/`float` bound to the facet's min/max, `pe:codeMirror` for `code` with a mode derived from the annotation, `p:autoComplete` for selection/connection/source fields).
- **Plug-in point in `ETLComponentEditor`**: `initEditor()` builds `analyzer = new UIComponentModel(implClass, componentType, external)`, applies the entity's XML (`analyzer.applyValues(xml)`), wires `componentController.configure(analyzer.getUIFieldValueRoot(), this, rootNode)`, then `analyzer.initModel(...)` auto-populates required (or `annotation=="expanded"`) fields so a brand-new component still shows its mandatory shape. `applyChanges()` reverses it: `analyzer.generateModelXML()` → XML string → `copyToEntity(...)`. This is entirely orthogonal to the `provideShadowEntity`/`copyToEntity` extension points from §3.1 — those concern the JPA entity, not the XSD-driven form.
- **Type change** (`ETLComponentEditor.onTypeChanged()`, the type selector): the old type's model writes the configuration as edited so far (`generateXML()`: the settings tree, or the text in XML mode; also what isn't applied yet) into the shadow entity before the editor is rebuilt for the new type. `applyValues` then takes over every element and attribute, at any depth, whose name the new type's schema knows at that place, and leaves out the rest, so components with similar schemas (the tree transforms TreeFH, TreePC, TreeLE, TreeNC, for example) keep their common blocks; connection and sources are checked against the new type as on every initialisation and dropped when they don't fit. When the current configuration can't be read (broken XML in XML mode) the last applied one is used. Nothing is saved until the user applies or saves. Before 2026-10-29 the editor was rebuilt from the last applied XML, so unapplied edits, and the whole configuration of a component not applied yet, were lost.
- **XML view of a project** (`ETLProjectEditor`, `Project.toEditorXML()`, since 2026-12-20): the text holds the whole project, inactive components, active flags, tags and contacts included. Leaving the XML view, or saving in it, imports the text only when it was changed (`isXmlChanged()`); a text that can't be imported stays in the editor with the error. Before, the text held the active components only and was imported even unchanged, which deleted the inactive ones.
- **Copies of jobs don't start by themselves** (since 2026-12-20): a cloned project's jobs and a job copied under another name are manual and wait for clearance (`Job.awaitClearance()`), as after a guarded import; a job overwritten by a copy keeps its own schedule (`Job.keepScheduleOf`).
- **Text in generated XML**: use `XMLUtil.cdata(text)` instead of `new CDATA(text)`, which refuses a text containing `]]>` (a Groovy script with `a[b[0]]>4`).
- **Exports in the latest notation** (`Component.toXml()` → `toLatestNotation`, since 2026-10-29): every export of an ETL component (project file and backup through `Project.toXml`, the UI export, the REST backup `SyncUtil.getProjectBackup`) runs its configuration through the type's `IConfigurator.convertXml`, the conversion the engine applies whenever it loads a component: the registry gives the class (`ComponentFactory`, manager by `ETLLocatorUtil.getManagerName`), a new instance its configurator, with the converters its constructor installs (`setXmlConverter`). The conversion works on a copy; an unknown type or a failing conversion exports what is stored (logged as a warning). The database is not changed; an import stores what the file holds. So exporting and importing every project once leaves only the latest notation, after which the conversions (`convertXml` overrides, `ConfigConverter`, `getXmlConverter`, the editor's call in `UIComponentModel.applyValues`) can be removed. The single-component read of the ETL API (`GET …/{scope}/{name}`) still returns the stored XML.
- **Validation outside an editor** (`rest.etl.Components.validate`, formerly `ETLRestResource.validateConfig`, since 2026-10-09): `POST …/{scope}/{name}/validate` and `PUT …/{scope}/{name}` of the ETL API (§3.11) validate a submitted component as the editor's "validate" does (`ETLComponentEditor.validateComponent`): `ContextUtil.createDefaultExecutionContext(project)` gives a context with a `ConfigManager` of its own on a copy of the project's configuration; `setValidateOnCreation(true)` switches the schema check on and `getProjectManager().clear()` drops the project object taken over from the running system, so that the component is built from the submitted XML. Schema errors, unknown types and references to components that do not exist are reported. Before, the endpoint used `spawnReadOnlyInstance` alone: that shares the running system's project object, so an existing component was answered from the live instance without looking at the XML, a new one was built without schema check, and it stayed registered in the live project's managers. A **whole project** (a project locator, or none: the name of the submitted project) is validated by `Components.validateProject` (`POST /api/etl/projects/{project}/validate`): the project need not exist; it is added to a `ConfigManager` of its own, again with the schema check on and without the running system's project object, and every component of it is validated; all invalid components are reported, not only the first. The attributes `tags` and `active` of a project file (on the project and on each component, see Tags; the project's `contactPerson` and `contactOnError`; a job's `schedule`, `scheduleLabel`, `manual` and `service`) are removed first, as the restore does (since 2026-10-22; before, every project file exported since 2026-10-21 failed with "Attribute 'tags' is not allowed"). (`ConfigManager.getProject` alone instantiates the components through `initProjectComponents`, which swallows their errors.)
- **References outside an editor** (`editors/etl/ComponentXmlModel`, since 2026-10-09): renaming a component updates the references of its direct dependents: the fields that name a connection or a source (`getAllComponentNameAttributes`) and the calls in scripts (`APIExtender.getGuessedDependencies`). The editor does this on the models of helper editors and saves them (`ETLComponentEditor.rename`); `ComponentXmlModel.renameReference(model, ...)` is that logic, shared. The REST API (`/api/etl/components/rename` with `updateReferences`) has no editor: there `ComponentXmlModel` builds the model of each dependent from its stored XML (for a transform one model per function, as `TransformModule` does), lets the model say which values are references, and changes exactly these values **in the XML**: `applyValues` records for every `UIFieldValue` the element (and attribute) it was read from. The XML is deliberately not generated from the model there: without the editor's initialisation the model does not reproduce a stored component (checked 2026-10-09 against the 3,136 stored extracts, transforms, loads and jobs of the dev database: 1,600 identical, some with lost content). In place, 2,297 stay identical and 839 differ only by the conversion of an older format to the current one (`IConfigurator.convertXml`, which `applyValues` runs first; e.g. a job's `<execution>` elements wrapped in `<executions>`), which is what a changed dependent is then stored as. If a reference of a dependent cannot be changed, the rename fails before anything is stored.
- **Validation stays server-side and shared, not duplicated**: `UIComponentModel` re-derives only UI-facing hints from the XSD (`required` from `minOccurs`, enum dropdown choices, numeric spinner bounds) plus standard JSF `required` messages — `pattern`/`length` facets are parsed but not currently wired to a client-side validator. The authoritative check is still etlcore's: `ETLComponentEditor.addToBackend()` pushes the generated XML through `ConfigManager.add()`/`ConfigManager.validate(locator)`, which calls etlcore's `ConfigValidator.validate(implClass, config)` — full schema validation against the real XML, after the generic form has produced it.

```mermaid
flowchart TD
  XSD["Per-component-class XSD\n(ConfigValidator.getSchemaDocument)"] --> Parse["UIComponentModel ctor parses via XSOM"]
  Parse --> Schema["ComplexType / SimpleType schema tree"]
  Schema --> Apply["applyValues(persisted XML)"]
  Apply --> ValueTree["UIFieldValue value tree"]
  ValueTree --> Configure["UIComponentController.configure() + init()"]
  Configure --> TreeModel["TreeModel of ProxyNode"]
  TreeModel --> Render["o:tree (componentEditor.xhtml),\nwidget dispatch in fields.xhtml"]
  Render --> Edit["user edits UIFieldValue.value directly"]
  Edit --> Generate["applyChanges() calls analyzer.generateModelXML()"]
  Generate --> XML["JDOM Element"]
  XML --> Validate["ConfigManager.add() + validate()"]
  Validate --> CV["etlcore ConfigValidator.validate() (XSD)"]
  CV --> Persist["persisted componentXML"]
```

### 3.4 Process logic: no service-layer tier

**First step toward shared rules (2026-09-24):** `com.proclos.colibriweb.rules.NamingRules` holds the name rules for projects, connections, views and dynamic elements (allowed characters, case-insensitive uniqueness). Both the JSF validators (via `ValidationUtil.check`) and the REST API (400/409) call it, instead of each keeping a copy. Extend it one area at a time as rules get touched. **Component names** (since 2026-12-27) are unique within a project per type, ignoring case, extracts and transforms sharing theirs (`NamingRules.componentName`, `nameSpace`); `connectionName` is the same rule. The KJUB connection panel asks for the stored project's id (before, `getProject()`, its working copy without an id, so the check never found anything) and compares with the connection itself, not with the project's name, a clone may not keep its source's name (connections, dynamic elements, synthetic attributes), and the save checks once more. Choosing the database of a new connection stores it at once, so the name suggested from the database gets a number when it is taken. The component lists' file import refuses a name another component of the name space has. Data from before may still hold two components of one name: the ETL API then refuses the name (409 with the ids, `EtlRestSupport.findComponent`) and `?id=` on delete and rename says which one is meant. A wrongly configured component (`ConfigurationException`, `CreationException` without a bug behind it) is answered 409 with its reason by `ApiErrorMapper`, not logged as an unexpected error. View names are unique per project + connection among normal views only; a dashboard's views (`DashboardView`, copies) are unique only within their own dashboard (`dashboardViewName`), so the two never block each other. The other JSF name checks (ETL components, their clones, dashboards, dimension access, synthetic attributes) call `ValidationUtil.requireUnique(jpql, name, current, message)` (since 2026-12-13; before the `at.adaptive` `ParameterizableUniqueValidator`): it compares `lower(name) = :value`, where the old validator's `like` took `_` and `%` in a new name for wildcards ("sales_2026" refused while "sales-2026" existed), and reads one row. The clone dialog (`CloneHelper`, copy or move of an ETL component) checks the name only without **overwrite**; with it, a component of the same type and name in the target project is overwritten (`ETLComponentEditor.copyInstance` copies into it), and only a name of the other kind among extracts and transforms (they share their names) is still refused. Until 2026-12-13 a transform's check matched no type at all (its type list lacked a comma), so cloning a transform onto an existing one overwrote it even without the checkbox. A new project's name is always checked: the checkbox isn't shown for that target, and choosing it clears a box ticked before (until 2026-12-13 a stale tick let an existing name through, and the copy went into that project).

There is **no intermediate business-logic/service layer** between the JSF beans and etlcore for these hand-written screens — modules, lists and editors call straight into etlcore's `ConfigManager`, `Executor`, `Locator`, `ContextUtil`, `GraphManager`, etc. (`com.proclos.colibriweb.service.*` holds infra helpers (`SyncUtil`, `HttpSessionManager`, …) — not a CRUD/business facade for the UI. The REST APIs live in `com.proclos.colibriweb.rest.etl`, `.rest.olap` (§3.11, §3.7) — HTTP surfaces, not a facade the UI uses; the few shared helpers they introduced (`modules/portal/RuleSets`, `PortalAssignments`, `SyncUtil.preRemoveProjectWithComponents`) are used by the UI too.)

Representative flow — opening a running execution, watching its log, restarting on failure:

```mermaid
sequenceDiagram
  participant User
  participant List as ExecutionModule.ExecutionInfoList
  participant Editor as ExecutionModule.ExecutionInfoEditor
  participant DataUtil as ETLDataUtil
  participant Executor as etlcore Executor

  User->>List: click row (p:dataTable)
  List->>Editor: IModule.open(id) -> edit.xhtml?id=...
  Editor->>Editor: select(id) [EntityController]
  Editor->>Executor: getExecution(id) / getExecutionState(id)
  loop p:poll tick
    Editor->>DataUtil: checkMessages()
    DataUtil->>Editor: getNewMessages(executionId, afterId)
  end
  User->>Editor: click "restart"
  Editor->>DataUtil: restart/execute
  DataUtil->>Executor: createExecution(...) / runExecution(id)
```

### 3.5 Process logic: OLAP data analysis

The OLAP side has its own cross-cutting flow — opening a `View` or a `Dashboard` and getting live cube data on screen — structurally similar to §3.4's "no service layer" shape, but with one extra step: colibriweb's own access-control overlay (`DimensionAccess`/`DynamicElement`/`ElementAccess`, §2.3) sits between the editor and the raw OLAP connection, rewriting the dimension tree before any cube query reaches `palojlib`.

- **Entry point**: `ViewEditor`/`DashboardEditor` (`colibriweb/.../editors/olap/`) lazily build a `ViewDetail`/`ChartDetail` (both `extends LayoutDetail<T>`) for the `View`/`DashboardView` being opened. `LayoutDetail.calculateOlapData()` is the trigger — called on first render and again after any filter/dimension change in the editor.
- **Portal groups read only protected cubes** (`olap/PortalCubeGuard`, 2026-11-11): for a user with a restricted portal role, `LayoutDetail.calculateOlapData` and `OlapQueryService.run` refuse a cube that has no dimension restricting by itself: only some dimension types cut the cells down to the group's members (`PortalCubeGuard.restrictingTypes`, per `StakeholderType`); a dimension that only hides the other members' elements keeps the totals above them. The widget shows the reason in place of its data. A restricted group of a type without restricting dimension types reads nothing (`ManagedDimension.getDynamicDimension` throws, the `PortalGroups` provider lists no dashboards).
- **The portal group is a value of the calculation** (2026-11-12): every calculation names the group (`IPortalRole`) it restricts for, null for none (KJUB, ETL, the client API: the KJUB access rules only); `ColibriUser` has no portal role. A portal page gives its `DashboardEditor` the tab's group (`setPortalRole`; tabs may be on different groups), the editor hands it (`calculationRole()`) to `AsyncDashboardLoader`, `ChartDetail`, `CommonFilterDetail` and its `ChartEditor`s; `LayoutDetail.getPortalRole()` keeps it for later reads, and `ViewLoader`, `ManagedDimension.getDynamicDimension(user, role, …)`, `PortalCubeGuard.refusal(cube, role)` and `OlapQueryService.run` take it as a parameter. A portal editor has its own `DynamicElementCache` (dynamic elements restricted for its group), not the session's. `Security` resolves a dashboard's group resolver for `hasGroupAccess` (a portal group's access) and, in `hasPermission`, only in the portal scope. The resolver (a dashboard's `stakeholderFilter`) is matched as a search in the group name, ignoring case (`RegexEvaluator`); `olap/PortalGroupResolver` (2026-11-12) holds that rule for the dashboard editor, which shows in the tooltip of the settings panel's "Restriction" tag which active groups match (the tag red while refused) and refuses to save an invalid resolver or one that matches the empty name (and therefore every group: a trailing `|`, `||`, `x*`; `.` is the way to say all groups), and for `POST /api/olap/dashboards/xml`, which refuses the same (400). A project restore does not check it. Until then the role was a field of the session's user object, set by whichever tab ran last and read by the worker threads when they ran: two tabs with different groups showed each other's figures in some widgets.
- **Access-control filtering**: before any query is built, `ManagedDimension.getDynamicDimension(user, ...)` resolves a per-user, per-group-restricted view of the dimension — `getRestrictedDimension()` walks the dimension's `DimensionAccess` rows for the current user's groups and layers an overlay tree (driven by `ElementAccess`/`DynamicElement`) on top of the raw dimension. Every later query walks this access-filtered `DynamicDimension`, never the server's raw one — so restriction is structural, not a post-query filter. A rule without a working condition (no rows, all switched off or without a value; an import or an old rule can have none) allows nothing (`DimensionAccess.getTree`, since 2026-12-20), unlike a dynamic element, which then has all elements; only deleting the rule lifts the restriction. A View filtered by a dimension without visible elements is refused (`EmptyDimensionException`), one that shows it on an axis is empty.
- **Crossing into palojlib**: `LayoutDetail` builds/refreshes an `OlapUtil` (`colibriweb/.../olap/OlapUtil.java`) from the access-filtered dimensions, which resolves the target `ICube` and calls `cube.getCellsExporter(...)` — the actual palojlib boundary (`com.proclos.joc.ICube`/`ICellsExporter`). Cells stream back and are converted into `OlapDataRow`s.
- **Dashboard aggregation**: `DashboardEditor.calculateParallel()` fires one async task per chart (`DashboardView`) via `AsyncDashboardLoader`, each independently building its own `ChartDetail`/`OlapUtil` — but all charts on the same dashboard share one `DynamicElementCache` so dynamic-element/tree computation isn't repeated per chart. Futures join into a map before rendering. **Common filters are copied per chart, never shared**: `AsyncDashboardLoader.prepareDetail` gives each chart's dimension the common filter's `DynamicForrest` trees (read-only, shared) but its own selection handler with *copies* of the selected `ElementWrapper`s (`ElementWrapper(ElementWrapper)`), because the calculation preprocesses the selection in place (`DynamicDimension.preprocessSelectionForQuery`: expanded/calculation selection, the wrappers' `paloElementId`/`substitueCalc`). Sharing the handler or just the wrappers made the parallel chart calculations race: one chart at random queried an incomplete selection and showed zeros (reproduced reliably by reselecting a forced-expansion all-elements dynamic filter element; fixed 2026-10-02). The per-chart re-expansion this costs was measured as negligible. A changed common filter recalculates every chart except a master whose rows are that filter's dimension (`recalcDashboard(DynamicDimension, ElementWrapper)`; the selection handler's callback passes its dimension). The dimension used to be looked up by the element's id, which is unique only within a dimension: a real element such as a date dimension's root "Alle Jahre" matched another filter, and a master on that other dimension kept its old rows (fixed 2026-11-05). A dashboard may have several masters (SELECTION tables, the left column, in the widgets' order); a master's selection reaches only the widgets below it (2026-11-09): `AsyncDashboardLoader` gets per master the row dimensions of the masters below it (`DashboardEditor.ignoredSelections`) and links those common filters without their selection element (`copyWithoutSelectionFilter`: the first other selected element, else the view's own selection), and `recalcDashboard` skips a master above the one whose selection changed. On load `getDetailMap` calculates the masters top down, each after the preselection of those above (`loadingSelections` holds back the per-preselection recalculation), then the other widgets once. Two masters on one dimension would share the `[Master Selection]` element; `chartEditDone` warns.
- **Elements a load deleted while a View is open**: a View or dashboard keeps the elements it was loaded with (its `DynamicDimension`s and their dynamic trees); a query maps them by name onto the cube's current dimension (`OlapUtil.getElementArray`). One the dimension no longer has is left out, and a row or column of one has no cells (`getValueMatrix`). Until 2026-11-27 it stayed as null and `hasIncompleteDimensionSelection` skipped the whole query: a dashboard polled all day, open over night, showed empty widgets every minute after the nightly run's dimension loads (`DeletedElementQueryTest`). A polling page also loads the dashboard again when a dimension of its views' cubes changed since it was loaded (`DashboardEditor.rememberDimensionState` / `getDimensionChangedSinceLoad`, from `IDimension.getLastModified()`; legacy Palo tells no time and keeps the old behaviour), so new elements come in as well; the common filters come back as remembered settings, a table's row selection is lost.
- **Rendering**: `LazyOlapViewModel` (`colibriweb/.../olap/LazyOlapViewModel.java`) is the OLAP analog of `ResultController` (§3.1) — it `extends LazyDataModel<OlapDataRow>`, and its `load()` pulls from the already-computed data, paginating/sorting for the bound `p:dataTable`/pivot grid. Dashboard charts bind a `ChartDetail`'s data directly to a PrimeFaces chart component instead. Table widths: the view editor sizes the table by its columns' configured pixels (`getTableWidth()`, scrolling when wider); dashboard tables pass `fitWidth` to `viewTable.xhtml` and fill their widget, the configured widths becoming proportions (`columnWidth`/`tableWidthStyle`, the configured widths are the minimum, a narrower widget scrolls horizontally), except next to a PDF viewer, whose layout takes the table's own width. Columns can be resized only in a searchable table outside report mode (`resizableColumns`: a dashboard widget's Searchable; the View editor's table and a dashboard in edit mode always are). Resizing a column: the view editor's table grows or shrinks with it (`resizeMode="expand"`, the column's pixels stored by `LayoutEditor.onColumnResize`); a fitted table keeps its width (`resizeMode="fit"`, the dragged column's neighbour gives or takes the difference), and the `colResize` request carries every column's shown width (`colibriColumnWidths` in `component.js`, the `onstart` of the ajax), which `LayoutEditor.applyShownColumnWidths` stores scaled to the previous sum: the re-render's proportions are the dropped ones and the minimum width stays. Until 2026-11-21 fitted tables also expanded and stored only the dragged column's pixels, so the re-render stretched every column again and they jumped after each drop.
- **Dynamic elements in a query (synthetic pivot)**: `OlapUtil.queryData` reads a dynamic element's children and builds its values in Java (`calculateSynteticPivot`: an `AggregateCell` per dynamic element, then per combination of dynamic elements of different dimensions; the value on first read by `CellAggregator` with the element's operation). Cost scales with the cells read: a large dashboard reads 1.57M cells in its largest widget and the pivot makes 4.2M, all on one thread. Since 2026-11-09 (that widget 41 s → about 12 s, the page 45 s → 16 s; results unchanged over all 819 Views of the dev database): an `AggregateCell` makes its path once (a `PathKey`: an immutable `List<Integer>` over an `int[]` with its hash computed once, keeping the `List` contract so it meets `ArrayList` keys in the same maps; no caller may change a path list it gets), the pivot looks up before it creates a cell, the non-zero row and column combinations come from one pass over the cells (`getPresentGridPaths`), the row layout finds a row's elements by id instead of going through the whole selection per row (`GridGenerator.getWrappers`), and etlcore's `Cell.getValue` returns a `Double` as it is instead of a text round trip. Since 2026-11-10 (`PathKey` now in etlcore's `palojlib.main`, so the fluxolap exporter's cells carry one too): the non-zero combinations are collected by `PresentPaths` (per position a dense index of the ids, a combination packed into one `long` in an open-addressing set, nothing allocated per cell; a `PathKey` set where a position has more ids than its bits hold), the row layout looks the ids of a row's next dimension up in a tree of the present paths (`GridGenerator.PresentTree`) instead of searching the sorted paths per row, and the matrix looks each grid cell up by an `int[]` path as a `PathKey`. a View of 12.2M cells and 3.3M rows: `getData` 44 s → 31 s, all 819 dev Views unchanged. What remains for such a View is proportional to its rows: the pass over the cells for zero suppression (8 s for 12M cells, memory-bound), and layout, matrix and formatting of rows no reader gets (the API returns 10,000).
- **Row limit of the layout (2026-11-10)**: `OlapUtil.MAXROWS` counts data rows (the column header rows come on top); the layout stops there, finishing the block of rows it was at, and trims to the limit (`isRowsOmmitted()`, separate from `isDataOmmitted()`, which also counts columns over `MAXCOLUMNS`). Where it is set: the KJUB View (`ViewDetail.getRowLimit()`: its own maxRows, else 10,000; no limit with a sum row, whose total is over every row) and a dashboard widget that is only a table (`ChartDetail.getRowLimit()`: table, selection table, PDF list; a widget with a chart or KPI cards on its data, or with a sum row, gets every row) whenever nothing is sorted; the OLAP API (`OlapQueryService`) to the asked maxRows + 1 when the View has no sort column (the extra row keeps `truncated` right). Not: dashboard charts and KPI cards, the ETL (`ViewProcessor`), the client API. A selection table passes the names of its selected rows, nothing for no selection, so the cut changes nothing there; rows after the limit can be reached by a search or a sort. Dashboards say nothing about it, no tooltip and no message (`ChartDetail.isRowsLimited()` false, 2026-11-10). A View cut at its limit (`LayoutDetail.rowsLimited`) calculates every row first for a sort or a search (`refreshData`), the Excel export (`getOlapDataWithSum`) and switching the sum row on (`LayoutEditor.toggleRowSum`): `calculateAllRows`, which keeps the search and the nodes opened while searching. The tooltip of the table's refresh icon says "only the first N rows are calculated" (`viewTable.xhtml`; a hint next to the search broke the header line); the info message of the calculation only shows when the calculation runs in an ajax request, not on the first load (the table renders after the growl). Effect on dev: a large dashboard 15.3 s → 6.6 s, its largest widget 7.3 s → 3.5 s; all 819 Views through the API 784 s → 667 s, the two slowest Views 132 s → 65 s and 91 s → 48 s; results unchanged. The grid query (`getData`, not `queryCells`, which the client API uses for any element) leaves out the aggregates of invisible dynamic elements on rows or columns (`dropHiddenAggregates`): the layout skips such an element, so its cells and every combination with it are never shown; its children are read as before. Not when the query has a time comparison element: its prognosis reads the cells of the whole selection, hidden history elements included.
- **What a View's result rests on (2026-12-20)**: `OlapDataUtil` sorts and filters first and applies the View's row limit (`maxRows`) after that, then gives the rows their ids by position (the page finds a clicked row by its id) and blanks repeated labels for the order shown. The sorting finds the blocks of outer dimensions by dimension (`getDimensionElementInfos()[i]`), never by grid column (`getElementInfo(i)`): an attribute of several columns shifts the columns. The cell cache of `OlapUtil` counts as valid only after a complete read: its keys are cleared before a read and set after it, so a cancelled or failed read is never shown as the next result, and a cell set reused for a smaller selection is filtered to the selected elements before zero suppression. A dynamic element that holds every base element is read as the total element only if all weights of the dimension are 1 and its leaves are base elements (`DynamicDimension.countsBasesOnce`). A dynamic element that opens by itself shows an element of several parents below each of them (`DynamicDimension.addOpened`), as when it is opened by hand. The drill-through of a ranking or one of its classes reads the members' records (`DrillthroughUtil.resolveArteficial`).
- **External OLAP servers** (2026-11-16, plan `resource/doc-internal/plans/olap-connector-spi.md` step 10): a KJUB connection is any ETL connection of the project whose type is OLAP: `Olap` (the installation's engine) or a registration of `OLAPDriverConnection` (`Palo`, `OlapXmla`, `Lucanet`; `Connection.isOlap()`, `isExternalOlap()`, `olapTypes()` for queries; the external types are read from the registry by class). An external one is set up in the project's ETL part (its generated form has the server fields); the KJUB connection editor keeps its type and server settings and only sets its name and database (`catalogOption()`, Lucanet: `virtualDB`); since 2026-11-16 it edits the stored XML of any connection in place, so options set in the ETL part stay (a reference to another project's connection, `external="true"`, is still written anew). Managed dimensions: a connection set up in the ETL part has none until its KJUB project page is opened; a View, dashboard or the client API asks `Connection.managedDimension(name)`, which stores the missing ones first (`olap/ManagedDimensionSync`, a transaction of its own; before, a View opened first crashed on a dimension without id). The OLAP API's dimension list does the same when it is filtered by connection (`connectionId` or `connection`, since 2026-12-17; before, a new connection's dimensions were listed only after a View or KJUB had opened it); a database it can't read leaves the list as stored, with a warning in the log. XMLA element names are unique names; KJUB shows their captions (`IElement.getCaption()` through `ElementLabel`, `joc-architecture.md` §2). Its connection component is not kept on the entity but in `olap/ExternalOlapConnections`: one per connection id and XML (a changed configuration gets a new one), shared by all users and pages. Pages hold it through `olap/ExternalOlapLease`, an OmniFaces `@ViewScoped` bean taken in `Connection.getEtlOlapConnection()` during a JSF request: OmniFaces destroys it when the page is left (unload beacon), when the view is evicted and at session end, and its `@PreDestroy` returns the leases (the modules stay JSF `@ViewScoped`). `olap/ExternalOlapSweeper` closes, every minute, the connections no page holds that have been idle for `colibri.olap.external.idle-close` seconds (default 120) or whose configuration was replaced, and all of them at shutdown. REST and ETL use it without a lease, for the length of their call. Writes depend on the driver's capabilities (planning only on fluxolap, `joc-architecture.md` §2.1). Backup and restore through the OLAP API stay with `Olap`. Checked with a Palo server: one open for a project page, a View, its reload and leaving it; the close after the idle time. `AbstractOLAPConnection.getDatabases` no longer closes the component (it used to: harmless for the shared engine, a lost session for a server).
- **Dynamic elements as virtual elements (2026-11-10, switch `colibri.olap.virtual-elements`, on by default; `false` keeps every query on the Java pivot)**: with the switch on, a cube that reads virtual elements (`ICube.supports(JocCapability.VIRTUAL_ELEMENTS)`, fluxolap; `joc-flux-embedded-architecture.md` §3; elsewhere, e.g. on Palo, every query stays on the Java pivot) and a query whose every dynamic element sums (operation SUM or LEAVES, no time comparison element), `OlapUtil.queryData` sends each `SyntheticDescriptor` as an etlcore `VirtualElement` (its element id and name, its child weights as they are, so nested dynamic elements stay flattened by `addChildInfo` exactly as the pivot sees them; since 2026-11-10 a leaf below a consolidated child of a consolidating tree gets the product of the weights along its path and a leaf reached twice counts twice, `collectLeaves`, as in any consolidation) in the export context (`toVirtualElements`), and the read returns their values and every combination with other dimensions directly; `calculateSynteticPivot` does not run. The children of these elements are no longer read: per dimension the read gets only `directElements`, the real elements of the calculation selection and the children of the dynamic elements whose aggregate is dropped (`dropHiddenAggregates`). A query that mixes them (phase 2): the summing elements go to the read, the others (AVG, STD, MIN, MAX, SCRIPT) stay with `calculateSynteticPivot`, which then runs on the cells the read returns, their children added to the read (`descriptorChildren`); the pivot applies the operations in `ElementOperation` order, SUM first, so summing in the read first keeps that order. Known limitation (2026-11-10): a SCRIPT element therefore runs on values already summed over the other dimensions' SUM elements, e.g. a ratio under a difference element (Actual − Budget) is Δnumerator / Δdenominator, not the difference of the ratios; a script cannot run per child of another dimension's element. Checked on View 19551 (`avg(profit)` = Gross_Profit / Units under `Plandifferenz` and `Steigerung`). Until 2026-11-10 the script took the base cells of such an element without its child weights (`getScriptBaseCells`), so a −1 counted as +1. The whole query stays on the Java pivot with a time comparison element, when no element sums, or when a dimension would be left with nothing to read (an empty area means all elements). Today's checks run on the full element list first, so a query whose dynamic element has a child missing from the cube is skipped as before. The cell cache keys hold the virtual elements by their definition, and cells from a read with virtual elements are not reused for one without, nor the other way round. One visible difference: zero suppression no longer sees the (never shown) cells of the children of dynamic elements, so a row or column whose shown values are all 0 (a dynamic element whose children cancel) is suppressed now, where the pivot showed a row of zeros (comparison: the plan's §10). Plan, phases and the comparison: `resource/doc-internal/plans/olap-virtual-elements.md`.
- **Opening and closing in sections** (`olap/SectionExpansion`, since 2026-11-22; `LayoutDetail.checkAction`, `checkRows`): an opened element's children carry the sections they are shown in (`ElementWrapper.getBlockPath`): a section is the list of paths of the dimensions in front on the same axis, an empty set means everywhere, and the first dimension of an axis ignores sections (`OlapUtil`'s grid generator). Opening in a section rebuilds the selection without index bookkeeping (the children right after the element, present ones keep their wrapper and move with what is below them); a child shown everywhere stays so. Closing in one section an element shown everywhere keeps it in the other sections the grid shows its parent in. **After the axes change** (`swapAxes`, the dimension dialog and drag and drop, `AbstractViewEditor.applyDimensionConfig`), `LayoutDetail.resetMovedSections` carries each dimension's sections over to its new dimensions in front by name (`SectionExpansion.moveSections`): reordered dimensions reorder the paths, one gone from in front drops its path, one new in front leaves nothing to go on (shown everywhere). Which dimensions a dimension's sections were made with is kept while it is a filter. Before, the sections stayed as they were and matched nothing after a move, so opened children vanished.
- **A View's rows hold elements and cells, their texts are built on demand**: `OlapUtil.getData()` gives each `OlapDataRow` its `ElementInfo`s and `CellContent`s; the display texts (`getData()`) come from `OlapDataRow.initFromInfo()` (since 2026-03), in the table's layout: blanks for repeated coordinates (placeholders), a multi-column attribute spread over several cells. The KJUB table, Excel and the REST reads call it. The ETL extract `CubeView` (`etlcomponents/extract/ViewProcessor.prepare`) does not use those texts: it builds its lines from the elements and cells, one column per row dimension (per attribute column for a multi-column attribute), the values formatted, every coordinate repeated, then one column per data column named after its column elements joined by `:`. From 2026-03 to 2026-11-30 it read `getData()` without `initFromInfo` and every CubeView extract with data failed with a NullPointerException (`ViewProcessorTest`).
- **Search in a view table** is a post-processing step, `OlapDataUtil.filter()`: it keeps the loaded rows (the expanded selection) whose row-dimension label contains every search word. Opening or closing an element recalculates the view (`LayoutDetail.checkAction` → `calculateOlapData`), which makes a new `OlapDataUtil`; `LazyOlapViewModel.toggle()` carries the search over to it, and the elements opened while searching (`OlapDataUtil.OpenedNode`: row dimension, the outer row dimensions' elements of the row, the element's path), whose descendants pass the filter whatever the text — as the dimension editor's tree does (`LazyOlapTreeModel.onRowSelect`). Closing an element drops it and the opened ones below it; new search text starts with none. Before 2026-10-16 every toggle cleared the search. A recalculation from outside the table (a dashboard's common filter changed) also makes a new `OlapDataUtil`: `LazyOlapViewModel.count()`/`load()` put the search still in the box on it (`carrySearchOver`); before, the new rows weren't searched until the text changed.

- **Time limit and cancel of reads** (`olap/OlapReadRegistry`, plan `resource/doc-internal/plans/olap-read-timeout.md`): every read of a user request runs under a `ReadControl` (etlcore, on `CellExportContext.setReadControl`, through `OlapUtil.setReadControl`), registered with user, HTTP session, source (view, dashboard, portal, OLAP API, client API), project, view or dashboard widget, cube and start time. The deadline is set when the read is registered, so every area read of the request (time comparisons) shares it. Limits: `colibri.olap.read.timeout` (120 s) for `LayoutDetail.calculateOlapData` (KJUB views, dashboard widgets, the portal; a `ChartDetail` of a user with a portal role counts as portal), `colibri.olap.api.read.timeout` (240 s) for the REST APIs through `olap/ApiReads`; ETL reads (`ViewProcessor`, `CubeExtract`, the migrator) pass none. fluxolap stops the read in the engine (`joc-flux-embedded-architecture.md` §3); legacy Palo ignores the control, only `OlapUtil` checks it before each read. `OlapUtil` fills a map sized once for the export's cells where the exporter knows their number (`CellsUtil.lookupFor`, `ICellsExporter.getCellCountHint`; a map of 17.7 million entries grown from empty rehashed again and again), and checks the control every 65,536 cells it takes from the export, before the synthetic pivot and before a time comparison's prognosis (since 2026-11-17: a cancel after the engine's scan, half of a 17.7-million-cell read, was answered "cancelled" while the read ran on). A stopped read throws `OlapReadCancelledException` (`timedOut()` tells the limit from a cancel); `OlapUtil.getData()` rethrows it (it swallows everything else), `LayoutDetail` logs it (one WARN line), keeps it in the registry's stopped list and shows `OlapReadRegistry.userMessage` in place of the data (`readStoppedMessage`: a `p:staticMessage` in `viewTable.xhtml`, and for non-table widgets in `analyticsChartTree.xhtml`; a Faces message as well where there is a request). **One read per view, session and tab**: a read of the same session and key (source, view id and, since 2026-11-12, the browser tab's client window id, `OlapReadRegistry.currentWindowId()`) still running is cancelled first (a reload, a second click); the same dashboard open in two tabs no longer cancels its own reads. Session and window id are taken on the request thread (`FacesContext`) and handed to the dashboard's worker threads (`AsyncDashboardLoader`); `ColibriListener.sessionDestroyed` cancels the session's reads. **REST**: `ApiReads` also cancels a read whose client has closed the connection (Vert.x `response.closed()`, checked once a second; a close handler would replace Quarkus' own). **OLAP explorer**: under the engine panel the running reads with a **cancel** per row (admin permission; a confirmation, during which the 5 s poll pauses, §3.2) and the reads stopped in the last hour (at most 50), for both connectors.
- **Default selection and filter element**: a dimension without (resolvable) saved elements gets `DynamicDimension.addRootElements`: all root elements, with the total root first. `TotalRoot` finds it: the only root, or among several the first that consolidates every leaf with weight 1 (a dimension may have hundreds of roots next to its total); without one the database's order stays. The order matters because `ElementSelectionHandler.getSelectedFilterElement()` is the first selected element unless one is marked active. A dimension is "unused" (`isPassiveAsFilter`) only if it has a single root and that is the only selected element, so a multi-root dimension always shows under FILTER. Saved Views are never rewritten. A filter dimension that ends up without any element (empty or missing dimension, an access rule that leaves nothing) makes `OlapUtil.refresh` throw `EmptyDimensionException`, which `LayoutDetail` shows as a message naming the dimension.

```mermaid
sequenceDiagram
  participant User
  participant Editor as ViewEditor/DashboardEditor
  participant LayoutDetail as LayoutDetail/ChartDetail
  participant Access as ManagedDimension (DimensionAccess overlay)
  participant Palo as palojlib ICube/ICellsExporter
  participant UI as LazyOlapViewModel (PrimeFaces)

  User->>Editor: open View/Dashboard
  Editor->>LayoutDetail: getViewDetail() / new ChartDetail()
  LayoutDetail->>Access: ManagedDimension.getDynamicDimension(user, ...)
  Access->>Access: getRestrictedDimension() filters by DimensionAccess/ElementAccess/DynamicElement
  Access-->>LayoutDetail: access-filtered DynamicDimension
  LayoutDetail->>LayoutDetail: calculateOlapData() -> new/refresh OlapUtil
  LayoutDetail->>Palo: cube.getCellsExporter(elems, CellExportContext)
  Palo-->>LayoutDetail: ICell stream -> OlapDataRow list
  LayoutDetail-->>Editor: getOlapData()
  Editor->>UI: getDataModel() / LazyOlapViewModel
  UI->>LayoutDetail: load() -> dataProvider.getOlapData()
  UI-->>User: rendered grid/chart
```

**System page** (ETL → Admin → System, `ETL/admin/elements/info.xhtml`, styles in `css/default/admin.css`): one reading of `system/SystemStatus`, taken when the page opens and on Refresh (`ETLAdminEditor.refreshStatus`), in four cards: server (version, git build, start and uptime, Java, CPUs), memory (Java heap from Micrometer's `jvm.memory.*` gauges, the same as `/q/metrics`, falling back to `Runtime`; the process's resident memory from `/proc/self/status`, Linux only), ETL (running and queued executions, the CPU pool's busy threads) and OLAP (connector, databases loaded of all, a link to the explorer; since 2026-12-12 the embedded driver's licence from `JocDriver.details()` merged with `ConnectionManager.embeddedRefusal()` (`SystemStatus.licence()`: state, holder, last day, lease end, note), and the driver folder's jars not loaded, `JocDriverManager.rejectedDrivers()`; `joc-flux-embedded-architecture.md` §1.2); then the actions (stopping all jobs and the two reboots behind a confirmation), the log level and mail switch, links, and the active users grouped per user with their sessions in a row expansion. `GET /api/etl/status/details` gives the same reading as `system` (since 2026-12-09), the active users without
their session ids as `activeUsers`, and the start-up migrations as `migrations` (applied, pending, listed but not in this
build: `TaskController.migrationState`). The page does not refresh by itself.

**OLAP explorer** (`ETL/admin/elements/olapEditor.xhtml`, backed by `OLAPManager`): a tree of the global OLAP connection's databases -> Dimensions/Cubes with a detail pane. Databases are **listed without being loaded** (for the embedded fluxolap engine a load reads the whole database file); a database node builds its children, and so loads the database, only when it is expanded. Technically the node is a `DefaultTreeNode` that implements PrimeFaces' `LazyTreeNode` -- essential, because before every render the tree walks the *whole* model (`UITree.buildRowKeys`, `getChildCount`) and skips exactly the nodes that report `isLoaded() == false`; `getChildCount()` itself must not load while nodes are being added to the tree (a thread-local switch) and unloaded databases count as childless during a filter request. Per loaded database node: **Unload** (evicts it; for fluxolap also from engine memory, saved first if it has unsaved changes) and, for any database node, a **read-only / read-write** toggle that works without loading it (reports when the backend, legacy Palo, ignores it). Dimension/cube counts are shown only for a loaded database; "Expand all" only expands what is already loaded. A loaded database lists its cubes (as the tree filters them, `OLAPManager.isShown`) with their filled cells and **last modified** time; a cube shows that time too (`OLAPManager.lastModified`, from `ICube.getLastModified()`, the source of the dashboards' data state; not shown where unknown: legacy Palo, a cube not written since the engine keeps times, a backup restored from an engine without them). **Monitoring** (fluxolap only): `olap/OlapEngineMonitor` reads `IConnection.getEngineStatistics()` (`olap/OlapEngineStatistics`) every 5 s from startup and keeps 10 minutes; a reading costs about 2 ms with 29 million cells loaded. With nothing selected the detail panel shows the engine (`olapMonitor.xhtml`: version, uptime, data directory; process memory split into Java heap, JVM non-heap and native (the rest: the engine plus thread stacks and GC data, an estimate; each reading takes the JVM's `MemoryMXBean` figures with the engine's, `OlapEngineMonitor.JvmMemory`), and the cells as part of native, with trend lines; colibri's reads, writes and structure calls per second from the last two readings; the loaded databases by memory, the others on request, a row selecting the database in the tree), a database adds its memory, elements and cells and its cubes' memory, hot/cold cells and locks, a cube its memory, hot/cold cells and locks. Only the `liveStats` block refreshes, by a `p:poll` every 5 s, not the header with its actions. New actions: **engine** (back to the engine view), **load** (a database not loaded, without expanding it), **compact** (a cube's hot tier into the cold one, `ICube.compact`, with confirmation).


**Composite attributes.** A `ManagedAttribute` (per `ManagedDimension`) stores an ordered list of pieces as XML (`<content><item label=… dateInputFormat=… dateOutputFormat=…>attribute name</item>…</content>`; an empty item is the element's own name), plus `multiColumn` and `delimiter`. `AttributePiece` is one piece in memory, `SyntheticAttribute` the evaluated attribute a View selects: with `multiColumn` one column per piece (`evaluateList`), otherwise one label, the pieces' values joined by the delimiter (`evaluate`; a piece without a value for the element is left out, and with no attribute value at all the label is the element's name). A piece with a date format shows its date in the output format, and a table sorted by that column sorts by the date, not by the shown text (`evaluateSortList`, used by `OlapDataUtil`'s row sort). A piece whose date format is no `SimpleDateFormat` pattern shows its value as it is; `SyntheticAttribute.invalidDateFormats` names such patterns, the attribute panel shows them and refuses the save (the REST API rejects them with 400). `toXml()` (exports, backups) builds the content with `buildAttributeXml()` and leaves the entity alone; `calculateAttributeXml()` also stores it, for the attribute editor's save — before 2026-10-16 every export stored a reformatted XML on the managed entity, so a backup read in a transaction wrote attributes back (a `SyncJob` to itself failed on that). The pieces are attributes only: literal text pieces, which no panel could enter, were removed in 2026-10. `ManagedAttribute.dropTextPieces` converts the old notation, called by the system migration `M30` for what is stored and by `fromXml` for older exports; a text piece that served as separator becomes the delimiter where the attribute had none.

**Tags** (package `tags`). Projects, ETL components, Views, dashboards, dynamic elements and composite attributes are `ITaggable`: they carry tags as one text, the words separated by ", " (`Tags.parse`/`format`), not as references. For components (ETL components and Views), dashboards, dynamic elements and composite attributes the text lives in the existing column `label`, which was a free label before (what stood there stays on the object as a word that is not in the tag list, like a deleted tag); `Project` has a column `tags`. Dynamic elements and composite attributes carry one tag at most (`ITaggable.isSingleTag`): the input shows its field only while there is no tag. The global list of offered words is the entity `Tag` (`TagService`: `offered`, `create`, `delete`, `usage`, `removeEverywhere`; changes need the manage permission of the current scope). Deleting a `Tag` only stops the word from being offered; there is no rename. UI: `tagsInput.xhtml` with a `TagSelection` that every `EntityController` provides (`getTagSelection()`, `taggable()` is the instance or an editor's working copy, `tagsChanged()` marks an editor unsaved) sits in the settings panels; changing an object's tags needs the manage permission of the scope, in ETL and KJUB (`editable` in the templates, checked again in `TagSelection`), and a manager is also offered "(new tag)"; `tagAdmin.xhtml` (`TagAdmin`) at the end of the administration page lists the tags with usage counts and the words still on objects but no longer offered; the lists render a `@UIDisplay(type = "tags", searchable = true)` column as chips (`tableItem.xhtml`), a click searches (`tagSearch` in `component.js`); `tagCloud.xhtml` on the KJUB home page links to a list with `?search=`, which `component.js` puts into the list's search field. In XML a View, a dashboard and a composite attribute keep the attribute `label` for the tags (older exports import as tags), a dynamic element has an attribute `tags`; the ETL XML of projects and ETL components does not carry tags (it is validated against the ETL schemas); a project file (backup, `Project.toXml`) carries them outside it since 2026-10-21: attribute `tags` on every component element (empty for none) and `tags` and `active` on the project element, which `Project.fromXml` takes off before the ETL part is read and applies only when present, so older files leave the target's tags and flag alone (except that an import reactivates the project, `ITransferable.provide`); imported tags go onto the tag list (`Tags.register`). Since 2026-10-23 each job element carries its schedule (`schedule`, `scheduleLabel`, `manual`, `service`, taken by a job new to the target only, §3.11), and the project element also carries the project's contacts, `contactPerson` and `contactOnError` (empty for none), taken the same way (since 2026-11-28 also the child `<guide>`, the guide for AI models, §3.17); before, a restore set both to the restoring user (`SyncUtil.importProject` still does that first, for files without them). REST (`/api/olap`): `tags` (list) on projects, Views, dashboards, dynamic elements and attributes; the former `label` of Views, dashboards, dynamic elements and attributes is gone. REST (`/api/etl`): `tags` (text) on projects (`PUT /projects/{project}`) and ETL components (`PATCH …/{scope}/{name}`); a word not on the list is checked and put on it, a listed one is written as listed (`EtlRestSupport.registerTags` → `Tags.register`, the same rules as `TagService.create` without the JSF-side `Security`, the caller already holds `etladmin`).

### 3.6 Dynamic elements

A **dynamic element** (`DynamicElement`, §2.3) is a computed/virtual node layered on top of a dimension's real OLAP elements — it's never written back to the OLAP server; `DynamicElement.getTree()` resolves it into an in-memory `ITreeManager` node at query time (the access-control step of §3.5 builds on the same mechanism). It's either dimension-global (visible wherever that dimension is used) or scoped to a single `View` (`view` FK set → `isLocal()` true).

In the View dimension editor (`dimensionEdit.xhtml`, `ElementSelector`) the forest's dynamic elements head the Available tree as closed placeholders (`LazyOlapTreeModel.getDatasource`, `setLeaf(true)`), selectable as one element only. Their content is shown on request (since 2026-11-06): the tree's context menu item "Show Content" (template parameter `inspectable`, only there) makes `ElementSelector.inspectDynamicElement()` build a second `LazyOlapTreeModel` on the element's `ITreeManager` from the forest, with the tree's display attribute, shown read-only (`selectable=false`) in an overlay over the Selected table (`f:subview inspectTree`, CSS `.inspectOverlay`); the move icons between the two (`iconColumn`) are hidden meanwhile (`.inspectHidden`). `refresh()` drops it, since the element may have changed. The Selected table is the selector's own list (`sampleDimensionElements`), applied to the View's `SelectionHandler` only by Sync or Save and close (`applyDimensionEditor`); `refresh()` copies the View's selection over it (opening the editor), `refreshKeepingSelection()` keeps it (since 2026-11-09, used by the callbacks of dynamic element and attribute saves and deletes in the area Manage: `dynamicElementChanged` replaces a saved element's entries and puts a new one first, `dynamicElementDeleted` removes it). The Available count (`LazyOlapTreeModel.count()`) includes the forest's dynamic elements.

`type` (`DynamicType`) selects the calculation strategy:

| Type | Purpose |
|---|---|
| `FILTER` ("Filter Compilation") | Rule rows (`ElementAccess`) evaluated against the dimension's real elements by etlcomponents' dimension filter (`DimensionMeta.getTree`): each rule has a `Logic` of accept (add), deny (remove) or restrict ("keep only" in the UI) and a `block` (null = 0); the rules of a block apply in `sortOrder` (lists ordered `sortOrder, id`; an import sets it from the file's order, and migration M38 filled it on 2026-11-05: imports had left it empty, so the database's order applied and a deny could run before the accept it was meant to cut), the results of the blocks are united (`DimensionMeta.getTree` hands the filter one `conditions` element per block). The result is consolidated under one new dynamic root. Dimension access rules use the same rule rows. The rule table (`filterPanel.xhtml`, `FilterBuilder`) shows a header row per block once there are two; `FilterBuilder` numbers the blocks along the list and handles the drag of a rule itself (the table is model-backed, so PrimeFaces does not reorder it). |
| `EXPLICIT` ("Element Selection") | A hand-picked list of elements (`elementFilters`, each with its own weight) combined into one synthetic element — the only type that allows `operation = SCRIPT` for a fully custom combination script. |
| `TIME` ("Timespan") | A rolling date range computed off a calendar-edit `script` against a TIME-classified dimension (e.g. "last 12 months") — built via `OlapTimeUtil`/`CalendarEdit`, not `elementFilters`. Two stored formats: `<timespan>` (start, end, offset) and the legacy `<calendar>` (the option classes before 2026-03), read into the same start/end selectors; a part that cannot be read (missing side, unknown type, unreadable date or value; a script that is no valid XML at all, `CalendarEdit.fromScript`) is today, with a warning naming the element and the part: in the log when a View calculates (once a day), shown when the element is opened in the dynamic element editor (`DynamicAccessUI`; `CalendarEdit.getWarnings`; until 2026-11-30 a side without type failed the whole View). The calculator makes each side full first, then puts start and end in order (`CalendarCalculator`); full days on the start with an end of today mean complete days, the span ends yesterday (`completeDaysOnly`; the presets "last 7/30 days" use it). Which elements a span takes, the editor's year range and the dimension's first and last day come from the dimension's calendar (`ManagedDimension.getCalendar()`, a `CalendarModel` from the Calendar configuration its load stored: the same rules the `Calendar` extract generated the elements with; each day of the span named with `nameOf`, the dimension's range from the `iso` attribute or else from `dateOf` over all base elements; plan `resource/doc-internal/plans/calendar-core.md`). The generated name (`CalendarCalculator.getName`: direction from side and sign, "current Year" for a full 0, the shift of today in brackets) replaces the element's name in the editor only while the name is empty or still the generated one (`CalendarEdit.followingName`; until 2026-11-30 every editor refresh replaced it). |
| `TIMECOMPARE` ("Time Comparison") | Consolidates existing root elements under a new `ELEMENT_DYNAMIC_TIME_COMPARISON` root; `script` can additionally flag "prognosis" (forecast) handling: mode `PROGNOSIS`, see the forecast below the table. |
| `COMPOSITION` ("Composition") | Same selection/weighting mechanics as `EXPLICIT`, used to combine arbitrary elements (often across branches) into one virtual node rather than to pick a result set. |
| `ALL_THE_REST` ("'All the Rest'") | Same mechanics again, but semantically the complement — everything *not* covered by the dimension's other explicit/composition elements. |
| `RANKING` ("Ranking") | Elements ranked by a value of the cube: ABC classes, top N, top share, a condition. The configuration is XML in `script` (`olap/RankingDefinition`); the members come per calculation from the data, see **Ranking elements** below the table. |

**Forecast** (`TIMECOMPARE` in mode `PROGNOSIS`; `TimeCompareElement`, `PrognosisCell`, `PickupForecast`, since 2026-10-29; the plan is `resource/doc-internal/plans/olap-forecast.md`). The element names a reference dimension whose elements carry an end date attribute (e.g. events) and is built by `DynamicElement` as a parent with `.actual` (from the dimension's first date to *end date − offset*, built per reference element) and `.prognosis` (all leaves). `OlapUtil.queryTimeCompareData` queries once per selected reference element; `calculateDaysOffset` picks the target (smallest, or with `refSelMode` MAX largest, non-negative number of days from today, or the fixed `today`, to the end date; the offset is that + 1). `doPrognosis` builds a `PrognosisCell` per cell of the target and adds as history the cells of the other selected reference elements **whose end date lies before today** (`finishedReferences`; one still selling would pull the forecast down), keyed by element id (several can end on one day). `PrognosisCell` gives the target's total so far (with a fixed today only the days before it, each cell's day from the time dimension's calendar, `dateOf`; a name that is no day of it counts) to `PickupForecast`: multiplicative pickup (× median of final/actual, elements with actual 0 left out) or additive (+ median of final − actual), chosen by leave-one-out on the comparison elements (each forecast from the others, smaller mean absolute percentage error wins); range = the single elements' estimates (min–max, from ten on 10–90 %); fewer than two comparison elements = no forecast. The bounds `upper`/`lower` (% of the largest/smallest final) apply to value and range. The cell's markup is `prognosis` (gold) with method, total so far, range, count, error and the other method's value as title (`CellMarkup` title → `ICellMarkup.getTitle()` → the `title` of the cell span in `viewTable.xhtml`), or `prognosis-none` (grey, the total so far) with the reason. The former ARIMA part (Workday `timeseries-forecast`, attributes `arimap`/`arimad`/`arimaq`, ignored when read) and the ordering of the daily series by element id are gone. Only the target gets a forecast; the other elements show their total so far in the same column (one forecast at a time, by decision).

**Ranking elements** (`RANKING`, since 2026-11-25; plan `resource/doc-internal/plans/olap-abc-analysis.md`). The only type whose members depend on the data and on the View's context, so its tree can't be built once per session:

- **Definition and calculated tree** (`olap/RankingTrees`): the session's forest keeps the *definition*, the root (its script the configuration, `RankingDefinition.isRanking` tells it from other roots, `DynamicForrest.isRanking`) with the ABC classes or the rest element as empty dynamic children, so that layout entries resolve. Each query builds a *calculated* tree from the ranking's result, with the root's, classes' and rest's ids of the definition (cell keys and cache keys stay stable), the members being the dimension's elements with their subtrees, of type `DIMENSION_DYNAMIC_CONSOLIDATES` and every non-member SUM, so root, classes and rest are virtual elements on fluxolap and descriptors of the Java pivot elsewhere (empty classes are kept: a filter on one reads nothing).
- **Per forest, not shared**: `DynamicForrest.setCalculated` puts the calculated tree in front of the definition in that forest instance only (`getTreeManagerInternal` looks there first, `getDefinitionTree` skips it); a copy of a forest (`DynamicForrest(DynamicForrest)`, the dashboard widgets with a common filter, whose map of trees is shared) takes a snapshot, so parallel widgets never see each other's results.
- **Resolution** (`olap/RankingResolver`, called by `OlapUtil.queryData` before every read, so under the read control; `setRankings(false)` for its own read): per ranking element a dimension's selection uses (an entry's first path name or the filter element's), the candidates (leaves or children of the base, an element or dynamic element of the access-restricted dimension; all leaves without a base; no strings, no dynamic elements), the context per other dimension (the element the configuration names, else the View's filter element, else `TotalRoot`), one read of candidates × context through an `OlapUtil` of its own (so dynamic context elements are virtual elements or the pivot, as in any query), `RankingCalculator.rank` (the semantics, in Java, the same on every backend), `RankingTrees.calculated` and `DynamicDimension.applyCalculatedTree`. Filters first and one after the other, so an axis ranking takes a filter that is itself a ranking as calculated; then the rows' and columns' rankings, one dimension per virtual thread when several have one (not etlcore's CPU pool, where the dashboard widgets run; `DynamicForrest.calculated` is a `ConcurrentHashMap`). Results are shared server-wide (`RankingResolver.SHARED`, 64 entries) by database, cube, its `getLastModified`, configuration, context and SHA-256 digests of the candidates and of dynamic context elements; a result being calculated is waited for, so a dashboard's widgets with a common filter on a class make one read; without a last change (legacy Palo) it reads each time. Each ranking logs its phases (DEBUG, INFO above one second). Measured on 75,000 candidates: about 0.5 s per ranking, one more pass over the cube's cells (plan §11). A ranking with a time comparison element in its dimension is refused (decided 2026-11-25), as are configurations whose `problem()` is not null; the message reaches the View as a calculation failure.
- **The selection follows** (`DynamicDimension.applyCalculatedTree`): entries of the ranking point to the calculated elements; an element whose children the selection showed shows its current members, in ranking order, with the sections of the children before; classes and rest only as far as the selection had them (they are defined, not data); a member no longer below its parent is dropped. The expanded selection (what the table shows, with the elements opened there by `LayoutDetail.checkAction`) is reconciled the same way, a root that opens by itself (FORCED, invisible) opening to its levels; rebuilding it instead closed a class opened in the table again.
- **Layouts**: `DynamicDimension.layoutTree` answers a ranking's root, classes and rest from the *definition*, so a layout compression (`LayoutOpenings.compress`, editor save and conversion run) keeps an opened class's members as entries (version 1) and the next calculation reconciles them; `initFromConfig` resolves a class or the rest inside the ranking's definition (`getRankingElement`), the conversion run's check by `resolvesLayoutName`. A class named like an element of the dimension gets the ranking's name in brackets (`RankingTrees.groupName`).
- **Elsewhere**: the panel's form is `editors/olap/RankingBuilder` (`dynamicPanel/rankingPanel.xhtml`, no sorting and no Full Compute; the preview shows the definition), the REST API (`DynamicElementResource`) refuses filter rows and a configuration with a problem and sets SUM, `DynamicElementReferences` lists rankings naming an element as base or value element, `DynamicElementRename.renameInRankings` rewrites them. A Composition or 'All the Rest' cannot name a Ranking (`DynamicElementCalculator.namedRanking`: the panel warns and doesn't apply, the REST API answers 400, the calculator leaves one from an import out with a warning): they are built once per cache, where a Ranking's tree has no members. The calculated tree adds all members' subtrees first and then the links in one commit: `TreeManager.addSubtree` commits what is pending, so interleaved links made each commit copy the class's children (75,000 members: 14 s, now 0.17 s); `DynamicElementCalculator.calculateCompositeElement` had the same interleaving and builds the same way now; `DynamicForrest.addSyntheticElement` (Element Selection) copies the picked elements with all their descendants in one batch (`TreeManager.addElements`, attribute values read in one go from 1,000 elements on) and then links the picked ones (since 2026-11-26; `ElementSelectionCopyTest` checks it gives the tree the copy per picked element gave). An empty dynamic element below a dynamic element (an empty class) adds nothing in the pivot's `addChildInfo`/`collectLeaves`; before, it was taken for a leaf, not found in the cube and the query skipped as incomplete.

`COMPOSITION`/`ALL_THE_REST` are the two "non-basic" types (`isBasic() == false`) — advanced composition on top of the same selection machinery the basic types use directly.

Common config options, shared across all types (inherited from `DimensionMeta`/`DynamicElement`):

- `operation` (`ElementOperation`: `SUM` (default), `AVG`, `STD`, `MIN`, `MAX`, `SCRIPT`, `LEAVES`) — the aggregation applied across the element's children; `SCRIPT` is only selectable for `EXPLICIT`.
- `expansion` (`ElementExpansion`: `FLEXIBLE`/`FORCED`/`RESTRICTED`) — whether the element can be expanded/collapsed in the tree UI, forced open, or restricted.
- `levelOpen` — how many tree levels render expanded by default.
- `orderProperty`/`orderMode` — child sort field and direction.
- `visible` — show/hide toggle independent of access control.
- `calcConsolidates` — whether intermediate consolidation nodes also get tagged with their own dynamic type (affects how they render/calculate downstream).
- `elementFilters` (`List<ElementAccess>`) — the explicit child/weight list, used by `EXPLICIT`/`COMPOSITION`/`ALL_THE_REST`.
- `script` — free-form, interpreted per `type` (filter expression, calendar-edit XML, or combination script). The combination script (`EXPLICIT` with `SCRIPT`) is a formula, parsed and calculated by `olap/Formula` (since 2026-12-19; before, a sandboxed Groovy script): arithmetic, comparisons, `a ? b : c` and the functions `abs`, `min`, `max`, `round`, everything a double; the class comment has the grammar. It can only calculate: it reaches no Java class. `DynamicElement.formulaProblem` (syntax, names not among the selected elements) refuses it in the panel and in the API (400; an update only when it touches script, operation, type or filters); a project import takes it as it is, and one that can't be calculated gives 0 with a warning in the log. In it each child is a variable named like the child (spaces as `_`) holding its value (`CellAggregator.evalScript`); the dynamic element panel edits it in a CodeMirror field in place of the description, only for that combination (`dynamicPanel.xhtml`, `descriptionArea`; lost in the panel rewrite of 2026-02-25, back since 2026-11-10; a further description is a comment in the script).
- `view` — set to scope the element to one `View` instead of the whole dimension.

**Cached per session, invalidated globally**: see §3.7 (`DynamicElementChanges`). The cache's scope is the KJUB session (`OlapSession`), a dashboard editor with a portal group, and one request of the OLAP API (`OlapQueryService`). **Built when first asked for** (since 2026-11-25, plan `resource/doc-internal/plans/dynamic-element-performance.md`): loading a dimension makes every global element's future, a `LazyTreeFuture` that starts its build only on `get`/`join`; `DynamicForrest` starts a tree's source when the tree is asked for (`getDefinitionTree`), `getAll`/`getForrest` start them all (the dimension editor and the panel ask for everything), `getBuilt` lists what is built without starting more (`DynamicDimension.getElementById`), `getTreeNameById` finds a tree by the element's id without building (a version-1 layout's `dynId`, the conversion run). A Composition or 'All the Rest' builds only the elements it names. Before, every element was built when its dimension was loaded: every OLAP API read built all global elements of its dimensions, used or not (150 dev Views: 2,226 builds and 99.6 s CPU, now 207 and 6.8 s).

**Stale layout references are logged**: when a view is opened and a selected element no longer resolves, `DynamicDimension.initFromConfig` logs one warning per dimension, naming the view and the skipped elements. `ViewLoader` does the same for a layout dimension that's no longer in the cube. Before, both were dropped silently. For access-restricted dimensions this is logged at debug level only, since elements outside the user's restriction legitimately don't resolve.

**Deleting one: references are checked** (`olap/DynamicElementReferences`, since 2026-09-24). Nothing else prevents dangling uses: a layout that selects a deleted element just stops showing it, because the loader skips unresolvable elements, and a composite / all-the-rest element silently loses that part. (Stale `dynId`s, left by imports and restores that recreated the elements under new ids, are rewritten by name since 2026-11-22, and layout version 2 has no `dynId`s: see "In a stored layout" below.) Two kinds of reference are found:

- **Layouts** (views and dashboard charts, `Component.xml`) with `<e dynId="id">` (version 1), or with the element's tree name as last path segment under a same-named `<dimension>` in the same connection. The loader resolves by name first.

**Renaming one rewrites its layouts** (`olap.DynamicElementRename`, since 2026-11-22, called after the JSF and the REST save): the tree name is the only reference in layout version 2. A global element's rename rewrites every layout of its connection, a view-local one's its view's: every path segment equal to the old tree name (compared in NFC) in the element's dimension (entries, expansion names, open paths) and in the sections of all dimensions (outer paths may run through it). Names are unique per dimension and scope already (`NamingRules.dynamicElementName`, case-insensitive); stage had no duplicates on 2026-11-22.
- **Composite / all-the-rest elements** of the dimension whose filter rows name it by tree name (`value`) or id (`attribute`).

The JSF delete (`DynamicElementList.preRemove`) still deletes, but shows a warning naming what lost the element (a blocking confirm would need new UI). The REST API refuses with 409 unless forced. The layout query prefilters with a text `LIKE` before XPath: XPath alone over all stored layouts took ~8.6 s on the dev database, with the prefilter it takes ~1 s.

**In a stored layout** (since 2026-10-23, `olap.LayoutSlimming`): the children of a top-level dynamic element that
opens by itself are not stored, since the runtime generates them (`DynamicDimension.getExpandedSelection`). For storage
"opens by itself" means open levels, invisible or `expansion = FORCED`, not `RESTRICTED` (the runtime opens
that too, but its stored children stay). The layout save leaves them out (`LayoutDetail.saveXMLDimension`,
`DynamicDimension.getSelfOpeningRoots`), with their expansions; migration M34 slimmed the existing layouts the same
way (on dev's data: 128 of 888 layouts, 1.84 million entries, 227 MB to 61 MB; about 5 minutes, one transaction per
view). Real selections next to them stay.

**Repair in the present format** (since 2026-11-22, `olap.LayoutRepair`; plan
`resource/doc-internal/plans/view-layout-storage.md`, phase 1). Each rule keeps what `DynamicDimension.initFromConfig`
reads:

- **`dynId`**: an id that is not one of the dynamic elements the view can use (its own and the dimension's global ones)
  is replaced by the id of the one element of the entry's tree name, or dropped when none or several match (the name
  then decides, as it already did: the loader tries the name first).
- **`<expansion>`**: the loader keys expansions by element name, keeps the last of a name and matches it exactly
  against the last path segment of an entry. Only that last one is stored, and only when it holds paths; the rest
  (empty, earlier duplicates, case-mismatched, orphaned) is dropped.
- **`active`**: one entry per dimension, the last one marked (the loader keeps the last).

The editor's save (`LayoutDetail.saveXMLDimension`) and the REST codec write by the same rules. Migration M41 repairs
every stored layout (`olap.StoredLayoutRepair`, committed per view); a project import (`SyncUtil.importProject`) runs
it over the project's layouts after the flush, when the recreated dynamic elements have their ids. Sort keys are
not converted: the old forms (`col.<ids>`, `row.<dim>.<n>`) need the OLAP dimensions.

**Layout version 2** (since 2026-11-22, `<view layout="2">`; plan `resource/doc-internal/plans/view-layout-storage.md`
§5.2) stores what the user expanded instead of a snapshot of the grid:

- `<e open="children">path</e>` stands for the element followed by its current children (`olap.LayoutOpenings`,
  `DynamicDimension.layoutTree`: as `LayoutDetail.expandElement` inserts them, up to `maxChildNodes`, none for a
  RESTRICTED dynamic element). Their block path is stored once, in `<expansions><open path="…">`. A child is an entry
  of its own only if it is itself open or the active entry; the loader takes that entry in its place.
- No `dynId`: the tree name with its prefix is the reference (see renames above).
- **Version 1 stays readable** everywhere (loader, REST codec, reference search, `project-merge.py`): an older
  installation's project file imports as it always did. Converting needs the OLAP dimension (is a run of children
  all of the element's current children?), which neither a start-up migration nor an import has.
- **Conversion** (`olap.LayoutConversion`): an entry whose name no longer resolves but whose `dynId` does gets the
  current tree name, the `dynId`s go, each dimension is compressed. The compression keeps a dimension as it is unless
  the result loads to exactly the same entries (path, block path, active entry), so a conversion changes nothing a
  View shows. It happens when the editor saves (`LayoutDetail.saveXMLDimension` writes version 1 as before, then
  compresses) and in the conversion run (`olap.LayoutConversionRun`, `POST /api/olap/views/layouts/conversion`, in the
  background, one transaction per layout; dimensions loaded without user or portal group). A layout with a dimension
  that can't be loaded (no OLAP database, no such dimension) stays as it is and is listed.
- **Sections after an empty `<paths/>`** were dropped by the loader until 2026-11-22 (`initFromConfig` added each
  list to a `HashSet` before filling it, so every later list equalled the empty one while still empty). Fixed: those
  rows show again (6 Views on dev, 12 layouts on another installation). `LayoutOpenings` writes an empty section last, so a build from before the fix reads the others too.
- **Entries never shown are removed by the conversion** (`LayoutConversion.dropNeverShown`, 2026-11-22): in the
  second and further dimension of the rows or columns, an entry whose sections all have another length than the
  number of dimensions in front (counting those of the cube, as the loader does), and the opening of an open entry
  whose children have only such sections. Leftovers of rearranged dimensions from before sections were carried over
  (about 25 layouts and 4,700 entries per installation); the run logs them per layout. Removing them changes
  nothing a View shows (checked on dev).
- **Selections that no longer resolve** are skipped by the loader and logged once per view, dimension and day; the
  conversion run lists them, `DELETE /api/olap/views/{id}/layout/unresolved` removes them from one view (`GET` on the path lists them without removing, since 2026-12-15; the MCP's `repair_view` with `dry_run`). Nothing
  removes them by itself: an element may come back with the next load. The same call also removes **dimensions the
  View's cube no longer has** (since 2026-12-03; the loader skips them too, `Dims.inCube`): before, such a dimension
  made the cleanup refuse (409), as it can't be loaded; the strict layout check (`PUT`, `preview_view`, `save_view`)
  refuses such a layout, so this is how one is repaired.

### 3.7 OLAP REST API (`/api/olap`)

A JSON REST API for the OLAP scope, separate from the ETL API (`/api/etl`, §3.11) by design: its own package `com.proclos.colibriweb.rest.olap` (DTOs in `.dto`), one JAX-RS class per resource. The plan and design rationale are in `resource/doc-internal/plans/olap-rest-api.md`.

| Resource class | Path | Operations |
|---|---|---|
| `OlapStatusResource` | `/api/olap/status` | caller, roles + OLAP-scope write permissions (auth check), version and build (`rest/ApiStatus`, shared by the three APIs since 2026-11-20) |
| `ProjectResource` | `/projects[/{id}]`, `/{id}/access` | list / get / create / update (description, active, viewer groups: admin permission since 2026-11-12; `version` or `If-Match` against a lost update since 2026-12-24, as the ETL API's project `PUT` and optionally `set_project_info`); no delete; access, see below |
| `ConnectionResource` | `/connections[/{id}]`, `/{id}/cubes`, `/{id}/cubes/{cube}/description`, `/{id}/guides` | `description` and `guides` (since 2026-12-24): `CubeReads`, below; list (filters `projectId`, `project` by name, `name`) / get / create (OLAP connections only); detail lists `ManagedDimension`s; `POST /{id}/clone` (since 2026-12-15): the connection editor's clone (per dimension access rules, global dynamic elements, synthetic attributes), optionally on another `database`, then the dimensions it lacks are left out; `cubes` (since 2026-12-03): the database's cubes (no system cubes, or one with `cube`) with their dimensions in coordinate order, the names a View's layout uses |
| `ConnectionResource`, `DatabaseResource` | `/connections/{id}/backup`, `/databases/{name}/backup` | backup (`GET`, zip) and restore (`PUT`), both with the admin permission (the backup since 2026-12-19: it holds the whole database, whatever access rules limit for the caller), of a connection's database or of a database of the shared OLAP connection (`SyncUtil`), moved here from the ETL API for `SyncJob`. A backup of `/databases/{name}` that was not loaded unloads it again afterwards (a restore leaves it loaded) |
| `DatabaseResource` (`OlapDatabases`) | `GET /databases`, `POST /databases/{name}/load`, `POST /databases/{name}/unload`, `POST /databases/unload` | the shared connection's databases (admin permission): the list (loaded, memory, cells, dimensions from the engine's statistics; unsaved changes and, with them, the last write; in the preload list; read-only) loads nothing; load and unload as the explorer's (unload saves first); the bulk unload takes `{"names": [...]}` or `{"keepPreloaded": true}` and answers unloaded, kept and refused. A database with unsaved changes written in the last 60 s (`IDatabase.getLastModified`, an ETL load running) is refused (409; bulk: listed), unless `force`; so is one the engine keeps loaded because calls on it are in flight (`DATABASE_IN_USE`, even with `force`). Legacy Palo and a fluxolap server (`flux-http`): list only (the server's statistics give its loaded databases), load and unload 501 |
| `DatabaseResource` (`OlapDatabases`), management (2026-11-11) | `POST /databases`, `GET /databases/{name}`, `GET /databases/{name}/cubes`, `DELETE /databases/{name}`, `POST /databases/{name}/rename`, `POST /databases/{name}/save`, `POST /databases/{name}/cubes/{cube}/compact`, `PUT /databases/{name}/settings`, `GET /databases/{name}/locks`, `DELETE /databases/{name}/locks/{cube}/{id}`, `DELETE /databases/{name}/cubes/{cube}`, `DELETE /databases/{name}/dimensions/{dimension}` | the OLAP explorer's database actions (admin permission): create (`{name}`, 201; 409 when it exists; no `#` names), one database (the list's figures, sharing as the explorer shows it, and `usedBy`: the projects' OLAP connections whose `<database>` names it), its cubes (2026-12-29; every type, with dimensions, cells, memory, locks and the cells written since the last compaction, from the engine's statistics; loads nothing: `loaded` false and none for a database not in memory), delete (only normal databases; 409 while connections name it, unless `force=true`; `OlapTransferService.deleted`), rename (`{newName}`; views, dashboards and connections don't follow; `OlapTransferService.renamed`), save (`save(true)`), compact (2026-12-28; `ICube.compact`, both fluxolap drivers, recognised by `ENGINE_STATISTICS`, as the explorer's button; else 501), settings (`{readOnly, privateDatabase}`, each optional; sharing only on an own normal database; 501 where the connection has no read-only), delete of one cube (2026-12-06; only a normal cube of a normal database, saved after; 409 while Views or dashboard Views of the projects' OLAP connections to the database show it, `OlapDatabases.viewsOf` by the View's `type` = cube and its connection's `<database>`, listed in the message, unless `force=true`; its dimensions stay) and of one dimension (only a normal one, 409 while a normal cube uses it: cubes first; attribute cubes go with it; KJUB's dynamic elements and access rules of the dimension stay), locks (2026-11-17, embedded engine only, else 501; `PlanService.locks`/`release`, see planning: `loaded` false and none for a database not in memory; a release answers the list after it, 404 for an unknown cube or lock) |
| `OlapReadsResource` | `GET /reads`, `DELETE /reads/{id}` | the OLAP reads running now and stopped in the last hour (`OlapReadRegistry`, §3.5), and the cancel of a running one (admin permission; 404 when it has ended) |
| `DimensionResource` | `/dimensions[/{id}]`, `/{id}/elements`, `POST /{id}/query`, `/{id}/search`, `POST /{id}/attribute-values`, `/{id}/dynamic-elements`, `/{id}/synthetic-attributes[/{attributeId}]` | `search` and `attribute-values` (since 2026-12-24): `CubeReads`, below; reads; `elements` and `query` show the dimension as the caller may see it (`ManagedDimension.visibleTo`, since 2026-12-19: the access rules of the caller's groups apply, as in KJUB and the client API); these two and `search` give each element's `id` (since 2026-12-28), always the OLAP database's (`DimensionQuery.databaseIds`: a restricted user's tree numbers its elements itself), as drill-through tables with ids store it, and none for an element only colibri has; `elements` browses the OLAP element tree (parent path, depth 1–3, at most 5,000 per level, one attribute's values: an OLAP attribute's, or since 2026-12-12 a synthetic attribute's as a View shows it, through `olap/CompositeAttributes`, a multi-column one also as `attributeValues` per column; the dimension is loaded first, `IDimension.load`; an embedded one also loads itself on its first read since 2026-12-12, `joc-flux-embedded-architecture.md` §6). `query` (since 2026-11-20, `DimensionQuery`) selects with a `filter` in the dimension extract's XML (`<condition>`s, `<conditions>` blocks or a whole `<dimension>`; through `DimensionFilterDefinition`/`DimensionFilter`, the extracts' and KJUB rules' code, with `ConfigConverter`'s conversion of the older notation; no `script` operator, no DTD) and writes the selection complete and streamed: `tree` (default; roots = selected elements without a selected parent, children and weights per link, an element with two selected parents under both), or `flat` (selected parents with weights, child count among the selected; `offset`/`limit`), with named attributes or `["*"]`, or only the `count`. 84k elements of a dimension with one attribute: 1.7 s, 10 MB. Writes (`manage`): a dimension's `friendlyName` and `description` (`PUT`); synthetic attributes: `POST` creates one (name new in the dimension and no OLAP attribute's, ignoring case, since a layout names its attribute and the OLAP one is found first), `PUT` changes an existing one's `pieces` (attribute, label, `dateInputFormat`/`dateOutputFormat`, checked as `SimpleDateFormat` patterns; each attribute one of the dimension's OLAP attributes, since 2026-12-12), `description`, `multiColumn`, `delimiter`, stored as the attribute panel stores them (content XML); `DELETE` (`admin`, as in KJUB) is refused with 409 while Views or dashboard charts show it (their layout's `attributeId`, `CompositeAttributes.references`), `force=true` deletes anyway (those show the element names then). Renaming stays in the UI. Create and delete since 2026-12-12 |
| `HelpResource` | `/help[/{page}]` | since 2026-12-24: the KJUB help as Markdown (`mcp/KjubHelp`, whose pages are loaded also without the MCP servers) |
| `CellFormatResource` | `/cell-formats[/{id}]` | list (optionally with built-ins) / get / create |
| `DynamicElementResource` | `/dynamic-elements[/{id}]`, `/{id}/filters[/{filterId}]` | full CRUD, filter rows (`ElementAccess`) nested; `DELETE` returns 409 while the element is still referenced (§3.6), unless `?force=true`; a TIME element keeps no filter rows (400 when given, an update drops leftover ones, as the calendar editor's save does): `DynamicElement.getTree` calculates a TIME element only without filter rows, with one it stays empty and `DynamicForrest` warns "not found in tree manager after composition" (stage's imported "Alle Jahre Renamed", deleted 2026-11-13) |
| `DimensionAccessResource` (since 2026-12-03) | `/dimension-access[/{id}]`, `/{id}/elements` | access rules (dimension restrictions, `DimensionAccess`): list (filters `dimensionId`, `connectionId`, `projectId`/`project`, `group`, `name`), get, create, update (with version; `filters` replaces the rows, the same `ElementAccess` rows and payload as a dynamic element's), delete, and the elements a rule lets its group see (`DimensionMeta.getTree`, as `ManagedDimension.getRestrictedDimension` applies it). As KJUB's project editor: `manage` to read and write, `admin` to delete; the group one of the caller's own unless `viewadmin` (`DimensionAccessUI.getUserGroupSelector`); a rule that selects no element, so also one without a working row, is refused (`DimensionAccessUI.persist` likewise: the group would see nothing). No MCP tool, by decision |
| `ViewResource` | `/views[/{id}]`, `/{id}/dynamic-elements`, `/{id}/access` | full CRUD incl. layout (created without one: the editor's default is stored, since 2026-11-16); each view carries `kind` (`view`, `dashboard`, `dashboardFilter`) and a dashboard view its `dashboardId`, and the list returns only normal Views unless `kind=dashboard` or `all` (since 2026-12-10; before, dashboard views came unmarked among them, so a script changing "all views of a project" could break dashboards); view-local dynamic elements nested; access, see below (not for a dashboard widget: 400, its dashboard's access applies). `PUT` with another `connectionId` of the project moves a View (`ViewMove`, since 2026-12-15): its own dynamic elements go to the new connection's dimensions of the same name, its layout is read there (dimensions the new cube lacks are left out and listed in the answer's `notes`, synthetic attribute ids found again by name); refused (400) when the layout shows a synthetic attribute or selects a global dynamic element the new connection lacks, and for a dashboard's views (they move with the dashboard's XML import) |
| `DashboardResource` | `/dashboards`, `/{id}/xml`, `/xml`, `/{id}`, `/{id}/copy`, `/{id}/views[/{viewId}]`, `/{id}/order`, `/{id}/views/{viewId}/widgets`, `/{id}/widgets[/{widgetId}]` | list; export and import in the dashboard list's XML format (the import creates the dashboard, or replaces the project's one of that name, with new ids for its Views and widgets); `DELETE` (admin permission, since 2026-11-03) with its chart views and their local dynamic elements, as the dashboard list's delete (`DashboardList.preRemove`, `DashboardEdits.remove`); `/{id}/access`, see below. **Structure, step by step** (since 2026-12-23, `rest/olap/DashboardEdits`, payloads `rest/olap/dto/DashboardPayloads`, plan `resource/doc-internal/plans/dashboard-mcp.md`): `POST /dashboards` (create permission; an OLAP connection of the project; name as `CreateDashboardEditor`, `NamingRules.dashboardName`; with its filter View), `GET`/`PATCH /{id}` (settings; viewer groups, group resolver, portal page, audience and the Views refused, 400: KJUB only), `POST /{id}/copy` (`Dashboard.copyOf`, access cleared unless `keepAccess`), `POST /{id}/views` (a copy of a View without its charts, or a cube and layout through `ViewResource.applyLayout`; one widget, a table unless given; `position`), `DELETE /{id}/views/{viewId}`, `PUT /{id}/order` (complete lists), `POST /{id}/views/{viewId}/widgets`, `DELETE /{id}/widgets/{widgetId}` (the last widget with its View). Widgets (`rest/olap/DashboardWidgets`, payload `OlapDashboardWidget`): `GET` lists every widget's properties (View by View, left to right; id, version, `viewId`); `PATCH /{id}/widgets/{widgetId}` changes the given ones (null/omitted unchanged, `""` clears a text), also chart type, `widgetType` (NORMAL/SELECTION/PDF), `selectionMode`, `preselect`, `aggregate`, the PDF attributes. The editor's rules apply (`rules/DashboardRules`, which the editor uses too; 400 otherwise): one table per View, SELECTION/PDF alone in its View as a table, the last SELECTION widget stays while other widgets exist, an empty View goes, Views renumbered `D<id>C<n>`. Every change takes the dashboard's version (`ApiSupport.requireVersion`, 409) and raises it (`DashboardEdits.touch`), also `PUT /views/{id}` on a dashboard's View. The editor refuses to save over such a change (`DashboardEditor.unchangedElsewhere`: the stored version against the one it opened; before 2026-12-23 it overwrote it silently, as its save copies its whole state onto the dashboard); an editor save gives every widget a new id (`ChartEditor.persist`, as ever), the Views keep theirs. Tests: `DashboardWidgetsTest`, `DashboardRulesTest` |
| `DataResource` | `/data/views/{id}`, `/data/query`, `/data/dashboards/{id}`, `/data/rank`, `/data/values`, `/data/cells`, `/data/cube-query` | `rank` and `values` (since 2026-12-24): `ElementRanking` and `CubeReads`, below; data reads: run a saved view (filter overrides, row limit), run an ad-hoc view layout (since 2026-12-23 with `viewId` also that view's own dynamic elements: `localDynamicElementsView` checks the view is on the query's connection and readable, the `ViewLoader` resolves them by the view id), compute a dashboard (since 2026-12-23, `DashboardData`, below), raw cell read; view results as grid or records with `count`/`truncated`. Both fill what the view only displays once (since 2026-12-16, `OlapQueryService.Result.filledColumnHeaders`/`filledRows`, which the KJUB MCP table uses too): a merged column header (`["", "Anzahl"]` right of `["Rechnung", "Brutto"]` becomes `["Rechnung", "Anzahl"]`) and the empty label of a repeated outer row member (same element as the row above); a record key is the row header or the column headers joined with ` / `, a key used twice gets ` (2)` (`DataResource.recordKeys`). Before, records of a layout with two column dimensions had one key ` / Anzahl` for every Anzahl column and kept only the last value; the client API fills them too since 2026-12-24. `cells` (since 2026-11-20 the cube query's read on an explicit area, `CubeQuery.cells`: every dimension given, rules on, streamed in the cube query's answer, no cell cap; before, in memory up to 100,000 cells with a `type` per cell). A connection of a deactivated project answers 409 on `query`, `cells` and `cube-query` as on a view read (before 2026-11-20 502 "OLAP server not reachable"). `cube-query` (since 2026-11-20, `CubeQuery`, `viewadmin`): a cube extract's query without a project (the whole extract, its `<query>` with `<dimensions>`, or `<dimension>` elements; plus `filters` per dimension), with the extract's defaults (`defaultMode` onlyBases, no rules, no empty cells, both cell types) and the same `CubeFilter`, so it reads the cells the extract reads (checked: 204,890 cells of a cube identical to an ad-hoc cube extract); cells streamed (path, value), `count`/`truncated` last, optional `limit`; filters and options checked (400) before the stream starts, the whole read inside `ApiReads`. Each read runs under `colibri.olap.api.read.timeout` (`ApiReads`, §3.5): a stopped read answers 503 with `OLAP read stopped after … s (limit colibri.olap.api.read.timeout=…s)` or `OLAP read cancelled by …` |

**Access** (`/{id}/access` of projects, views and dashboards, 2026-11-12; `rest/olap/OlapAccess`, payload `OlapAccess`): `GET` gives the viewer groups (names, sorted), for a dashboard also its group resolver (`groupResolver`, the `stakeholderFilter`, `""` for none) and the active groups it matches (`resolverGroups`, `PortalGroupResolver.matches`, the portal's rule). `PUT` replaces the given fields (`viewerGroups`: the whole list, `[]` clears; `groupResolver`: `""` removes it), omitted fields stay; `PATCH` takes `addGroups`/`removeGroups` (and `groupResolver`). Groups are active groups by exact name; every unknown or inactive name is reported in one 400 and nothing changes (the XML import instead leaves such groups out). A resolver `PortalGroupResolver.problem` refuses (invalid, or matching every group by accident) is a 400, as in the dashboard editor; `groupResolver` on a project or view is a 400. Permissions as the KJUB settings panels: `admin` for a project, `manage` (and access to the object) for a view or dashboard. Each change is logged (INFO, `OlapAccess`: object, user, groups before → after, resolver before → after). Tests: `temp/claude/olap-access-api/test.py` (dev, restores what it changes).

Mechanics worth knowing before changing it:

- **Auth, two layers.** Path policy `olap-rest-secured` admits the KJUB roles `viewer`, `viewmanager` and `viewadmin` on `/api/olap/*` (bearer only; not the guest role `reporter`; until 2026-12-03 the API's own role `olapadmin`, which also gave the raw reads). Every endpoint checks the caller itself, as the door admits plain viewers: `OlapApiChecksTest` fails for one that doesn't (open on purpose: `status`, the cell formats). `PathBasedTenantResolver` routes `/api/olap` to the `api` OIDC tenant like `/api/etl` (without that, the path would fall to the browser code-flow tenant). Per object, `OlapRestSupport` (request-scoped) resolves the `ColibriUser` via `UserSessionProvider.syncUser` and applies `AccessUtil.hasAccess` against the **`kjub`** scope. Writes additionally need the RolePermission that the JSF equivalent checks: `manage` to create and to update (the editors' save; until 2026-12-03 `edit`, which a plain viewer holds and which in KJUB only applies a change to the open View), `admin` to delete (or the scope's admin role, `viewadmin`). Tested as a viewer with a test user that has `olapadmin` for the path and `viewer` in KJUB.
- **View layout = the same XML the editor writes.** `ViewLayoutCodec` (pure, unit-tested) converts the JSON `layout` to/from the `<view>` XML in `Component.xml` that `LayoutDetail.saveAsXML()` writes and `ViewLoader`/`DynamicDimension.initFromConfig()` read.
    - **Covered:** path-encoded `<e>` elements, the tree name for dynamic elements (no `dynId`; `open` and `openSections` for open elements; output `<view layout="2">`), an `<expansion>` per selected element that has sections (the output passes `LayoutRepair`, see §3.6 "In a stored layout"), `<a name="format">` measure formats, and the JSON sort-key format from `LazyOlapViewModel.getSortKey()`. `Layout.rows`/`columns` summaries are refreshed on write.
    - **Verified** against every stored view in the dev database (784): parse → write reproduces 782 exactly, and the other two differ only in expansion sections the loader ignores or merges by name.
    - **Details that matter:** an element *inside* a dynamic element's tree keeps its full path, the first segment being the dynamic element's tree name; empty `format` values are kept; of several `active` elements per dimension the last one is written, as the loader keeps the last.
    - **Missing sections:** `ViewLoader` treats a missing `<filters>`/`<passive>`/`<columns>`/`<rows>` section as empty (the editor always writes all four, imported XML may not).
    - **Validation:** writes carrying a layout are validated against the OLAP cube (dimension membership, element existence), because the loader would otherwise silently drop anything unresolvable. OLAP unreachable → 502. A dashboard's FILTER view has no cube: its layout is validated against the connection's database.
    - **Dynamic elements by name** (`ViewLayouts.checkDynamicElementNames`; ids since 2026-11-19, names only since 2026-11-22): a selected dynamic element is its tree name (`*Units`, `·All products`), checked against the view's own dynamic elements and the dimension's global ones. The view-local prefix is U+0387, stored layouts also hold U+00B7 (its NFC form): both count. A view's write keeps a dynamic name nothing matches (the loader skips it, as in its own files); an ad-hoc query refuses it.
    - **What a view already selected may stay:** on an update, elements of the stored layout pass validation even when they no longer exist (an event that left the dimension), because the loader skips them too; a new unknown element is refused. Before 2026-11-19 both cases made a layout that was read unwritable.
- **Clearing a text field** (2026-12-08): an update leaves a field it gets as null unchanged; a blank text clears a
  text field (`OlapRestSupport.blankToNull`: a View's title, description and language, a dynamic element's description,
  script and orderProperty, as already a dimension's and attribute's description). Before, `""` was stored as is and no
  update could clear such a field.
- **Transactions:** every resource class is `@Transactional`, reads included. Outside a transaction the request has no open session, so lazy relations fail. That includes the caller's roles/permissions (`UserSessionProvider.apiUser` loads them for the request's copy of the user).
- **Projects and connections do touch ConfigManager.** A new project, and a project that gains a connection, is (re-)registered in etlcore's `ConfigManager` (same steps as `BaseEditor.addToBackend`), because an OLAP connection resolves its execution context through that entry. A created connection's XML matches `ConnectionEditor.createConnectionXML` (database name only; host/credentials come from the global OLAP connection), and it gets one `ManagedDimension` per database dimension, as in `ConnectionEditor.checkDimensions`.
- **Views and dynamic elements: no ConfigManager involvement** (View isn't an ETL component). View delete reuses `SyncUtil.preRemoveComponent` (removes local dynamic elements, chart settings, group links), like `ViewModule`'s list delete. A new `CellFormat` is also pushed into `ViewFormats`' in-memory list, as `CellFormatModule` does.
- **Dynamic-element caching across sessions** (formerly a known limit, fixed 2026-09-24): calculated trees are still cached per HTTP session (`OlapSession`'s `DynamicElementCache`), but every entry is checked against `olap/DynamicElementChanges`, an application-wide record of when each dimension's dynamic elements last changed. A JPA entity listener on `DynamicElement`/`ElementAccess` feeds it after commit, so REST, JSF and import changes all reach open sessions.
- Tests: `scripts/olap-api-test.py` against a running server (since 2026-11-20): read-only checks on objects it picks from the installation (errors, lists, list filters and paging, dimension query, data reads, a cube-query cell compared with `/data/cells`); `--write` adds a throwaway project with a connection and a view, removed at the end. The application tests run it with the Climate sample. Sums are compared without their last digits: the engine adds in no fixed order.
- **Reads without a View** (since 2026-12-24): `rest/olap/CubeReads` reads chosen cells, searches elements, reads attribute values, describes a cube (`CubeProfile`, `ViewUsage`) and finds the guides for its data, always as the caller sees the dimensions (`ClientOlapService`); the KJUB MCP tools (§3.17) call it too and only write text. The caller checks the connection or dimension first; the class itself doesn't.
- **One path for the OLAP API, the client API and the KJUB MCP server** (since 2026-12-24; before, each ran Views itself, with different checks, errors and headers). `rest/olap/ViewReads` runs a saved View (`view`), an unsaved layout (`layout`) and a dashboard (`dashboard`): it refuses what can't be run (a FILTER view, no layout, a deactivated project: 409), registers the read with the API time limit (`ApiReads`) and turns every failure into an `ApiException`. `rest/olap/OlapLookup` finds connections, Views, dashboards, cubes and dimensions by name or id, as the user may read them (`AccessUtil.hasAccess`): connections of a deactivated project are not listed (409 when named), an inactive View opens but is not listed, as in KJUB. The callers check access (the OLAP API by id and portal role, the others through `OlapLookup`) and format the result: JSON or text. A dashboard is one registered read: its limit and cancel reach every widget (`AsyncDashboardLoader.setReadControl`, `LayoutDetail.setReadControl`) and a stopped one is a 503; before, each widget had its own interactive limit and a cancel didn't reach them. `ApplicationReadPathsTest` compares the three on every View of a sample, as an administrator and as a viewer whose access rule leaves one continent, and their refusals. New reads of Views belong into these classes, not into a resource or tool. `rest/olap/ElementRanking` does the same for rankings (`POST /data/rank` and the MCP tool `rank_elements`; elements and values from `ClientOlapService`, so with the caller's access rules; a dimension in `select` that the cube doesn't have is refused), `rest/olap/ElementNames` for readable names.
- Errors are JSON `{status, error, problems}` (`rest/ApiError`), as in the ETL API: `OlapApiException` is a subclass of `rest/ApiException`, answered by the one `rest/ApiExceptionMapper` (since 2026-11-20; before, each API had its own mapper and OLAP had no `problems`). A query parameter the matched method does not declare (`@QueryParam`) is a 400 naming the ones it takes, in the ETL and OLAP APIs and those of `colibri.api.extension-paths` (`rest/UnknownQueryParameters`, a request filter, since 2026-12-17; before, `POST …/adhoc/data?lines=0` silently read the default 100 lines, the options of a data read being in the body); the client API stays lenient (external contract).
- **Lists: filters and paging** (since 2026-11-20). The lists of projects, connections, dimensions, views, dynamic elements and dashboards take exact filters (`name`; `projectId`/`project` by name; `connectionId`, `connection` by name on dimensions; `dimensionId`, `viewId` on dynamic elements), built by `ListFilter` (package-private: one equality condition per given parameter, ordered by lower-case name). They answer a `rest/Page` (since 2026-11-20; before plain arrays), cut in memory after the access filter (`Page.slice` after `support.readable`), so `total` counts only what the caller may see; `RemoteHandler` reads the connection lookup's page (both installations of a sync need this version). `rest/Page` is the one page class of the ETL and OLAP APIs (it replaced `EtlPayloads.Page`, OpenAPI schema `Page`) and holds the one offset/limit rule (default 100, at most 1,000).
- **Data reads (`DataResource`): the query language is the view definition.** A saved view or an ad-hoc layout of the same JSON shape runs through `olap/OlapQueryService`, which is the JSF editor's path without JSF: `ViewLoader` → `OlapUtil` → post-processor (`OlapDataUtil`: sort, row limit). Dynamic elements, synthetic attributes, zero suppression and formats therefore behave exactly as in the UI. Filter overrides reuse the view extract's syntax (`ViewProcessor.applyOverrides`: element name, `*[dd.MM.yyyy-dd.MM.yyyy]`, `*[a|b]`). An ad-hoc layout must place every cube dimension: a dimension absent from the view XML isn't loaded, and an unselected filter reads the dimension's *first* element (for Producer a single producer), so there's no safe default. `ViewLayouts` (cube lookup, validation, XML resolver) is shared with `ViewResource`; view-local dynamic elements are refused outside their view.
- **Data reads: auth** (since 2026-12-03). Without a `portalRole` a read runs as the caller: the View, or the connection's project, readable in KJUB (`canRead`), and the caller's dimension access rules applied by `ViewLoader`, exactly as KJUB shows it (as the KJUB MCP server's `run_view`). With a `portalRole` (group id or name) it must be one of the groups the `PortalGroups` provider offers the user; it's handed to `OlapQueryService.run`, which drives `ManagedDimension.getDynamicDimension`'s restrictions and demo randomization, exactly as in the portal, and such callers may only run views of, and query connections used by, dashboards that portal role sees (`PortalGroups`). Without a provider there are none. The KJUB admin role (`viewadmin`) may name any active portal group; it alone may use `/data/cells` (raw `ICube.getCellsExporter` read, no view semantics or restrictions) and `/data/cube-query`: a KJUB admin sees every object and can change every access rule, so raw reads give it nothing new. Before 2026-12-03 all of this was the API's role `olapadmin`, and without it a `portalRole` was required.
- **Data reads: limits** (since 2026-10-23). A layout submitted through the API (ad-hoc query, saving a view) may select
  at most `colibri.api.limits.selectedElements` elements over all axes (`rest/ApiLimits`, which holds the API data limits; before 2026-11-20 `colibri.olap.api.maxSelectedElements`) (default 100,000: an ad-hoc query with 138,000
  ran dev out of memory; hand-made selections reach about 50,000), checked before any OLAP work, else 400 naming the
  largest dimensions (`ViewLayouts.requireSelectionLimit`). A dashboard's FILTER view has no data of its own: running it
  answers 400 (before, the query failed with 502 "name is null"). A view read larger than `viewRows` is read in pages
  (`offset`, since 2026-12-17; `OlapQueryService.Settings.offset`): unsorted, the read stops after `offset + maxRows + 1` rows;
  the rows before the page are still computed, so a later page costs more. The KJUB MCP server's `run_view` takes the same `offset`.
- **Data reads are not `@Transactional`**, unlike the other resources: `ViewLoader` builds dimensions in parallel on the IO pool, and those threads lazy-load entity relations, which fails on a session bound to the request thread's transaction ("Enlisted connection used without active transaction"). Outside a transaction it works like the JSF editor, after `connection.initialize(2)` in the request thread has loaded the managed dimensions' relations (otherwise the loader threads initialize them concurrently: `ConcurrentModificationException`). Result rows build their display data lazily (`OlapDataRow.initFromInfo`, reset by the post-processor), and the post-processor fails on an empty result, so it's skipped then, as in `LayoutDetail`.

### 3.8 Dashboard widgets and page themes

The pages and components the dashboards share (`viewTable.xhtml`, `analyticsPanel.xhtml`, `analyticsChartTree.xhtml`,
the widget tags, `Chart`, `ElementLabel`, `AsyncDashboardLoader`) ask the core interface `extension.PageTheme` for what
a page theme may change: in pages as `#{pageTheme}` (`system/PageThemes`), elsewhere through `PageThemes`' static
methods. A private part (§2.6) may provide a theme with a page shell of its own; without one the default `NoPageTheme`
answers neutrally (fallback texts, no shell, no palette, markers kept). A theme maps icon names to its icons
(`colibri:icon name="info"`) and can give a shared template's fixed text its own wording:
`#{pageTheme.text('table.search', 'Search...')}` returns the theme's `text.table.search` on pages with its shell, else
the template's own text (so do `table.clearSearch` and `table.empty`, the message of a table without rows).

The widgets emit one markup contract, a design kit's (BEM classes, custom properties and data attributes under a class
prefix, ARIA): the prefix is `PageTheme.classPrefix()` (EL `#{pageTheme.classPrefix}`): a theme's kit's own prefix on
pages with its shell, else the neutral `cw-` that `css/widgets-default-skin.css` styles (`<prefix>kpi-card`,
`--<prefix>progress-value`; the side panel's close button is `data-dialog-close`, as its opener is `data-dialog-target`).
**Core's `colibri:`**
(`xmlns:colibri="http://proclos.com/colibri"`, `WEB-INF/colibri.taglib.xml`, tag files in `WEB-INF/tags/colibri/`,
registered in `web.xml`) holds the dashboard widgets' components: `icon`, `info`, `sidePanel`, `progress`, `kpiCard`,
`eventList`/`eventRow`, `ranking`/`rankingList`/`rankingItem`, with the EL helpers `system/WidgetSupport` (EL
`widgetSupport`). Dashboards are built in the KJUB designer; a theme's shell skins them (its own stylesheets), and Chart.js series
colours come from the theme (`Chart.palette()` → `PageThemes.currentChartPalette()`, only on pages with a theme's
shell; otherwise `Chart.DEFAULT_PALETTE`). A chart that plots a single column takes that column's colour, so a series looks the
same in all charts of a View; `chart.singleSeriesColour=first` makes it the palette's first colour instead (for a kit that draws its charts in one colour, whichever column they show). New dashboard widget types are generic
`ChartType`s rendered with `colibri:` widget tags in `analyticsChartTree.xhtml`, "one markup, two skins": the theme's CSS with its
shell (`#{pageTheme.shellActive}`), else the app's own `css/widgets-default-skin.css` (default theme, KJUB designer), where
`colibri:icon`/`colibri:info` fall back to PrimeIcons and a native `title` tooltip (with the shell, `colibri:info` is a button
that opens a `colibri:sidePanel`, a dialog at the right edge). **Data state**: `DashboardEditor.getDataState()` is the
oldest `ICube.getLastModified()` of the dashboard's widgets' cubes (fluxolap only; null if no cube tells a time);
with a theme's shell `analyticsPanel.xhtml` renders it into the filter row as the theme's status bar text
(`WidgetSupport.dataState`, the theme's text `dashboard.dataState`, a `MessageFormat` pattern; a live dashboard,
`DashboardEditor.isLiveData()`, takes `dashboard.dataState.live` if the theme has one: cubes loaded once a night hold
the data up to the midnight before the run, which a theme can say with a fixed "00:00", live ones are written all day), and a second time right
after the row (`analytics-data-state--below`); the theme shows the first on dashboards without common filters and the
second, below the filter bar, on those with filters. The KPI info panel repeats it as its note. The skin needs hooks on the shared
markup, not inline styles (e.g. the common filters' `analytics-common-filter-value`/`-input` classes in
`analytics.css`); where CSS can't move an element, the markup branches on `isShellActive()` (a widget description
renders in the widget header as the theme's hint line, else inside the card). First one: **`KPI`** (chartType 9,
`entity/olap/KpiCards`: one card per View value cell, rows = KPIs, columns = periods, `swapAxes` transposes;
`ChartViewSetting.kpiComparison` = column count 2 = value/comparison column pairs giving the trend in percent; the
cards per line are the setting's circular columns ("items per line", `ChartViewSetting.getKpiColumns()`), which only
for KPI may be 0 = all cards in one line (`Chart.getKpiColumns()` → inline `--kpi-columns`, read by both skins;
narrow screens keep two cards, then one); the widget's width setting sizes the card grid (0 = available width); values
in the View's number format; the widget description becomes the text of the info panel). `ChartEditor.isChartMode` means
Chart.js only, `isKpiMode` the cards; card labels drop the dynamic-element markers (`*`, `·`), and a label part every card shares is left out (`KpiCards.dropSharedParts`): the row label with one row, the column header with one card column (a pair is one), but never the measures (a dashboard may have one widget per measure, the periods as columns); with one of each, the part of the axis without the measures. It used to be only a root column header, so a View with one row named every card. The column count's meaning depends on the type group
(chart / KPI / event list; nothing for a table), so `Chart.setChartType` resets it across groups. Third: **`EVENT_LIST`**
(chartType 10, `Chart.getEventRows()`, `colibri:eventList`; not offered for new widgets since 2026-11-26, `ChartType.isSelectable()`, `ChartEditor.isTypeOffered`: unused so far, work to do first; a widget that has it keeps it): a row per View row with its attribute columns as meta line and
a **progress column** as a bar (the column count as a 1-based value column whose cells hold 0..100,
`Chart.getProgressCoordinate()`). Tables have no progress column (removed 2026-10-02: an event-list feature only). Fourth: **`RANKING`**
(chartType 11, `colibri:ranking`/`colibri:rankingItem`): a numbered list, one line per row with its name and attribute
line (the event list's, `Chart.labelledRows`), a bar for one value column (the column count picks it as for a chart, the first
with 0) and that value as the View formats it (`Chart.getRankingRows()`: `RankingRow`, bar length = share of the largest value,
none for empty and negative ones). HTML only since 2026-11-26: a line is one grid row (`analytics.css`), so a bar always sits
beside its name; the bars take the series colour a one-column bar chart would get (`Chart.getRankingColour()`, light fill
`getRankingFill()`, as custom properties), and a theme may draw them flat and as thin as its bar charts. Before, the bars
were a Chart.js chart beside the list, which a script kept aligned with it; the value axis and the
tooltip went with it, the value is now printed in the line. Widget rules: an inactive widget (`active="false"`) is not rendered, and a View whose widgets are all
inactive (`DashboardView.hasActiveCharts()`) neither, nor is it a sheet of the XLSX (`DashboardEditor.downloadXLSX`, since 2026-11-13: one sheet per View from A1, named by the title Analytics shows, `DashboardEditor.exportTitle`, made unique and Excel-safe by `ExcelDashboardHelper.sheetName`; the tables first, the first selected; "MetaData" last, ending with each table's applied filters; before, the sheet took the View's name, often a cube's technical name, a repeated name overwrote the earlier sheet, and the filters stood beside the table); `ChartViewSetting.minRows`
(`Chart.isBelowMinRows()`: the widget is not rendered below that many View rows); no data (`Chart.isNoData()`, since 2026-12-16: a Chart.js chart without a value other than 0 in its built config, `Chart.hasPlottedValue`, or an event list or ranking without rows; not tables, which have their `emptyMessage`, nor KPI): a placeholder `.analytics-no-data` at the widget's height in place of the plot, text `pageTheme.text('widget.noData', ...)`, not while a stopped read shows its message; the PDF viewer's placeholder text is `pdf.noneSelected`; the first two except for whoever has the settings menu
(`analyticsChartTree.xhtml`; the designer shows an inactive widget dimmed with "(inactive)", and the widget properties have the "Active"
checkbox); and `hideNegative` (KPI: `KpiCards` leaves out a card
with a value below zero). Since 2026-12-23: `ChartViewSetting.noDataTitle`/`noDataText` replace the placeholder's
theme text for one widget (a table's `emptyMessage` too: `viewTable.xhtml` params `emptyTitle`, `emptyText`), and a chart
with axes (`Chart.isNoDataOverlay()`: bars, lines) keeps its empty plot with the text laid over it
(`.analytics-no-data-overlay` in `.analytics-chart-plot-host`) instead of being replaced. Rows a widget draws
(`Chart.resolveAcceptedRows`, indexes into `Chart.rows()`: the View's rows, then those the View's own maxRows cut,
`OlapDataUtil.getCutRows()` via `LayoutDetail.getCutRows()`, levelled as the shown rows): the first Row Count rows at the
row level; with `orderSwitch` (a Row Count needed, `isOrderSwitchShown`) the reader's header switch
(`setBottomShown`, transient, session only; labels `Chart.getTopLabel/getBottomLabel` from theme texts
`widget.order.top`/`.bottom`, MessageFormat with the Row Count; the theme's segmented control, class prefix) shows the
bottom rows instead (`Chart.bottomRows`: all rows at the level, the cut ones too, ascending by the drawn column,
`lowestPositions` leaves out empty and 0, negative ones first) and `bottomTitle` and `bottomDescription` in place of the
title and the description (`getShownTitle`, `getShownDescription`). A chart that sums its rows (`Chart.sumsRows`: pie, ring, polar area with the rows as slices;
bars acc, lines acc with Swap Data) adds the rows not drawn as one "Rest" (`appendRest`, before compression; not
for the bottom rows, not when 0), labelled with the theme text `chart.rest` (default "Others", which compression uses too).
The rows these draw on (`Chart.rows()`: the View's rows, then its cut rows) are built again whenever the widget's data
lists change: a `Chart` lives as long as its widget (`ChartViewSetting.getChart`), and `ChartEditor.calcDone` only
clears the drawn configs. Until 2026-12-23 the list was kept from the first calculation, and `resolveAcceptedRows`'
indexes into the current rows read that calculation's values: after a click a chart showed the first selection's
numbers (for example those of the first row of a search) or nothing. Test: `ChartRowsTest`. A KPI card's info text is what describes its row and column: the descriptions of their dynamic
elements (`Chart.describe`). A dynamic time element's name may hold date placeholders (`{start}`, `{end:pattern}`,
`olap/ElementLabel`): `OlapTimeUtil` stores the name with the dates of the span it builds as the element attribute
`DimensionMetadataUtil.ATT_LABEL`, and `ElementWrapper`/`ElementInfo` show it where the name would stand; the name stays the
identity. `ElementLabel.of` is also where a theme with `label.dynamicMarker=hide` leaves out a dynamic element's marker
("*", "·") on its portal pages (table headers and rows, cards, chart labels, filters, XLSX); the dashboard's widgets are
calculated on worker threads, which have no page, so `AsyncDashboardLoader` takes the decision on the request thread and
hands it over (`PageThemes.withHiddenDynamicMarker`). An element is never looked up by such a label, except a series'
number pattern (`Chart.resolveMeasurePatternForLabel` tries the name with a marker, too). Charts format by measure: with
two axes each axis takes its own series' pattern, and each circle of a split circular chart its own measure's. In presentation mode `DashboardEditor` remembers the common filters per user, dashboard, portal group and dimension as
`UserSetting`s (`Dashboard-Filter-…`, the element's name), applies them when the filter view is loaded if the element is still
among the filter's values, and `forgetFilters()` (the filter row's reset link) drops them. A row selection becomes a synthetic element "[Master Selection]" in the filter view's dimension, the selected rows its children; a selected row that is a dynamic element (a view-local one) has its tree copied from the table's dimension at its first selection, and the synthetic element must then calculate its consolidation (`DIMENSION_DYNAMIC_CONSOLIDATES`). Until 2026-11-03 that type was set only when the tree was copied, so selecting such a row a second time gave zero in every chart view that has the dimension passive (they take the filter element as it is; views with it in rows or columns take its children). Also in presentation mode only, a SELECTION table's row selection leaves its dimension where the dashboard has it (`selectionRole`): a dimension that is not offered as a filter doesn't enter the filter row with the first click. A table selects one row when its widget is set to single selection or lists PDFs (`LayoutDetail.isSingleRowSelection`, `ChartDetail`), else several (Ctrl/Shift): `viewTable.xhtml` passes PrimeFaces the mode and binds `#{model[model.selectionProperty]}`, the row (`selectedRow`) or the list (`selectedRows`), since PrimeFaces decides by the binding's type; a list binding alone made every table multiple. In a dashboard's multiple-selection table a click adds or removes a row (`selectionRowMode` "add", `ChartDetail.isToggleRowSelection`; elsewhere "new", Ctrl adds), and the widget's maximum (`maxSelectedOlapRows`, 0 = none) holds: a row selected beyond it drops the earliest selected one (`ChartEditor.limitSelection`). Two shortcuts there (since 2026-11-05): Ctrl/Cmd-click selects only that row (a capture-phase click listener in `viewTable.xhtml`, before PrimeFaces' row click, calls the table's `p:remoteCommand` `selectOnly<scriptName>` with the row key → `ChartEditor.selectOnlyRow`), and while the selection differs from the widget's default (its preselected first rows, or none; `ChartEditor.isSelectionResettable`), the header's right slot shows "N selected ✕" (`resetSelection`: cleared, then `applyPreselectRows`). Both go through the selection callback like a click. **A selection table keeps its selection by element** (since 2026-11-03, `LayoutDetail.isSelectionTable`, true for `ChartDetail` with a SELECTION table): `LazyOlapViewModel` holds the selected elements (path, name, row dimension; `getSelectedElements`) besides PrimeFaces' visible rows, syncs them from `setSelectedRow(s)` (a row leaving PrimeFaces' selection leaves it, elements not shown stay) and, after every recalculation (`ChartEditor.calcDone` → `afterRecalculation`: expanding, collapsing, sorting, a filter change), shows the rows of the selected elements again instead of dropping the selection, as other tables still do. The dashboard filters by these elements (`DashboardEditor.rebuildSelectionSyntheticFilter`), so expanding or collapsing a row changes nothing in the other widgets, and a selected element a collapse hid still filters; its visible ancestor gets the row class `selection-below` (a light mark, `analytics.css`). Children are selectable like their parents; in a multiple selection the row just selected drops the selected elements above and below it (`dropRelatives`: a chart that adds up the selection would count the lower one twice), and the maximum counts hidden ones too. **After a filter change** (since 2026-12-15, #1134; not after a row selection) `DashboardEditor.recalcDashboard` calculates the selection widgets first, top down (`calculateSelectionsFirst`, `loadingSelections` holds back the selection callback's recalculation as on loading), then the others with their selections: `ChartEditor.reselectAfterFilterChange` drops the selected elements the new rows no longer contain (`LazyOlapViewModel.dropMissingSelectedElements`; one below a shown row that has no shown row below it, i.e. collapsed, stays), and with none left applies the widget's default selection (`defaultSelectionRows`, its first rows); a changed selection goes through the selection callback, and the selection widgets below it are calculated again too. Before, a selected element the filter took out of the list still filtered: no row selected, empty widgets. Only the toggle icon expands a row in a selection table, its click stopped before the row (`toggleScript`: before, the whole first cell toggled and the click also selected the row, which cleared the dashboard's selection); in every other table the whole cell still toggles. The widgets of one View (a building block, side by side) have one height when the leftmost has one (`ChartViewSetting.getEffectiveHeight()`, `isHeightInherited()`, `isBlockAligned()`; the stored heights stay): the row gets `analytics-chart-row-aligned`, its boxes stretch to the highest and charts and tables fill them (`css/default/analytics.css`); without a height on the leftmost widget the row is `analytics-chart-row-stretched`: own heights, boxes equally high, content at the top. Prototype, state and open points: `resource/doc-internal/plans/dashboard-block-height.md`. `ChartEditor.isChartMode` = Chart.js only (`Chart.isChartJs()`), `isTableMode` = none of
the card/list types.

### 3.9 Authentication and path policies

Login and roles come from Keycloak through `quarkus-oidc`; the application stores no passwords. What a deployment's
Keycloak has to provide: [`deployment.md` §5.1](deployment.md#51-keycloak). The built-in configuration names the
bundled Keycloak of the public setup (since 2026-12-09: `http://keycloak:8080/auth/realms/colibri`, client `colibri`,
the API tenant following the web login's realm and client; roles paths and the logout's `client_id` follow the
client ids); our own installations set their realms in their configuration files.

- **Two OIDC tenants.** The default tenant is a `web-app` tenant: browser requests without a session are redirected
  to Keycloak (code flow), and the session lives in cookies (tokens split across cookies, since together they exceed
  a browser's cookie size). The tenant `api` is a `service` tenant that only accepts bearer tokens.
  `security/PathBasedTenantResolver` sends `/api/etl`, `/api/olap` and a private part's API to `api`, and `/q/openapi` too when the
  request brings a bearer token (since 2026-12-09: API clients read the APIs' description with their token; a browser
  still gets the web login); everything else uses the default,
  except `/api/client`, where OIDC is disabled: it takes colibri's own access tokens (§3.12).
- **Ajax requests after the session has ended** are not redirected (an XHR cannot follow the redirect to Keycloak):
  with `java-script-auto-redirect=false` Quarkus answers them with status 499. `js/component.js` wraps PrimeFaces'
  `PrimeFaces.ajax.Request.send` and reloads the page on a 499 or 401 (or a login page in place of the partial
  response). The reload goes through the login and returns to the same page: Keycloak returns to `/index.xhtml`,
  which forwards to the page first requested (`restore-path-after-redirect=true`), as for a link opened without a session.
- **Roles** come from the access token (`roles.source=accesstoken`): realm roles plus the client roles of `cube`
  (both tenants) and `web-client` (default tenant). `identity.getRoles()` holds the union.
- **User sync** (`UserSessionProvider.syncUser`, at a web session's start; an API or MCP call stores nothing, see §2 **API caller**): roles and groups are replaced
  by what the token holds, so a token without any empties them; that is how a removal in Keycloak takes effect. Name and email
  change only when the token has the claim. A user left without a role in an enabled scope is sent to the plain page
  `/noaccess.html`, with a warning in the log.
- **Error page** (`error.xhtml`): the exception's message and stack trace only in dev and test (`LaunchMode`, `ErrorPage`). With
  the packaged image, it shows a short text and a link to the start page; PrimeFaces'
  exception handler has written the trace to the log at SEVERE.
- **Path policies** (`quarkus.http.auth.permission.*` in `application.properties`):

| Paths | Policy |
|---|---|
| `/api/etl/status` (GET) | public: the liveness answer (version and build: `version` = the Maven version, which Quarkus records in the build (`SystemStatus.applicationVersion()`, for all APIs and the System page), `build` = abbreviated git commit, `buildTime` = its time, both from the image's `git.properties` as on the System page); `/api/etl/status/details` needs the role (§3.11) |
| `/api/etl`, `/api/etl/*` | an ETL role (`etluser`, `etlmanager`, `etladmin`), bearer only (§3.11 for the permission each endpoint checks) |
| `/api/olap`, `/api/olap/*` | a KJUB role (`viewer`, `viewmanager`, `viewadmin`), bearer only (§3.7 for the per-object checks behind it) |
| `/api/client`, `/api/client/*` | an access token issued by colibri (§3.12), not Keycloak: mechanism `colibri-key`, OIDC tenant disabled for the path; 404 unless `colibri.client-api.enabled` |
| `/docs/*` (GET) | any authenticated user, browser login: the help site built from `resource/doc` ([`development.md` §6](development.md#6-documentation-in-the-repository)), one section per scope |
| `/docs/architecture/*` (GET) | `etladmin`, browser login: the architecture site, opened from ETL → Admin → Info |
| `/q/metrics`, `/q/metrics/*` | `etladmin`, browser login, as the System page that links it (since 2026-12-19; before any signed-in user) |
| `/q/openapi`, `/q/swagger-ui` (GET) | any authenticated user, browser login (since 2026-11-20; before public) |
| `/jakarta.faces.resource/*`, `/js/*`, `/css/*`, `/resources/design/*`, `/loggedout.html`, favicon and similar | public; for the first three the OIDC tenant is also disabled for the path |
| everything else (`/*`, the JSF pages) | browser login; scopes and modules are then checked per user (§2.4) |
| `/etl-documentation/{project}` (GET) | (within `/*`) browser login: an ETL project's documentation for the UI, readable projects only (§3.13) |

**Errors outside the APIs' own exceptions** (since 2026-11-20): a path below `/api/etl` or `/api/olap` (or a private part's API) that no resource serves, the base path itself included, answers a JSON 404 (`rest/ApiNotFoundResource`, a subclass per API with the API's class path; the regular expression sits on the methods, where it is the least specific match). Below another resource's class path (`/api/olap/databases/Sales/nope`) JAX-RS never tries that class: there, and for the rest of `/api/`, `rest/ApiNotFoundRoute` answers the same (2026-12-29), a Vert.x route after the REST endpoints and before the web application. Before, the OLAP API answered such a request with a redirect to the browser login, also with a valid token, and the base paths were not in the bearer permissions. `rest/ApiErrorMapper` answers what the framework throws (no method, a path parameter of the wrong type, an unsupported media type), a body that is not valid JSON (with field, line and column) and an unexpected exception (500, logged) in the API's format: `{status, error}`, for the client API RFC 7807 with a code derived from the status. Outside `/api/` and for `/api/etl/companies` (kept for the external app) it gives the framework's own answer (`frameworkDefault`): a mapper that returns `null` does not hand the exception on, Quarkus answers 204. Shared by the ETL and OLAP APIs (and a private part's; since 2026-11-20): `rest/ApiException` with one mapper and `rest/ApiError`, and `rest/ApiSupport`, the base of `EtlRestSupport`, `OlapRestSupport` (the caller synced once per request, `find`, `stamp`; a subclass may check its scope in `beforeAccess`). 401 and 403 of the HTTP security layer (no token, wrong role, a method a permission does not list) come before JAX-RS and stay without a body.

- **Why some static paths also disable the tenant:** `permit` alone still lets the web-app tenant react to login cookies
  on those requests. A resource requested during the login redirect would then start a second authentication and
  could become the page restored after the login.
- **JAX-RS endpoints are not denied by default** (`quarkus.security.jaxrs.deny-unannotated-endpoints=false`); the
  path policies above are what protects them, and the checks in their code.
- **The table of who may do what** (since 2026-12-19): `src/test/resources/access-table.txt` lists the path policies, every REST
  endpoint with its policy and the checks in its code, every MCP tool and every page; the private part has its own
  beside its tests. `AccessTable` reads it from the sources, and `AccessTableTest` fails
  when an endpoint, tool or page is new or its check changed. After deciding that the change is right, write the table again with
  `-DargLine=-Daccess-table.write=true` (the class comment has the command) and commit it along.
- **Logout:** `/secure/logout` starts Keycloak's logout and returns to `/loggedout.html`; `/back-channel-logout`
  receives Keycloak's back-channel logout.

### 3.10 APIs of a private part

A private part may add its own REST API under `/api/<scope>`, built on the same `rest/ApiSupport`, `ApiException` and `ApiNotFoundResource` as the APIs here, and registered through the extension points of §2.4.

### 3.11 ETL REST API (`/api/etl`)

Rebuilt (2026-10-15) to the standard of the OLAP API (§3.7), in place and without a version (the API
was not published): package `com.proclos.colibriweb.rest.etl`, DTOs in `.dto.EtlPayloads`, one class per resource, errors as
JSON `{status, error, problems}` via `rest/ApiExceptionMapper` (`EtlApiException` extends `rest/ApiException`), `EtlRestSupport` (on `rest/ApiSupport`) for the caller and the project and
component lookups (404 unknown, with up to three close names the caller may see, `rest/NameSuggestions`, so an AI model corrects a mistyped name itself; 403 without access in the default scope). **Auth** (since 2026-12-03, as the OLAP API): the door admits the ETL roles `etluser`, `etlmanager` and `etladmin` (not the guest role `etlobserver`; until then `etladmin` alone); every endpoint checks the permission its action needs, as the ETL UI does (`EtlRestSupport.requirePermission`, the check shared with the OLAP API in `ApiSupport.hasPermission`): `view` to read, `edit` to stop one's own executions, `manage` to create, change, run, back up a project and use the data directory's files, `admin` to delete, import (project and user backups), stop others' executions and for what the UI's admin menu holds (global variables, libraries, job intervals' changes, users' settings, status details). Job intervals stay readable (the job editor offers them). `EtlApiChecksTest` fails for an endpoint without its own check (open on purpose: `GET /status`). Plan, decisions and the build steps:
`resource/doc-internal/plans/etl-rest-api.md`. The OLAP backups moved to the OLAP API. Tests: `scripts/etl-api-test.py` against a running server, with a project of its own (since 2026-12-20; before, with a project of our dev server); in the application tests too.

- **A component answers with its `id` and `editor`** (since 2026-12-16): the id of the `component` row and the
  address of its editor page (`/ETL/{connection|extract|transform|load|job}/edit.xhtml?id=…`,
  `ComponentResource.editorOf`), so a caller can open or link the component in the web UI without reading the
  database.
- **Executions are not `@Transactional` as a resource:** a wait must not hold a transaction; lookups and the JSON of an
  execution run in `QuarkusTransaction.requiringNew()` (an execution that left the executor's memory is the stored
  `ExecutionInfo`, whose user is lazy). Waiting polls the executor (`Executions.waitFor`), because
  `Executor.waitForTermination` waits on a future that does not exist while the execution is queued; it returned
  "Queued" at once.
- **Creating an execution** (`POST /executions`) passes the global variables (`_#name`,
  `VariableModule.getVariableAsProperties`) as the UI and the scheduler do, the request's `variables` laid over them
  (a caller overrides a global one by its `_#` name); before 2026-10-16 an API run, and so the remote side of a
  `RemoteJob`, got only the request's. The `ExecutionInfo` gets its component and creator in the creating transaction,
  so one that is never started is deleted with its component (or project) as the others are; the run is handed to the
  `TaskController` only after that transaction committed, since the job thread reads the row
  (`JobRunner.preProcessExecution`; before 2026-10-16 it could run first, find nothing, and the execution stayed
  queued). An execution whose project is gone can still be deleted by the user who started it, or by anyone if it has
  no creator.
- **One class path for everything below a project:** `ProjectResource`, `ComponentResource`, `DependencyResource`,
  `DataResource` and `ProjectVariableResource` all have `@Path("/api/etl/projects/{project}")` (RESTEasy merges classes with the same path); a more
  specific class path (`/api/etl/projects/{project}/{scope}/{name}`, or `/api/etl/projects` for a single project)
  would win the class match and hide the other classes' methods. `ProjectListResource` (`/api/etl/projects`) only
  serves the list and the creation.
- **Component logic** (`Components`): XML converted (`ConfigConverter`) and validated within the project in a context
  of its own, as the editor; saving records the previous XML first (`getComponentXML()`), which `Component.prePersist`
  puts into the history; extracts and transforms share their name space.
- **`RemoteHandler`** (the ETL jobs `RemoteJob` and `SyncJob`) calls these endpoints on the remote installation: one
  `POST /executions` (created and started), `GET /executions/{id}` every 5 s until `finished`, the log as text since
  the last poll; `SyncJob`'s backups are `GET`/`PUT /api/etl/projects/{p}/backup`, `/api/etl/backups/users`,
  `/api/olap/connections/{id}/backup` (found by project and name) or `/api/olap/databases/{name}/backup`, and
  a private part's backup (`PortalSync`). Its base is `/api`, each path names its API. The remote user therefore needs
  `etladmin`, and `viewadmin` for OLAP data. Both installations run the same version.
  Tested against the dev server itself (`scripts/etl-api-test.py remote`, T-R1 to T-R3): the credentials are not in
  the job XML (the history keeps it) but `${_#…}` references to hidden execution variables, which are accepted without
  a declaration and not logged. A `SyncJob` restores a project under its own name, so it syncs only a throwaway copy there.

| Resource class | Path | Operations |
|---|---|---|
| `EtlStatusResource` | `/api/etl/status`, `/status/details` | public liveness (version, build commit and time; `rest/ApiStatus` without the caller); details with the role (`StatusDetails` extends `ApiStatus`) |
| `CatalogResource` | `/scopes`, `/component-types`, `/tree-formats`, `/execution-statuses`, `/reference[/{page}]` | the lookups; since 2026-12-24 the component reference as Markdown (`mcp/EtlReference`), and one type asked for by name with the `outline` of its XML |
| `ChangeResource` (one each in `rest/etl` and `rest/olap`) | `/changes`, `/changes/{change}/comparison`, `/changes/{change}/undo`, `/changes/{change}/redo` | since 2026-12-24: the caller's changes of the scope wherever they were made, what each did, undo and redo (`UndoService`, §3.19); `manage` |
| `CheckResource` | `/projects/{project}/{scope}/{name}/profile`, `/adhoc/profile`, `/loads/{name}/check`, `/adhoc/check`, `/jobs/{name}/check`, `/olap`, `/connections/{name}/selectors` | since 2026-12-24: checks and descriptions for the design, by `EtlChecks`, which the MCP tools use too (§3.17); `view`, the `adhoc` ones `manage`, with `variables` or `sourceXml` `manage` as well; the project is looked up in `EtlChecks` (403 without access to it); not `@Transactional` |
| `ExecutionResource` | `/executions[/{id}]`, `/{id}/run`, `/{id}/stop`, `/stop`, `/{id}/log`, `/{id}/details`, `/{id}/progress`, `/{id}/analysis` | `progress` and `analysis` (since 2026-12-24): `ExecutionAnalysis`, shared with `watch_execution` and `analyze_log` (§3.17); list (filters, paging, newest first; only executions of projects the caller may read, as in the web interface, since 2026-12-19; an admin sees all), create and start (`wait`, `timeout`; 202 when the wait ends first), get (`wait`), run, stop, stop all, delete (one or `?ids=`), the log as records or as `text/plain`, the details |
| `ProjectListResource` | `/projects` | list (only the projects the caller may see; filters, paging), create an empty ETL project |
| `ProjectResource` | `/projects/{project}`, `/rename`, `/copy`, `/documentation`, `/backup`, `/validate` | get (with counts per scope), update, delete (`SyncUtil.preRemoveProjectWithComponents`, as the project lists; set-based by project since 2026-10-20, before that per component with all of them loaded, which ran past the transaction timeout for a large project; the project leaves the engine's configuration only after that, since its stores' tables are dropped through its connections: until 2026-12-28 it left first, and tables written through a connection of the project, e.g. a `ColibriDrill`, stayed in the database; a project the engine doesn't know, one that was inactive at the server's start, is registered for this first), rename, copy (backup restored under the new name), documentation (HTML or PDF, `?format=`; §3.13), backup (zip) and restore (`PUT`, 201/200), validate a whole project's XML (every component in a context of its own (`Components.validateProject`), then, since 2026-12-14, the restore's import of the whole file in the request's transaction, OLAP part and access included, rolled back: `SyncUtil.checkProjectImport` imports, `QuarkusTransaction.setRollbackOnly` keeps nothing, a failure is the restore's message as a 409; the engine and the scheduler are left alone; before, validate checked the components only, so a file whose OLAP part named a connection it lacked validated and its restore failed). A restore over an existing project updates it in place (`SyncUtil.importProject`): components, dashboards, dimensions and dynamic elements are matched by name and keep their ids. **Job schedules** (since 2026-10-23 a backup carries each job's `schedule` (cron), `scheduleLabel`, `manual` and `service`; the interval is found by its cron expression or created) follow the restore's mode, `?schedules=` (`Project.ScheduleImport`, since 2026-10-27; `SyncJob`'s option `sync/@schedules`; the UI's import and a project copy are guarded): **`guarded`** (the default) gives a new job the file's interval and service flag but makes it manual, and marks it `pendingClearance` when the file runs it by itself (scheduled and not manual, or a service): logged, listed as `pendingClearances` in the API's restore answer, shown as warnings by the UI's import, kept on the job (column `component.pendingclearance`, not exported) until someone changes its manual or service flag (job editor, `JobScheduleResource`) or keeps it manual on purpose (the job editor's notice); the job list shows it in its Run column and filters it (Clearance). An existing job keeps this installation's schedule, so that installations can run different schedules (a different one in the file is logged). Guarded, because a file must not start jobs on an installation by itself: a copy of production's jobs on stage, or a nightly sync. **`file`** gives every job, new or existing, the file's schedule and flags, and the scheduler follows at once (`TaskController.applySchedule`, below) unless scheduled jobs are switched off: for moving an installation (the cutover) or an intended sync of schedules; components, dashboards and global dynamic elements the file lacks are deleted (global elements since 2026-10-20, `ManagedDimension.fromXml`; before, they were only taken out of the dimension's list, which has no orphan removal); so are a dimension's access rules and synthetic attributes the file lacks (since 2026-10-21, same reason; rules before the elements, which their element entries may name), and a dimension of an imported connection that the file doesn't list loses its rules, global elements and attributes (`ManagedDimension.removeImportedContent`; the dimension row stays, it mirrors the OLAP database); dashboard viewer groups follow the file (since 2026-10-23 reported: `SyncUtil.importProject` collects, through `entity.olap.AccessChanges`, every project, dashboard and view whose viewer groups the file changes, and groups of the file this installation lacks (left out as before); logged, listed as `accessChanges` in the API's restore answer, shown as messages by the UI's project import). View-local elements are matched by name within their dimension (`View.fromXml`, since 2026-10-19: by name alone, one of two same-named elements in different dimensions was moved into the other's). View-local elements come from the view's own `<dynamicElements>` (none when the section is missing), and the view's elements the file lacks are deleted (`View.fromXml`; before 2026-10-20 they were only taken out of the dimension's list, which has no orphan removal, so they stayed); the copies under the dimension (with a `<view>` child) are ignored by `ManagedDimension.fromXml`. The restore also takes the project module's export (`<project_selection>` around the project, as production's old software writes it; since 2026-10-20); when the export holds several projects, it takes the one named in the path (`SyncUtil.selectProject`, since 2026-11-03; before, always the first), and refuses with a 409 listing the file's projects when none has that name. Inactive views are exported too, marked `<view active="false">` (`Layout.toXml`, an active one carries no flag), and the import sets the flag (`Layout.fromXml`); before 2026-10-20 the export left them out, so a restore of such a file deleted them. Inactive dashboards and ETL components likewise since 2026-10-20 (`Dashboard.toXml`, `Project.getETLXML(true)`); the engine gets the active components only (`getETLXML()`, also after a restore) |
| `ComponentResource` | `/projects/{project}/components`, `/{scope}/{name}`, `/rename`, `/copy`, `/validate`, `/history[/{id}[/restore]]`, `/components/migrate`, `PATCH /jobs/{name}/steps` | `steps` (since 2026-12-24): `JobEdit`, as `edit_job`; list, get (JSON or `application/xml`), create or replace (`PUT`, XML or JSON; validated within the project, 201/200), patch description/tags/active, delete (409 while referenced, `force`), rename (`updateReferences`), copy (also into another project), validate, history, convert an old XML |
| `ReconcileResource` | `/projects/{project}/loads/{name}/reconcile` | since 2026-12-24: a Cube load's source compared with the cube, by `CubeReconciliation`, which the MCP tool `reconcile_cube` uses too (§3.17 describes it); `view`, with `variables` `manage`; not `@Transactional`; 409 when the cube doesn't exist or a side can't be read |
| `DependencyResource` | `/projects/{project}/{scope}/{name}/dependencies`, `/dependents`, `/graph` | direct or all, as lists of `{component, components}`; graph as SVG |
| `DataResource` | `/projects/{project}/{scope}/{name}/data`, `/adhoc/data`, `/metadata`, `/outputs`, `/test` | `adhoc/data` (since 2026-11-20, `AdhocComponents`): the data read of a component that is not stored, an extract or transform as XML (its `tags` and `active`, as a project file writes them, removed first, since 2026-12-14) or `connection` + `query` (a relational extract); it is added to a context of its own with a copy of the project's configuration (`ContextUtil.createDefaultExecutionContext`, as `Components.validate`), validated there (409), and that context is the parent of the read's execution and closed after it: nothing reaches the project, its history or the global `ConfigManager`; the execution is listed as `adhoc_<id>`. Loads and jobs are refused. A query must be one statement that only reads (`ReadOnlySql`: select/with/values/show/describe/table, no insert/update/delete/merge/into/lock outside strings, comments and quoted names, the request's variables resolved first; where dialects differ the check reads the text so that it refuses rather than passes), and the extract's connection opens read-only sessions (`IRelationalConnection.setReadOnlySession`: JDBC flag plus `SET SESSION … READ ONLY` for PostgreSQL/MySQL/MariaDB, applied to every JDBC connection it opens during the read; `DelegateConnection` passes it on). Behind an RDS Proxy the session flag does not hold, the endpoint is a read replica anyway (`innodb_read_only`). Checked on dev (2026-11-20, `scripts/etl-api-test.py adhoc`): PostgreSQL refuses `select lo_create(0)`, which the statement check passes, with "cannot execute lo_create() in a read-only transaction", also after `set_config('default_transaction_read_only', 'off', …)` in the same or an earlier read. Same permission as `PUT` of a component (`manage`). A request's own `variables` need `manage` too in every read, metadata, outputs and test call (`requireForVariables`): a value is put into a query or script as text. `readOwn` is for XML the server wrote itself (`reconcile_cube`): `view`. A data read (lines, offset, filter, count; csv, xml or json rows; a tree source without `view` is read as `PCWA` since 2026-11-16, before it gave no rows), metadata, output columns, a component test; each an execution waited for (202 when longer). A data read of all rows, of more than `colibri.api.limits.inlineRows` (10,000), or as XML is streamed instead (target `STREAM`, the execution's `DataChannel`, written with a Jackson `JsonGenerator`, the CSV or XML text escaped into `data` as it comes): same fields, `count`/`truncated` and `execution` last with the final status (a failure can come after the first rows), no timeout and no 202; a client that leaves stops the execution. Every non-count read takes one row more than `lines` to tell `truncated` (`LimitedRows` when streamed). XML is always streamed since 2026-11-20 (inline it ignored `offset`) |
| `ScheduleResource`, `JobScheduleResource` | `/schedules[/{id}]`, `/projects/{project}/jobs/{name}/schedule` | the job intervals (cron, Quartz syntax; delete refused while used) and a job's interval (by `scheduleId`, or `cron` with an optional `label`: created when missing, since 2026-10-27), `manual` and `service` flags (fields left out keep their value) and its pending clearance (read; any `PUT` clears it). Takes effect at once as in the job editor (`TaskController.applySchedule`: a scheduled job by its interval; a service that is not manual started after the commit, when changed and not under way already, i.e. running or waiting for its rerun, `JobRunner.hasServiceRerun`). The schedule is not part of the job's XML |
| `VariableResource` | `/variables[/{id}]` | global variables; the value of an encrypted one is written, never returned; `encrypted: false` needs a new `value` (400 without) |
| `ProjectVariableResource` | `/projects/{project}/variables[/{name}]` | a project's own variables (since 2026-10-23): list in their order, get, `PUT` creates (201, appended) or updates (200, a field left out keeps its value), delete; hidden ones (`_#…`) without their value; the project is registered with the engine again after a change (a running execution keeps its values) |
| `FileResource` | `/files[/{path}]` | the data directory: list, download, upload (`PUT`), delete; a path never leaves the data directory (`util/DataFiles`, also used by the connection module's Global Files panel, which needs the manage permission) |
| `DatastoreResource` | `/datastores[/{id}]`, `/{id}/drillthrough` | list (projects the caller may see), drop, drillthrough as CSV |
| `UserDataResource` | `/group-files`, `/group-files/{id}/content`, `/group-files/content`, `/user-data`, `/user-data/{username}`, `/user-data/{username}/favourites` | for moving an installation project by project (2026-10-24): the group files (list with the views using each as export template, content, `PUT` by group and file name, which replaces a file of the same group, name and size and else adds one) and the users' settings and favourites (`GET`, `PUT` replaces them per user; a missing user is created as a login would, the login brings groups and roles). Ids are written as names: a favourite by kind, project and name (components also by type), the dashboard of a `Dashboard-Filter-<id>-…` setting by project and name, what the target lacks is left out and listed. One user's data alone: `GET /user-data/{username}`; one favourite added (`POST`, 201, or 200 when it is one already) or removed (`DELETE` by `kind`, `project`, `name`, `componentType`) without touching the user's others (2026-12-22; a web session's lists load favourites once, so an open session shows the change after its next login). Order on a new installation: a private part's backups first, then users, group files, projects with their OLAP data, user data ([`api.md`](api.md) §7, the map of all backups) |
| `BackupResource` | `/backups/users` | backup (`GET`) and restore (`PUT`) of users, roles and groups, for `SyncJob` |
| `ProjectBackupResource` | `/backups/projects` | restore (`PUT`, since 2026-11-03) of every project of a project file, typically the project module's export of several, each under its own name and in the file's order (`SyncUtil.splitProjectFile`, then the restore of one project per entry, `?schedules=` as there). Not `@Transactional` itself: each project is restored in a transaction of its own (`QuarkusTransaction.requiringNew`), so one that fails is reported with its error and the others stay restored; the answer lists `created`, `replaced` or `failed` per project and the number failed. The file is refused as a whole (400) when it is unreadable, holds a project twice or a name with `.` |
| `EtlNotFoundResource` | any other path below `/api/etl`, and `/api/etl` itself | JSON 404 (`rest/ApiNotFoundResource`, as `OlapNotFoundResource`); its regex sits on the methods under the class path `/api/etl`, where it is the least specific match (as a class path, `/api/etl/{path: .+}` won over the real resources) |

### 3.12 Client API (`/api/client`) and access tokens

For clients such as the spreadsheet connector of the LibreOffice extension (`native/fluxolap/clients/libreoffice`): a
host and one personal key, like a GitHub token, instead of a Keycloak login. KJUB users only, read-only. The plan,
with the decisions and what is still to come (Euro-Office in Nextcloud, CORS):
`resource/doc-internal/plans/olap-client-api.md`.

**Switch**: `colibri.client-api.enabled`, off by default and on in the `%dev` profile; a runtime property, so an
installation's configuration turns it on. Off, `AccessTokenService.mayHoldTokens` is false for everybody (no account panel section, no
key is made or accepted), the admin list is hidden, and `AccessTokenAuthenticationMechanism` looks up no key and
answers `/api/client` with 404 (its challenge), as if there were no client API. Keys made while it was on stay stored
and work again when it is switched back on.

**Access tokens** (package `security.token`).
- **Format** (`AccessTokens`, unit-tested): `colibri_pat_`, 43 base62 characters of secret (32 random bytes) and a
  6-character CRC32 checksum. The prefix lets secret scanners and logs recognize a key; the checksum rejects a mistyped
  key without a lookup.
- **Storage** (entity `AccessToken`, table `accesstoken`): only the SHA-256 of the key (unique index), with user, name,
  the first 8 characters (to tell keys apart), scopes (`olap:read`; `olap:write` reserved, not built), expiry (30, 90 or
  365 days, never without), last use and its address (written at most once a minute per key), and revocation. The key
  is shown once when it is made.
- **Who may hold one** (`AccessTokenService.mayHoldTokens`): an active user with the `kjub` scope's user role or above
  (`viewer`, `viewmanager`, `viewadmin`; the guest role `reporter` is not enough). A key stops working when it
  expires, is revoked, or its user is deactivated or no longer a KJUB user.
- **Roles**: there is no Keycloak token, so a key acts with the roles and groups colibri stored at the user's last
  login (`UserSessionProvider.syncUser`); a role taken away in Keycloak takes effect at the next login, at the latest at
  the key's expiry (accepted).
- **UI**: the user's keys in the account panel (`userinfo.xhtml`, `AccessTokenPanel`, shown to KJUB users only):
  create, list, revoke. Every user's keys for the ETL and KJUB admins at the end of the administration page
  (`accessTokenAdmin.xhtml`, `AccessTokenAdmin`). Help: `kjub-help/access-tokens.md` (topic `access-tokens`).
- **Connector download**: the account panel section also offers the LibreOffice connector (`fluxolap.oxt`). The
  build runs the fluxolap submodule's `clients/libreoffice/build.py` (pom execution `build-libreoffice-connector`)
  into the classpath at `colibri/clients/`, not into static content, so only `AccessTokenPanel` serves it, to users
  who may hold keys. The link is a non-ajax `p:fileDownload`: an ajax download evaluates the value again in a resource
  request that has no view scope and no signed-in user. Without the connector there is no link: the build leaves it out by default since 2026-11-09 (`connector.skip=true` in the pom, not in active work); `-Dconnector.skip=false` packs it.
- **Authentication** (`AccessTokenAuthenticationMechanism`, `AccessTokenIdentityProvider`): `Authorization: Bearer
  colibri_pat_…` on `/api/client` only; the path policy selects the mechanism by its scheme name `colibri-key`, and
  the OIDC tenant is disabled for the path (`application.properties`). Keys are refused over plain HTTP unless the
  request comes from the local machine; behind the TLS proxy the scheme is the client's (proxy address forwarding).
  After 20 failed attempts in a minute an address gets 429 without a lookup. The identity carries the key's id and
  scopes and the user's id as attributes; `rest/client/ClientApiSupport` loads the user from it, never syncs it.
  Nothing logs request headers (the access log is off); the request object masks the key in its `toString`.

**The API** (package `rest.client`) has fluxolap's `/api/v1` shape, so a client's colibri connector differs from its
fluxolap connector only in base path and key. Errors are fluxolap's problem details (`title`, `status`, `detail`,
`code`, and `index` for the refused item of a batch); `ClientApiException` is a `rest/ApiException`, and
`ApiExceptionMapper` answers those of shared code in this format too (`ApiException.code`), e.g. 409
`project_deactivated`.

| Resource class | Path | Answer |
|---|---|---|
| `ClientInfoResource` | `GET /api/client/v1` | name, version, the key's user and scopes (the connection test) |
| `ClientDatabaseResource` | `/databases` | the OLAP connections the user may read in KJUB (`AccessUtil.hasAccess`, scope `kjub`); `name` is "project/connection", since connection names repeat across projects |
| | `/databases/{db}/cubes`, `/dimensions` | normal cubes (with dimension ids in coordinate order) and dimensions |
| | `/databases/{db}/dimensions/{dim}/elements` | the user's tree: id, name, type, position, level, parents, children with weights |
| | `POST /databases/{db}/cubes/{cube}/cells/query` | `paths` (names or ids per dimension) or `area` (cartesian product, last dimension fastest), `skip_empty` |
| `ClientViewResource` | `/databases/{db}/views` | the saved Views of the connection the user may open in KJUB (standalone Views, not dashboard widgets; `AccessUtil.hasAccess`) |
| | `POST /databases/{db}/views/{view}/data` | a View's result as KJUB computes it (`ViewReads`, as `/api/olap/data/views/{id}`, with the View's own format, language, zero suppression and row limit): rows of members (name, label, level, leaf) and cells (value, formatted); `filters` overrides, `max_rows`, `offset` (paging, since 2026-12-24). Every column names its whole header tuple and every row its outer members (since 2026-12-24; before, blank where KJUB merges them) |

`{db}`, `{cube}`, `{dim}` and `{view}` take an id or a name (`{db}` also the connection name alone where it is unique). A
"database" is a connection, not an engine database: two projects' connections to one engine database differ in
dynamic elements and access rules.

**Values go through colibri's layer, never raw** (`ClientOlapService`), because restrictions rewrite the dimension:
a restricted user's total is colibri's consolidation of the allowed elements, not the engine's.
- **Trees**: `ManagedDimension.getDynamicDimension(user, …)`: the restrictions of the user's groups
  (`getRestrictedDimension`) plus the global dynamic elements. A name outside the user's tree is refused like an
  unknown one (same message, with its `index`). The trees are cached per user and dimension and rebuilt when
  `DynamicElementChanges` reports a change of the dimension's dynamic elements or access rules (both feed it through
  `ElementAccess`), the database changed, the user's groups changed, or after 10 minutes.
- **Element ids**: the engine's for real elements; for elements colibri makes (dynamic elements, their inner nodes) a
  number from the name above 2^30, so ids stay the same as long as the tree does. The element list merges the
  (restricted) dimension with the dynamic elements' trees by name, so a real element inside a dynamic element lists it
  as a further parent.
- **Cells**: the paths are grouped into queries whose cartesian product stays within 100,000 cells and near the number
  asked for (a group too wide is split by the dimension with the fewest distinct elements). Per query, copies of the
  user's trees get the selection (dimensions with one element as filters, the others on the axes) and `OlapUtil`
  computes it; `OlapUtil.queryCells()` returns the cells without building a grid, keyed by the element ids the selected
  wrappers carry after `refresh`, dynamic elements included. Empty and zero cells answer `null`.
- **Checked on the dev data** (2026-10-18): for an unrestricted user the values equal the engine's raw ones (2,640
  cells of a production-sized database, 476 filled, no difference); dynamic elements equal the sum of their
  children (`sampleBiker*Work/biker`); 1,000 cells over three dimensions of a 19-dimension cube in about 0.4 s. A
  restricted user (a temporary rule: one consolidated element for one of the user's groups) sees only that subtree
  (7,727 of 73,942 elements), gets as total exactly the unrestricted value of that element, not the overall total, and is
  refused the overall total and elements outside, with the message of an unknown element. A block by year agrees up to
  the last digit of the floating-point sums (colibri adds up the allowed elements itself, the engine its consolidation).


### 3.13 ETL project documentation (`etl.documentation`)

An ETL project's documentation, generated on request (since 2026-10-23; it replaced etlcore's `DocuUtil`, whose XML no
UI used). Plan and decisions: `resource/doc-internal/plans/etl-project-documentation.md`.

- **Model and builder:** `DocumentationBuilder` collects a `ProjectDocumentation` record from the project's entities
  (descriptions, tags, the owner, schedules and the service flag, active components only) through `Sources`
  (`EntitySources` in the application: projects by name, `AccessUtil.hasAccess` in the ETL scope, the flow graphs from
  etlcore's `GraphManager` with node links `#<locator>`, the invalid components from `IProject.initProjectComponents`).
  An external job's target project is resolved with the calling project's variables (`ConfigResolver`, as the run does:
  `prod_ET_313_Y${year}`); each distinct target (project and job) is shown once, one level deep, with its project's and
  job's description and the job's graph; one the caller can't read, or that doesn't exist, is listed without content.
  Variables named `_#…` (encrypted) or like a password are listed without their value; HTML from the old editor in a
  description is reduced to text.
- **Callers of a job** (the entry points' "Called from"): `EntitySources.externalCalls` reads every active external job
  of the active projects in one native query (target project and job by `xpath` from `xml_native`; the execution
  stands directly under the job or within `executions`), and in a second the variables of the projects whose target
  uses one; the builder resolves each target with its own project's defaults and keeps the calls to this project
  (dev, 2026-10-23: 584 external jobs, 15 ms). Not seen: calls from other installations (`RemoteJob`, `SyncJob`), and a
  target whose variable a caller's caller sets at run time to another value than the default.
- **Renderers:** `DocumentationHtml` writes one self-contained XHTML page (styles `documentation.css` and the zoom script
  `documentation.js`, both resources of the package; each graph as inline SVG). The SVG gets the flow graph stylesheet
  inside: `css/default/flowgraph.css`, shared with the UI's flow graph panel (`ETL/panels/flowGraph.xhtml`, selector
  `svg.flowGraph`; `GraphUtilNG` sets that class), with every `var()` replaced by its fallback and `rx`/`ry` dropped, since
  Batik knows neither. `DocumentationPdf` renders the same document (`renderForPdf`: no script, PDF bookmarks, a named
  `@page` per graph) with OpenHTMLtoPDF 1.1.97 (PDFBox 3, SVG through Batik, whose modules the root pom pins to 1.19;
  Roboto and Roboto Mono embedded from the application's font files, for the text and the SVG). `GraphPage` picks a graph's page: A4,
  A3 or A2 oriented to the graph, the first on which it keeps 80 % of its size, else A2 scaled down; the height trimmed
  to the graph. OpenHTMLtoPDF draws an inline SVG only with `display: block`, and lays text out at the first page's
  width, so a graph page's block gets its page's width inline (to centre the graph and its caption).
- **Endpoints:** `DocumentationResource` (`/etl-documentation/{project}?format=html|pdf`, browser login: the project
  editor's "Docs" button beside the Editor-View toggle in `ETL/panels/settingsEditor.xhtml`, shown where
  `BaseEditorETL.getDocumentationUrl` is not null, i.e. for a saved project) and the ETL API's `GET /api/etl/projects/{project}/documentation`
  share `DocumentationResource.respond` (`EtlRestSupport` for the caller and the project, so 404/403 as JSON).
- **Cost** (dev, 2026-10-23): HTML 0.1 to 2 s, PDF 0.5 s for one large graph (3,306 × 1,216 px) to
  11 s and 2 MB for NIGHTLY with about 20 external targets; no cache.

### 3.14 OLAP database transfer (`olap.transfer`)

One installation calculates OLAP databases, others take copies (plan `resource/doc-internal/plans/olap-transfer.md`; for administrators: [`olap-copies.md`](olap-copies.md)). Everything goes over the REST API of the installation that has the
database (the *source*), called by the one that takes the copy (the *target*) with the shared Keycloak client (`api`
tenant) and a user that has the OLAP scope's admin permission on the source.

- **Subscription only** (since 2026-12-11): both ends need an engine that keeps databases read-only
  (`JocCapability.READ_ONLY_DATABASES`, the embedded engine). `OlapTransferService.available()` checks the shared
  connection; without it every `/api/olap/transfer` endpoint but the list of copies and detach answers 501
  (`TransferResource.requireAvailable`, message `OlapTransferService.NEEDS_EMBEDDED`), so does a sharing change through
  `PUT /api/olap/databases/{name}/settings`; `OlapTransferTarget.isConfigured()` is false (no panel, no checks on
  access) and the sharing shows "not shared (copies need the embedded engine)" (`OLAPManager`, `OlapDatabases.sharing`).
  Test: `TransferAvailabilityTest`.
- **Own and transferred databases.** A database is *own* unless it is a copy taken from another installation (entity
  `OlapTransfer`, table `olaptransfer`, one row per copy). Only own databases are offered; copies never go on.
- **Sharing state** (entity `OlapSharing`, table `olapsharing`): an own normal database is shareable unless it has a row
  with `privateDatabase` set. Switched in the OLAP explorer (`OLAPManager.toggleSharing`, button `private`/`shareable`,
  detail "Sharing"); the explorer's rename and delete carry the rows along (`OlapTransferService.renamed`/`deleted`).
  Per installation, by database name; not in project files, not in the engine.
- **Source endpoints** (`TransferResource`, `/api/olap/transfer`, admin permission):

| Endpoint | Answer |
|---|---|
| `GET /catalog` | `{installation, databases: [{name, loaded, cells}]}`, the shareable own databases; loads nothing. `installation` is `colibri.olap.transfer.name`, else the host name |
| `GET /databases/{name}` | `{name, modified, settled, cubes: [{name, modified, cells}]}`: `modified` the newest modification time of its cubes and dimensions (unix seconds, the source's clock), `settled` no unsaved changes; loads the database if needed and unloads it again; 404 when not shareable |
| `PUT /sharing/{name}` | `{"privateDatabase": true|false}`: as the explorer's button; 404 for a database that isn't an own normal one |
| `GET /drillthrough/{database}/{cube}`, `POST /drillthrough` | a copy's drill-through, relayed by the target (below); 404 when the database isn't shareable |
| `GET /databases/{name}/export` | the backup zip (`OlapAPI.prepareOlapBackup`, as the explorer's backup), streamed from its file; headers `X-Colibri-Sha256`, `X-Colibri-Modified`; 404 not shareable, 409 not settled (also when a write came in during the export), 429 while another export runs |

- **Target** (`OlapTransferTarget`, `TransferClient`): the source is `colibri.olap.transfer.source.url` (blank: this
  installation takes no copies). `TransferClient` logs in with the password grant of this installation's own
  `quarkus.oidc.api.*` (every installation uses the same realm and client) and `colibri.olap.transfer.source.user`/
  `.password`; the token is reused until shortly before it expires.
  - **Transfer** (`requestTransfer`, also a refresh): one at a time on the thread `olap-transfer`. Ask the source
    (`GET /databases/{name}`; not settled: failed, try later), download the export to a temp file (streamed), check the
    sha-256, back up an own database of that name (`OlapAPI.prepareOlapBackup`, the file stays in the shared OLAP directory,
    its path in the log; it stays there for the admin to delete), restore through `OlapAPI.restoreOlapBackup` (fluxolap imports under a temporary name and replaces
    the old database only when the file is valid), set it read-only, record the row (`sourceModified` from the export's
    header, `transferredAt`, `checkedAt`, size, sha-256, state `CURRENT`). Every change of the row is committed in its
    own transaction (`QuarkusTransaction.requiringNew`), so the explorer sees `TRANSFERRING`. A failed refresh leaves the
    copy and records `FAILED` with the error; a failed first transfer removes the row again (an own database of that name
    stays) and keeps the error in memory for the explorer.
  - **Check on access** (`OlapTransferTarget.accessed`, called through `noteAccess(cube)` at the start of `OlapUtil.getData`
    and `queryCells` — views, dashboards, the portal, the data and client APIs — and of the OLAP API's raw cell read): a
    copy whose cooldown has passed (`cooldownMinutes` of the row, else `colibri.olap.transfer.cooldown`, 1 hour) asks the
    source on the thread `olap-transfer-check`; the read itself never waits and runs on the copy as it is. Newer
    (`modified` above the copy's `sourceModified`) and settled: a refresh is requested; newer but unsettled (the source is
    loading): asked again after 5 minutes; not newer: `checkedAt`, state `CURRENT`; 404 (private or gone at the source):
    state `NOT_SHARED`, no more checks until "refresh now"; source unreachable: the error, the next check after the
    cooldown. The due times live in memory (loaded from the rows once, updated on every check, transfer and detach), so a
    read costs one map lookup; one check per copy at a time.
  - **Loads skip copies**: `TaskController` sets etlcore's `TransferredDatabases` provider to `OlapTransferService.isTransferred` (one query per load run); `AbstractOlapLoad` skips an OLAP load into a copy with a warning (`etlcore-architecture.md`).
  - **Drill-through on a copy is relayed** (`TransferDrillthrough`): the copy has no drill-through data of its own. In
    the view editor (`LayoutEditor.checkDrillthroughStore`) a copy asks the source `GET /drillthrough/{database}/{cube}`
    (available, distributed, sharding dimension) and uses a placeholder `StoreInfo` (never saved) so the dialog works as
    for an own cube; `DrillthroughUtil.relayTo` then sends the dimensions, the selected elements by name (dynamic elements
    already resolved to their children) and the attribute mapping to `POST /drillthrough` on a background thread. The
    source resolves the names in its own database and runs the unchanged `DrillthroughProvider` against its store
    (`<DATABASE>.<CUBE>`, first match, as the view editor picks it; distributed stores included), within its API read
    limit, and answers with typed columns and the rows as text; the target turns them into a `RowsProcessor` (no owner
    component) for `StoreHelper.executeInternal`. The rows are the source's current data, the copy's cells those of its
    source time.
  - **Detach**: read-write again, the row removed; the contents stay.
  - **The source's description loads the Java side too** (`db.load()`): `FluxolapDatabase` reads its cubes and dimensions
    only on `load()`, while the engine loads by itself on first access.
  - **Read-only is colibri's**, not the engine's (`FluxolapDatabase.checkWritable`); the restore drops and replaces a
    read-only copy without lifting the flag.
  - **REST** (same resource): `GET /source` (the source's shareable databases with what is here: `copy`, `own database of
    this name`, `not here`; 502 when the source can't be read), `GET /copies`, `POST /copies/{name}` (transfer or refresh,
    202; 409 while one runs), `DELETE /copies/{name}` (detach).
  - **OLAP explorer** (`olapMonitor.xhtml`, when nothing is selected): "Copies from <source>": the source's catalog read
    on request (button), the copies' states on every poll; transfer / refresh now / detach with confirmations (the
    poll pauses while one is open, §3.2). Settings: `deployment.md`.

### 3.15 Planning in cube views (`olap.plan`)

Users write plan figures into cubes that have a plan dimension (plan `resource/doc-internal/plans/olap-planning.md`).

- **Plan dimension**: dimension type `plan` (`DimensionMetadataUtil.DimensionTypes.PLAN`, set by the dimension load); the
  actual element (the real data) is the dimension's metadata `MASTER` (the load's option `master`), every other leaf a
  variant, open or locked by `#_planstate_`; read by etlcore's `PlanDimension` (`PlanService.planRoles`).
  `ManagedDimension.isPlanDimension`.
- **OLAP explorer**: a selected plan dimension lists its elements with role and state ("Plan elements"); a variant is
  locked or opened with its button (`OLAPManager.togglePlanState`, admin permission).
- **Who may plan**: the permission `plan` (`Security.PLAN`) in the KJUB scope; migration M37 creates the role `planner`
  with `view`, `edit`, `plan` (a user gets it as a Keycloak role of that name); M39 gives `plan` to `viewadmin` too.
- **Writes** (`olap.plan.PlanService`): every user write goes through it. `refusal` says why a cell can't be written:
  no planning permission, a read-only database (a transferred copy), no plan dimension, no valid actual element in its metadata, the actual element, a
  comparison, a locked variant. A write happens in an **edit session** per user session, cube and
  variant: the first write takes an area lock on the variant's slice (`ICube.lockArea` with only the plan element given;
  a second user gets "being edited by …", already when the cell or take-over dialog opens: `PlanService.editedByOther`),
  **commit** keeps the writes and releases the lock, **undo** rolls every write of
  the session back (`ICube.rollbackLock`, the engine's undo log). A session is committed when its HTTP session ends
  (`ColibriListener`, logged; the servlet session expires after 30 minutes without a request) or after 30 minutes without
  a write (`closeIdle`, every minute, logged), and on shutdown (a `ShutdownEvent` observer, `commitOnShutdown`, ordered
  before `TaskController`'s, which saves and closes the engine: the engine saves open locks with the data, so until
  2026-11-17 a session still open at a restart left its variant locked, with no session to release it). A commit that
  fails keeps the session with its lock and its changes: the user sees the error (`PlanRefusedException`, 409 in the API) and can
  save again, `closeIdle` tries again every minute. A write the
  engine refuses releases a session it opened itself (`dropIfEmpty`: nothing written yet, the lock rolled back); before
  2026-11-17 the variant stayed locked for others until the idle commit. **Locks by hand** (2026-11-17): `PlanService.locks`
  lists the locks of a database's cubes (`ICube.getLocks`, embedded fluxolap only) with the session holding each, if any
  (a lock no session holds is orphaned, or an ETL `CubeLoad`'s whole-cube lock); `release` rolls an area lock back (a
  whole-cube lock, which has no journal, is committed), ends a session holding it, audits RELEASE with mode BY HAND and
  saves soon. The OLAP explorer (`OLAPManager.getLocks`/`releaseLock`, table "Locks" of a loaded database or a cube in
  `olapEditor.xhtml`) and `/api/olap/databases/{name}/locks` use them. **Orphaned locks go by themselves** (2026-11-17):
  when a planning write finds its variant locked, `open` (synchronized: a lock is without its session only inside it)
  rolls back every area lock on the cube no session holds (`releaseOrphanedLocks`; only planning takes area locks, ETL
  cube loads whole-cube ones, left alone) and tries again; audit RELEASE, user `system`, mode ORPHANED. Such a lock is left
  by an engine stopped without the shutdown commit (the data file keeps locks). `planwrite.kind` has no check constraint
  since M40 (Hibernate's schema update had fixed the kinds of the day it created the table; `planwrite.mode` is 200 characters since M42, before it 16, too short for a copy's or a reference write's mode, whose audit rows were lost; since 2026-12-03 every such enum check is dropped at start, `system/EnumCheckConstraints`, deployment.md §5.2). Writes are in the cube at once: others read them before
  the commit (the session only locks writing). **Copy a version** (`copy`; a whole version by a percentage via the engine, `copyVersion`): the actual
  element's or a variant's cells onto an open variant, times a factor (`ICube.copySlice`), not while somebody edits it. The dialog's suggestion
  (`ViewPlanning.prepareCopy`, since 2026-12-13): from the actual element onto the first open variant, for the latest year
  the View shows, from the latest earlier year in which the source has a value (`PlanService.hasValues`, reads up to the
  first value; `copySourceYear` looks back 30 years, else the year before); until then from the earliest year shown.
  After a commit or a copy the engine is saved (`ConnectionManager.save`, 3 s after the last one), not only at the end of
  the next ETL run. **Like a reference** (`writeLikeReference`, since 2026-11-17; not an engine splash mode, so not in
  `ICube.PlanWriteMode`): the value goes only onto the base cells a reference has, in its proportions. The reference cell
  (`referencePath`) is the cell with another plan element (the actual element by default) and, given a period shift
  `from`/`to`, in every dimension of type TIME the element whose name has `from` where the cell's has `to`. Its stored
  base cells are read (`getCellsExporter`, `onlyBases`, at most `CELL_LIMIT` = 5 million), each mapped onto the
  target (plan element → variant, in time dimensions `from` → `to` in the base element's name; an element without `from`,
  such as a month of a year-less Months dimension, stays; a missing one, such as 29.02., is left out and counted), scaled
  by value / sum of the mapped reference, and the target's stored base cells outside that set are set to 0, so the cell
  shows the value. Written with `loadCells` inside the session's area lock, so undo works as for any write (the engine
  journals every write in a locked area). The number of cells is the reference's: no splash limit, which an empty
  consolidated cell over several time dimensions hit on a large installation (2026-11-17, 466 million to 372 trillion base cells).
  Weights other than 1 below the cell aren't considered (the total is exact for weight 1). **Copy a period**
  (`copyPeriod`, same helpers `mapCells`/`clearOthers`/`writeCells`): a version's stored cells in a period of a chosen
  dimension onto a variant in another period, times a factor; the shift is the periods' years (`periodShift`, then in
  every time dimension) or, without a year, their names (only the chosen dimension); the variant's cells in the target
  period are replaced, its other periods stay; no edit session (like the whole-version copy), audit COPY. All checks of a copy in `checkCopy`; the dimension types in one helper (`dimensionsOfType`, `planDimension`, `measureDimension`, `timeDimensionNames`), the year of a name in `yearIn`; the editor's spreads are the enum `ViewPlanning.Spread`. The dialog's defaults come
  from the layout (`ViewPlanning.defaultCopyPeriod`: the first time dimension in rows, columns or filters whose selected
  elements name years; a dimension chosen by hand presets its last two years). **Value kinds** (`PlanService.ValueKind`,
  since 2026-11-17): the number of the cell and copy dialogs is "change by %", "change by" (an amount) or "set to" (the new
  total), applied to a base: the cell's current value (`writeChange`, then the engine's PROPORTIONAL or EQUAL), the
  reference's mapped sum (`writeLikeReference`), or the source's sum (`copy`). The cell dialog offers the spreads
  proportionally, like a reference, evenly; the engine's SET_EACH, ADD_EACH and PERCENT stay in `ICube.PlanWriteMode` but
  aren't offered. `copy` with "change by" or "set to" needs one element of the cube's measure dimension
  (`measureDimension`, type measure; default the View's measure, `ViewPlanning.defaultMeasure`): only that measure is
  copied and scaled; "change by %" of a whole version is still the engine's `copySlice`. "take over forecasts" is shown only while
  the View shows a forecast cell (`getForecastsAvailable`).
- **View editor** (`ViewPlanning`, one per `LayoutEditor` as `getPlanning()`, in the pages `editor.planning`, since 2026-11-17; KJUB view `edit.xhtml`): `getPlanningAvailable` (the user may plan, and the cube has a
  plan dimension (`getPlanHere`) or its database has a planning cube, see the take-over below) shows a planning toggle in the view table's header icons (`viewTable.xhtml`, only where the include passes
  `planning`, so report pages and dashboards never evaluate it; the icon grid flows by column, `grid-auto-flow`, since a
  fixed column count let the planning icon push the drill-through icon onto a second line). While planning is on, the
  table is calculated without the columns' zero suppression (`LayoutDetail.zeroSupMode` → `ViewPlanning.zeroSupMode`: BOTH → ROWS, COLUMNS → NONE;
  the View's setting stays, `setPlanning` from `togglePlanning` and for a new `ViewDetail`), so empty variants and
  periods can be clicked; the rows keep theirs. While planning is on, a cell click (`LayoutEditor.onCellClick` → `ViewPlanning.onCellClick`) opens
  the cell dialog instead of the drill-through: the cell's elements (filters, the row's, the column header's) matched by
  dimension name to the cube's own elements in the cube's order (`cellPath` over `viewElements`; a row dimension's element
  is taken from its first column, `OlapDataRow.translateDimensionCoordinate`, since attribute columns can come before the
  next dimension's; before 2026-10-29 the column index was taken as the dimension index; a dynamic element or a sum row is refused),
  `PlanService.refusal`, the value now, the last changes, the splash mode for a consolidated cell. `elements/planBar.xhtml`:
  the bar of the user's edit sessions on the cubes of the view's database (save, undo per cube and variant; copy a version
  only where the view's cube has a plan dimension), a second line of the table header while planning is on
  (`viewForm:viewTable:planBar`; until 2026-11-17 a form `planForm` of its own, which the page grid put beside the table).
  `elements/planning.xhtml`: the three dialogs, each appended to the body with a
  form of its own (a modal dialog inside the page's grid is covered by its own modal layer) and styled `planningDialog`
  (`viewtable.css`: the material-compact theme styles `.ui-dialog` as a full-window frame around a `.ui-dialog-box` that
  PrimeFaces 15 doesn't render, so an unstyled dialog was a transparent frame over the whole window; close icon from
  PrimeIcons, Esc closes).
- **Taking a forecast over** (since 2026-10-29; plan `resource/doc-internal/plans/olap-forecast.md` §8.2): a forecast of a
  Time Comparison element (a cell with markup `prognosis`, §3.6) can be written into a **planning cube** of the same
  database (`PlanService.planningCubes`: the normal cubes, `getCubes(false)`, with a plan dimension). In planning mode a
  click on a forecast cell opens the take-over dialog instead of the cell dialog (`forecastCell` → `prepareTakeover`);
  "take over forecasts" in the bar takes every forecast the view shows (`getForecastCells`). The user chooses the planning
  cube and an open variant; `PlanService.targetPath` finds each forecast's cell: the planning cube's dimensions matched by
  name with the view's (the cell's elements by dimension name, the dynamic forecast element on the dates left out as the
  planning cube has no such dimension), elements by name, the plan dimension gets the variant, a dimension the view lacks
  its only top element; anything else is refused with the reason (a dynamic element in a matched dimension, an element
  the planning cube lacks, a missing dimension with several top elements). The writes go through `PlanService.write`
  (proportional onto a consolidated cell) into the user's edit session on the planning cube, audited with mode
  `PROPORTIONAL (forecast)` (no new audit kind: Hibernate's check constraint on `planwrite.kind` isn't extended by a
  schema update). Test: `PlanTakeoverTest` (embedded engine).
- **Audit** (entity `PlanWrite`, table `planwrite`): every write (cell, old and new value, splash mode), copy, commit and
  undo with user and time; `history(database, cube, cell)` for a cell's changes.
- **API and MCP** (since 2026-12-13; `rest/olap/PlanningResource`, `api.md` §8): `/api/olap/planning` lists a
  connection's planning cubes (`PlanService.planningCubes`, the variants' state and editor), writes a cell
  (`writeChange`, or `writeLikeReference` with `like`), copies a version (`copy`), lists, saves and undoes the caller's
  sessions and reads a cell's history, through the same `PlanService`, so the same refusals (409) and audit. The API's
  edit session is its own per user (`PlanningResource.sessionId`: `api:<user>`, shared by the API and MCP, apart from the
  user's browser sessions; no HTTP session ends it, so the idle commit after 30 minutes or `/save` does). Rights: the
  permission `plan` (403 before the service's `mayPlan`), the connection readable (`requireReadable`), the embedded engine
  (`JocCapability.PLANNING`, else 501). A cell is dimension → element name, a dimension left out its single top
  (`PlanningResource.path`). Test: `PlanningResourceTest`.
- **Within the planner's dimension access** (`olap.plan.PlanAccess`, since 2026-12-13, for a View's planning and the
  API alike): every element of a written cell, and every part of a total (a write spreads onto all of them), must be in
  the planner's restricted tree of its dimension (`ClientOlapService.tree`); a copy of a version needs no restriction on
  any of the cube's dimensions. In a View the cell dialog shows the refusal (`ViewPlanning.accessRefusal`, also for a
  forecast's take-over), the write checks again, the copy reports it. Before, a planner who saw only Vienna could
  click Austria, whose total spread onto every state.

### 3.16 Errors, logging and messages

Rules for code that catches exceptions, writes log lines or shows messages (decided 2026-11-25,
`resource/doc-internal/plans/error-handling-and-messages.md`; the ETL side in [`etlcore-architecture.md` §3](etlcore-architecture.md#3-component-model)):

- **Logger**: log4j-api (`LogManager.getLogger(X.class)`) in new code, as in the ETL modules and joc. `io.quarkus.logging.Log`
  and JBoss `Logger` stay where they are. Every API ends in JBoss LogManager and, inside an execution, in its log
  ([`observability.md`](observability.md)); `printStackTrace()` and `System.out` end in stdout only.
- **Levels**: ERROR = an operation failed and someone has to act (inside an ETL execution it fails the run:
  `ExecutionLogRecordExporter` counts ERROR records and takes the first one's text as the run's first error message);
  WARN = a result is incomplete or something was skipped; INFO = one line per step an administrator wants to see (a View
  read: one line with rows and time, `LayoutDetail`); DEBUG = parts and timings. A warning that each page view repeats
  goes through `util/LogOnce.firstToday` (once a day per key, then DEBUG).
- **Exceptions**: an unexpected one is logged once, with its stack, where it is handled (a log line whose text already
  says what failed passes `Errors.internal(e)`: the stack only for a bug, so per-row warnings of expected failures don't
  fill the log); a rethrow keeps the cause; no
  empty `catch (Exception …)` without a comment why; `InterruptedException` restores the flag or ends the work. No
  `printStackTrace()` or `System.out` (`LoggingRulesTest` checks all of colibriweb and the ETL modules). A project
  export (`Project.getETLXML`, the OLAP part) that cannot write a component fails with `ExportException` instead of
  leaving it out.
- **Texts for people**: `etlcore`'s `util/Errors.describe(e)` gives the message of an expected failure, "internal error
  (NullPointerException at Class.method), details in the server log" for a bug (`Errors.isInternal`), and the type for an
  exception without message (never "null"). UI failures go through `IUIEntityEditor.error(what, e)` (growl "what:
  description"; the stack in the log for a bug, one WARN line otherwise); a mistake in the user's input through
  `inputError(text)` (growl, INFO in the log); `OLAPManager.error(what, e)` likewise. Entities are named in the UI's
  words (`util/UiNames.entity`: "Attribute saved", not "ManagedAttribute saved"); one "saved" message per save
  (`EntityController.instancePersisted`). Texts are English.
- **Ajax and page errors**: an exception in an ajax request keeps the page: `p:ajaxExceptionHandler` in
  `pageFeedback.xhtml` shows a growl (`colibriAjaxFailed` in `component.js`; the exception's text only in dev and test)
  and an expired view reloads; PrimeFaces' handler has logged the exception. A full page request still ends on
  `error.xhtml` (details in dev and test only). REST: `ApiErrorMapper` (`api.md`); a login whose token could not be
  renewed (`TokenAutoRefreshException`, e.g. Keycloak unreachable) answers 401 with one WARN line, not 500.
- **Executions that a server stop ended** are set Invalid at the next start with the reason "Ended by a server stop
  while it was running" and their last write as stop time (`TaskController`).

### 3.17 MCP servers for AI clients (`mcp`)

Since 2026-11-26, phase 1 of `resource/doc-internal/plans/ai-mcp-integration.md`: an AI client (Claude Desktop, tested
on-premise through the `mcp-remote` bridge) works with colibri as the logged-in KJUB user, read-only. Since 2026-12-01 a
second server `etl` (plan §6.1, below **ETL server**) reads and writes ETL projects.

- **Server:** the Quarkiverse extension `quarkus-mcp-server-http` (version in `colibriweb/pom.xml`), one named server
  `kjub` at `/mcp/kjub` (streamable HTTP; `quarkus.mcp.server.kjub.*`), no default server. Tools are methods of
  `mcp/KjubMcpTools` (`@McpServer("kjub")`, `@Tool` with read-only annotations) and, for Views and dynamic elements,
  `mcp/KjubViewTools` (below).
- **Login:** OIDC tenant `mcp` (`security/PathBasedTenantResolver`: `/mcp/*` and the metadata path), bearer tokens of
  the API realm (`quarkus.oidc.mcp.*` from `quarkus.oidc.api.*`, since 2026-11-30; before, the web login's realm): MCP
  counts as an API and is for internal use (2026-11-28); the web realm may be another (a customer's). On dev the
  tenant follows the web login's realm instead (`%dev.quarkus.oidc.mcp.*`: the local Keycloak, whose test users have
  groups). The MCP client needs a group membership mapper (`groups`), as the web and API clients have. Without a token the server answers 401 with
  `resource_metadata`, and `/.well-known/oauth-protected-resource/mcp` (public, `quarkus.oidc.mcp.resource-metadata`)
  names Keycloak as the authorization server: that is how the client finds the login. Quarkus serves that JSON without
  a Content-Type; `mcp/McpMetadataContentType` (a Vert.x route before it) sets `application/json`, which strict
  clients need (Open WebUI's aiohttp refuses the JSON otherwise and finds no login). `mcp/McpWellKnown` (since
  2026-12-03) serves the same metadata at each server's own path, `/.well-known/oauth-protected-resource/mcp/kjub` and
  `…/mcp/etl` (RFC 9728: `resource` is that server's URL), where a client such as `claude mcp login` starts its
  discovery, and answers every other `/.well-known` path with 404 instead of the web login's redirect (path policy
  `well-known`, `permit`); the servers come from `quarkus.mcp.server.<name>.http.root-path`. Both name
`quarkus.oidc.mcp.resource-metadata.authorization-server` where it is set, else the tenant's `auth-server-url`: the
bundled Keycloak is reached by colibri inside the compose network but by clients at its public URL (since
2026-12-09, `McpWellKnownTest`). Keycloak needs a public client
  with PKCE for the MCP clients (`deployment.md` §5.1); a server-side client such as Open WebUI uses a confidential
  client with its own redirect URI.
- **Rights:** `mcp/McpSupport` (an `ApiSupport`): the caller with the token's roles and groups, not stored (§2 **API caller**), the switch `colibri.mcp.enabled`,
  KJUB's `view` permission, connections and Views by `AccessUtil.hasAccess` in the scope `kjub`. Dimension trees and
  values come from the client API's `ClientOlapService` (the user's restricted trees, colibri's consolidation), Views
  from `OlapQueryService` as KJUB runs them; reads are registered as `OlapReadRegistry.Source.MCP` (OLAP explorer,
  time limit). Not `@Transactional` where trees or Views are built (§3.7).
- **Same functions as the REST APIs** (since 2026-12-24): what a tool computes is in a class of `rest/etl` (`EtlChecks`, `ExecutionAnalysis`, `CubeReconciliation`) or `rest/olap` (`CubeReads`, `ElementRanking`, `ViewReads`) that the REST endpoint uses too; the tool checks the role, calls it and writes text. A new tool gets its endpoint the same way ([`api.md`](api.md) §9 lists them); undo is in `UndoService` (§3.19), which `mcp/ChangeTools` and the two `ChangeResource`s (`/api/etl/changes`, `/api/olap/changes`) use. `ApplicationReadPathsTest` compares the answers of both.
- **Tools:** `list_cubes` (by project, cube names from the Views, no database opened; `search`), `describe_cube`
  (the cube profile below), `find_elements` (by element name or name attribute, any white space), `read_attributes` (since 2026-12-12: OLAP and
  composite attributes' values for given elements, a parent's children or the dimension from the top, as a table; a
  composite one through `olap/CompositeAttributes`, which builds the `SyntheticAttribute` from the stored XML without
  the attribute panel's OLAP lookups, read in a transaction of its own, `CubeReads.compositeAttributes`; the
  elements from the user's restricted tree; the dimension loaded first, as in the OLAP API), `query_cells` (the
  chosen elements per dimension, a list or one name (`KjubMcpTools.selectLists`; `rank_elements` one per dimension, also as a
  list of one, `selectSingles`), a dimension left out takes its single top, at most 500 cells), `rank_elements` (the
  top or bottom elements below an element by one measure, with their share and the listed ones' sum and share together; `depth` ranks the elements that many levels below the parent, 0 all its base elements, each with the element above it (`ElementRanking.descendants`, shared with `POST /api/olap/data/rank`: a branch that ends earlier contributes its base element, an element under several parents counts once), so a top n over a hierarchy is one exact call instead of a level-by-level drill, since 2026-11-30; the measure is left out for a cube without a MEASURE dimension, whose values are ranked, since 2026-12-10), `list_views`, `run_view` (formatted, rows
  with their readable names; also a dashboard's View by its id), `list_dashboards` (since 2026-12-05: the dashboards the
  caller may open with their Views' ids, cube, a one-line layout, `KjubViewTools.shortLayout`, and how many dynamic elements
  of their own they have), `read_help` (a page of the KJUB help), `read_guide` (the designers' guide for a
  connection's data, below).
- **Views and dynamic elements** (`mcp/KjubViewTools`, since 2026-12-03, plan §6.6: Views only, dashboards
  since 2026-12-23, below; since 2026-12-05 `get_view`, `run_view` and `preview_view`'s `view` also take a dashboard View's id,
  `KjubViewTools.dashboardView`, readable where its dashboard is; `save_view` and `save_dynamic_element` too since 2026-12-23): `get_view` (settings, the layout in words and as the OLAP API's `ViewLayout` JSON, its version, the
  View's own dynamic elements), `preview_view` (an unsaved layout through
  `ViewReads.layout`, as `POST /api/olap/data/query`, answered as `run_view`'s table, `KjubMcpTools.table`; dimensions the
  layout leaves out are added as filters at their top, `KjubViewTools.complete`), `save_view` (`ViewResource.create`,
  or `update` with the version read), `save_dynamic_element` (`DynamicElementResource.create`/`update`, a change with
  the version read as `get_view` and every answer show it, View-only
  through `ViewResource.createDynamicElement`; the managed dimension is created as KJUB does where the connection has
  none yet; the answer lists the elements the tree contains, `DynamicElement.getTree`, a ranking's only when read),
  `save_attribute` (since 2026-12-12: a composite attribute created or changed, `DimensionResource.createSyntheticAttribute`/
  `updateSyntheticAttribute`, by name in the dimension; the answer shows its values for the top element and the first
  base elements), `repair_view` (since 2026-12-03: `ViewResource.removeUnresolved`, dimensions the cube lacks and elements that no longer
  resolve; `get_view` lists such dimensions and leaves them out of its JSON, `KjubViewTools.dropNotInCube`, so the JSON passes
  the layout check),
  `undo_change`, `redo_change`, `list_changes`, the prompt `build_view`. Writing needs the KJUB permission `manage` (`McpSupport.kjubWriter`:
  `viewmanager`, `viewadmin`); a new View gets no viewer groups (the project's settings apply, `Layout.isAllowed`),
  sharing stays in KJUB, nothing is deleted but what undo takes back. Undo: see below (`ChangeTools`). An
  unknown element in a layout is answered with the closest names (`ViewLayouts.closest`, also in the OLAP API). An
  unknown dynamic element is refused with the names there are (`ViewLayouts.requireKnownDynamicElements`,
  since 2026-12-05, also in the OLAP API's `/data/query`): saving a View through the API keeps such names for the View
  loader to skip, which shows the dimension's total in their place, for a model a wrong answer without an error. Found names are set to
  the element's tree name (`ViewLayouts.unknownDynamicElementNames`, also for the API): a View-local name typed with
  U+00B7 passed the NFC check but matched nothing in the query. The `layout` argument is a JSON object or the same JSON
  as a string (`KjubViewTools.layout`). `describe_cube` names the dynamic elements of single Views too, per dimension with
  the Views and dashboards that own them (`CubeReads.localDynamics`, `CubeProfile.localDynamicLines`).
- **Dashboards** (`mcp/KjubDashboardTools`, since 2026-12-23, plan `resource/doc-internal/plans/dashboard-mcp.md`):
  `get_dashboard` (settings, filter bar, Views in order with cube, short layout and widgets as compact JSON, and what
  filters what), `check_dashboard` (`rest/olap/DashboardData`, as `POST /api/olap/data/dashboards/{id}`: computes
  every widget as the page does, `CommonFilterDetail` and `AsyncDashboardLoader.prepareDetail` per View, the selection
  widgets first, and answers what each shows: kpi cards, chart labels and values, table rows, the no-data case,
  warnings; not transactional, since the View loader reads dimensions on the IO pool, after `Connection.initialize(2)`;
  without `selection` computed before a selection widget's preselection, with it as after those clicks: the filter
  bar's dimension gets the `[Master Selection]` element as `DashboardEditor.rebuildSelectionSyntheticFilter` makes it,
  aggregated with the selection widget's mode, and a selection widget ignores the selections of those below it, as
  the page), `save_dashboard` (create or
  settings), `copy_dashboard`, `add_dashboard_view`, `save_widget` (add or change), `arrange_dashboard`,
  `remove_from_dashboard` (a widget or a View, never a whole dashboard), `set_dashboard_filters` (the filter View's
  layout), the prompt `build_dashboard`; each through the endpoints above, a version required. `save_view` changes a
  dashboard View's layout (not its name) and is recorded as a change of the dashboard (§3.19). Undoing the creation deletes the dashboard.
- **Planning** (`mcp/KjubPlanTools`, since 2026-12-13): `list_planning_cubes`, `write_plan`, `copy_plan_version`,
  `save_plan`, `undo_plan`, `plan_history`, each through `PlanningResource` (§3.15), so its checks apply (the
  permission `plan`, the caller's dimension access, the embedded engine). Undo is the edit session's (`undo_plan`), not
  that of §3.19; a copy is saved at once and has none.
- **The designers' guide** (since 2026-11-28, plan §7.7): domain knowledge as installation content, `Project.guide`
  (Markdown, a `TEXT` column), edited in the ETL project settings ("Guide for AI models") and through the ETL API's
  project `guide`; in a project file the element `<guide>` (escaped text; outside the ETL XML, which the project
  schema validates, like the contacts: taken when present, empty removes, an older file leaves the project's alone). A
  connection's guides (`KjubMcpTools.guides`): its own project's, then those of the other projects with an OLAP
  connection to the same database name (the project that builds the database, where the users read it through
  connections in their own projects). `describe_cube` ends with them up to 4,000 characters together, else names
  `read_guide`; `list_cubes` marks the connections that have one. No history of its own (the project's history is its
  components').
- **Resources:** the KJUB help, one resource `kjub-help://<page>` per page (`mcp/KjubHelp`, registered at startup through
  the `ResourceManager`): the Markdown of `resource/doc/kjub-help/`, which `colibriweb/pom.xml` copies into the
  application as `mcp/kjub-help/`; the pages are those `README.md` links to. The cube profile as the resource template
  `kjub-cube://{connectionId}/{cube}`. Claude Desktop doesn't let the model open resources on its own (the user attaches
  them), hence `read_help` beside them.
- **Cube profile** (`rest/olap/CubeProfile`, plan §7.3): generated, no new data. Per dimension its type (metadata `TYPE`),
  the key attribute of the restriction types, the designers' note (`ManagedDimension.description`), attributes,
  measures and small dimensions completely with their formulas (`Total = A + B`), larger ones by level with
  samples, parallel hierarchies detected (an element with several of the cube's own parents) with a warning not to add
  up branches, KJUB's dynamic elements apart, the project's global ones (up to 20 per dimension) with what they compute
  (`CubeProfile.dynamicDefinitions`, read in a transaction of its own: description, the elements of a selection with
  their weights, a SCRIPT's formula without comment lines: how a model learns that `*Average Pay` is Total Pay /
  Employees); the composite attributes after the attributes (since 2026-12-12, `CubeProfile.compositeAttributeLines`,
  likewise in a transaction of its own: name, id, the columns or the pieces of the one label with its delimiter, the
  description); elements by their name attribute (`readable (element)`).
  From the user's saved Views of the cube (`rest/olap/ViewUsage`, their layout XML through `ViewLayoutCodec`): how they
  format each measure, counted (`€, 2 decimals (72)`), the only place a measure's unit is recorded, with a base measure
  taking the currency of its consolidation (`A` an amount in € like `Total`); and, for a dimension with several
  tops, the elements Views filter it on, the most used one as "Total for queries" where the structure names none.
  "Data up to" per TIME dimension: the last date with a value of the first measure, every other dimension at its total
  (its single top, or the total chosen above), found from the top down with one small read per level (`CubeProfile.Cells`,
  an MCP read like the tools'); left out where a dimension has no clear total. It says how far the data reach, which
  the cube's last write time (`ICube.getLastModified`) doesn't.
  Per dimension, the elements' meanings where the ETL gives them (`DimensionMetadataUtil.ATT_MEANING`, `#_meaning_`;
  at most 100 listed), also shown by `find_elements`.
- **Server instructions** (`quarkus.mcp.server.kjub.server-info.instructions`): where to start, that the designers'
  guide and element meanings come before the model's own reading of names, that an explanation
  the data don't show is to be called a guess, and that sums and shares come from the tools, not from the model's own
  arithmetic.
- **ETL server** (`@McpServer("etl")`, `/mcp/etl`, `quarkus.mcp.server.etl.*`; since 2026-12-01, plan §6.1; split by
  step on 2026-12-08: `mcp/EtlMcpTools` reads, `EtlDesignTools` the design, cube and job steps and the prompts,
  `EtlWriteTools` the writes and their undo, `EtlRunTools` runs and logs; their shared helpers in `EtlTools`, the helpers of
  both servers in `ToolSupport`): same tenant `mcp`, switch and caller as `kjub`. The tools call the ETL REST resources' methods
  (`ProjectListResource`, `ComponentResource`, `DependencyResource`, `CatalogResource`, `DataResource`,
  `ExecutionResource`), so project access (`EtlRestSupport.project`), validation, the version check, history and
  executions are the API's; `ToolSupport.call` turns an `ApiException` (message and problems) into the tool's error.
  As the API (since 2026-12-03), `McpSupport.etlUser(action)` checks the ETL scope's permission, `view` for
  reads (`list_projects`, `describe_project` from the project documentation's model `DocumentationBuilder`,
  `get_component` with dependencies, dependents and history, `component_types` with the XSD (without its comments,
  which are developers' notes: `schemaForModel`), `read_reference`, `validate_component`, `preview_data` through the
  data read or the ad-hoc read, `list_executions`, `read_execution` (per component in words by scope, `detailLine`: a
  load counts the rows it took from its source, not what it wrote; a source read by several components counts each
  read, so its rows are given with the number of reads)), `manage` (`etlmanager`, `etladmin`) for writes (`save_component`: replacing needs the version
  read; `edit_job` (2026-12-06, `rest/etl/JobEdit`): removes and adds a job's steps ("type name", the added ones in order after a step, at the start or at the end) on the stored XML and saves it through `save_component`'s path (validation, history, change id), so a step is added without sending the whole job; a job in the older form is refused; `undo_component`: takes back the user's last change of a component, project variable or project description, see below; `set_component_info`; `set_project_info` (2026-12-10: a project's description and tags; before, only `PUT /api/etl/projects/{name}` set the description); `set_project_variable`: create or change a project variable through `ProjectVariableResource.put`, not hidden ones (`_#…`) nor the value `(hidden)`, the answer naming the components that use `${name}`; `run_component`; `stop_execution`; annotated destructive, each logged "through an AI
  client"). `delete_component` (2026-12-06: the ETL MCP may delete or undo only what it created) deletes only a component that the user created through an AI client (a recorded change with source `MCP`, `UndoService.notDeletableByAiClient`), unchanged since their last change through one and not referred to; its undo brings it back. No other delete, no rename, no project writes but the description and tags (`set_project_info`) and the guide (`set_project_guide`), no variable deletes. No draft (2026-12-01): the component history is the
  way back. Methods that wait (data reads, runs, logs) run without a transaction, as their resources do.
- **Secrets** (`etl/documentation/EtlSecrets`, also used by the comparisons of §3.19): component XML goes to the model's provider, and a connection may hold a password in
  plain text. `hide` replaces the text of each leaf named like a secret (`DocumentationBuilder.isSecretName`: pass, pwd, secret, token,
  credential, authorization, api/access/private key; the project documentation's rule), with `encrypted="true"`, or with such a `name` attribute, by `(hidden)`; `restore`
  puts the stored values back where a saved, validated or previewed XML still says `(hidden)`, matched by element
  path (names, `@name`, index among such siblings), and refuses a `(hidden)` without a stored counterpart. `set_project_variable` refuses a variable with such a name: its answer shows
  the value before.
- **Undo** (`mcp/ChangeTools`, both servers; since 2026-12-24 over the one list of §3.19, before that a log in memory per
  server): the tools' writes are recorded like any other, `UndoRecorder.aiClientChange()` marks them as made through an AI
  client and gives the change's id for the answer. `undo_component` (ETL) and `undo_change` (KJUB) take a change id, or name
  the object: then only the last change **made through an AI client** goes back, never one the user made by hand; those go
  back by their id. `redo_change` repeats, `list_changes` lists the user's changes with their source. These tools are not
  transactional: `UndoService` uses transactions of its own.
- **What a model may save** (`mcp/EtlWritePolicy`, 2026-12-01): modelling starts from a project whose designer
  set up the connections; endpoints and credentials are entered in the ETL editor. `save_component` accepts only the
  connection types `Olap` (children `database` and `comment`; the legacy options are refused) and `ColibriDrill`,
  neither for creating nor replacing (nor turning another type into one), no `RemoteJob`/`SyncJob` (stored or new),
  and no secret with a value of its own: a secret is `(hidden)` (restored) or left out. `ColibriModel` is refused too
  (`preview_data` would send the application database's rows to the provider). The database of a new `Olap`
  connection is the user's choice (tool description); when other active `Olap` connections name the same database,
  the save is accepted and its answer carries a warning for the user with those connections.
- **Design step** (plan §6.2, since 2026-12-01; OLAP-centric: analyse the sources, propose the dimensional model,
  build after the user agrees): `describe_connection` (the connection's `MetadataCriteria` from
  `ConfigManager.getComponent`, then `DataResource.metadata` with the selector and filters; the JDBC metadata cut to
  its useful columns, `metadataTable`), `profile_data` (`DataResource.readRows`: a stored or ad-hoc read, rows handed
  to a `RowSink` on the request's thread, a row limit and a timeout that stops the execution; `rest/etl/DataProfile`
  computes per column type, empty and distinct values, ranges, and shows values by cardinality: all up to 50, the 10
  most frequent up to 1,000, above only length and character pattern; limits may be lowered, not raised; distinct
  values counted up to 10,000 per column; functional dependencies between the first 40 columns while both have up to
  1,000 values, reported as direct child → parent steps and one-to-one pairs; columns of numbers with decimals are left
  out and named as such, since amounts and sizes with few values looked like parent levels, until 2026-12-11), `describe_olap` (the project's OLAP
  connections: cubes and dimensions without the system and attribute ones `#_…`, element and base counts, levels, top
  elements, attributes), `set_project_guide` (manage; an existing guide only with `replace` and the text read, the
  replaced text in the answer, since the guide has no history), the prompt `design_cube` (the workflow). `preview_data`
  also takes `connection` and `query` (the API's ad-hoc read).
- **Cube step** (plan §6.3, since 2026-12-01): `check_cube_load` is a dry run of a `Cube` load (stored, unsaved, or
  with an unsaved source): `rest/etl/CubeLoadSpec` reads the load's settings, the source goes through
  `DataResource.readRows` into `CubeLoadCheck` (dimension columns as the load maps them: `cube/dimensions`, else every
  column but the last; distinct values per column up to 200,000, coordinates up to 2,000,000), and the report compares
  them with the dimensions read from the database (`olapTargets`: element names, consolidated or not, type, examples of
  base elements): values that are no elements, consolidated elements (no problem in mode `delete`), case-only
  differences, the existing cube's dimensions (would the load recreate it), the value column, shared coordinates,
  other columns (drill-through candidates; drill-through without `ids`). `reconcile_cube` sums the source per measure
  (the MEASURE dimension) and one more dimension, reads the cube's base cells back through an ad-hoc `Cube` extract and
  lists differences first, groups only in the cube apart (`rest/etl/CubeReconciliation`, shared with `POST /api/etl/projects/{project}/loads/{name}/reconcile`; `rest/etl/CubeReconcile` only writes the table). A read that a limit or an error ended makes the figures partial, and the answer says why. `describe_olap` shows the dimension types. Prompt
  `build_cube_load`: SQL first, the dimension loads' naming rule, drill-through by default when there are references
  outside the dimensions (always `ids="true"`), mode `update`, incremental only on request. `profile_data` also reports
  dependencies that hold for most values (fewer than half of the child values under several parents) and values in two columns (names that would not be unique).
- **Job step** (plan §6.4, since 2026-12-01): `check_job` (`rest/etl/JobCheck`, static, from the active loads' and jobs'
  XML: what each load writes, a dimension or a cube of its database with `${…}` resolved by the project's variables,
  a cube's dimensions from `cube/dimensions` (entries without a name are drill-through columns) or the existing cube;
  the job walked from the entry, `default` by convention; problems worded after the walk: a cube load before or
  without its dimensions' loads, a dimension load in elements mode `create` after its cube's load, parallel steps
  writing the same object, cycles, dimensions only other projects' active `Dimension` loads build (call them with
  `ExternalJob`; such a call counts as building that project's dimensions), loads the default job doesn't run, time
  dimensions rebuilt without a `Calendar` extract among their sources (`lacksCalendar`: they become normal ones); notes:
  Groovy scripts not analysed, jobs in the outdated form without `executions`, the schedule). `schedule_job` lists
  the job's schedule and the intervals (`ScheduleResource`) or sets it through `JobScheduleResource` (an interval by
  label or id, or a cron; `manual`), never `service`, refused for a job that runs as a service. `EtlWritePolicy`
  refuses a job whose steps are not in `executions`. Prompt `build_job`. A job whose direct loads write to several OLAP databases is noted (2026-12-06: with several databases in one project, `default` runs one sub-job per database, each with its own dimensions and cube jobs below it; `build_job` and `design_cube` say so).
- **Runs and logs** (plan §6.5, since 2026-12-01): `run_component` with `wait_seconds` 0 returns at once;
  `stop_execution` only for executions the user started (`ExecutionState.getUserName()` against the user; others in
  the web interface), with `edit` as in the UI and the API (`etluser` and up; `manage` until 2026-12-03); `watch_execution` polls the execution each second up to its wait (earlier at its end or a new
  error), counts the log's messages by level (`ExecutionLogInterceptor.flush()` first, a `group by` on
  `ExecutionMessage`), names the step of the last message, counts loads done against the job's tree (`JobCheck`), and
  returns the warnings and errors after a cursor (message id); `analyze_log` (`rest/etl/LogAnalysis`, at most 200,000
  messages) groups by pattern, joins the steps' details, gives the messages before each kind of error in the same
  step and compares with the baseline: the latest earlier run of the same component and execution type without errors
  (runtime: the median of the last five).
- **ETL reference** (`mcp/EtlReference`): `resource/doc/etl-components` packaged as `mcp/etl-components/` (pom), one
  resource `etl-reference://<page>` per page the index links to, without the anchor comments (`<!-- component: … -->`);
  `read_reference` returns a page or one section (the heading that matches, to the next heading of its level). Every
  component type's section has an XML example that is valid against the type's schema: `EtlReferenceExamplesTest`
  checks each against the XSD (`ConfigValidator.validateAgainstSchema`, which ignores the installation's validation
  setting), so a type without one, or a wrong one, fails the build. **The private part's components** (since 2026-12-03)
  are described in the private part's own `doc/etl-components/`: their own page and `index-extension.md`, the index
  rows that link to it. The private part's Maven profile packages both beside the public pages; `EtlReference` appends the extension to
  the index (so its links name the page like the others), `build-doc-site.sh` does the same for the help site, and
  `EtlReference.pageOf` gives the component editor's help link the page a type is described on. Public pages and code
  name nothing of it; a build without the profile documents only what it registers (the examples test fails
  otherwise).
- **Outline of a type's XML** (`mcp/SchemaOutline`, `mcp/OptionMeanings`): `read_reference` for a type's section and
  `component_types` (instead of the XSD, which `xsd` true adds) show the type's XML as an outline generated from its XSD
  (`ConfigValidator.getSchemaDocument`, with `resource.xsd`): every element and attribute, how often, allowed values,
  defaults, hidden ones; a type used again is written out again up to 8 lines, else "content as" its first place (the
  Calendar's levels). Each line takes its meaning from the reference's option tables (first column "Option"): the
  longest option path the schema path ends with, the type's own section before the introductions of the headings above
  it before `common.md`; the option cells' forms (siblings `@format` after `sources/source/@nameref`, children after
  "with", `<level>` for any element, "`x` as `y`") are parsed by `OptionMeanings.keys`. `EtlReference.typeDocs` finds a
  type's section by its anchor comment. `SchemaOutlineTest` fails when an option path of a section names nothing of
  its schema, or when less than 95 % of the schemas' options (without containers, hidden ones, name, type, comment) find
  a meaning (2026-12-03: 919 of 938).

### 3.18 The installation's AI model (`ai`) and element meanings in the ETL editor

Plan `resource/doc-internal/plans/ai-mcp-integration.md` §7.4, §7.6 (2026-11-27).

- **`ai/ModelClient`** (application-scoped): the one model configuration every colibri feature that asks a model
  shares: an OpenAI-compatible chat-completions endpoint (`colibri.ai.endpoint`, `.model`, `.api-key`, `.timeout`;
  runtime configuration table in `deployment.md`), `java.net.http`, optional `response_format` JSON. Off while endpoint or model is empty. Logs
  the model and duration, not the content.
- **Meanings panel of the DimensionLoad** (`modules/etl/MeaningsPanel`, page fragment
  `ETL/load/elements/settingsEditor/meanings.xhtml`, reached as `loadModule.meanings`: EL can't call methods declared
  only in the module's protected nested editor). Reads the elements of the load's source through
  `etl/ElementPreview` (a data execution in view `ea`, CSV inline, waited for, at most 5,000 elements; the same run as
  the ETL API's data read, `rest/etl/DataResource`), shows the configured meaning (`<meanings>` in the load, read from
  `generateXML()`) and the source's `#_meaning_`, lists configured meanings whose element the source no longer
  delivers. *Put into load* writes `<meanings>` into the editor's XML and rebuilds the form from it like the XML view
  (`updateCodeFromModel` + `updateXML`); saving persists it. *Suggest* sends the shown elements without a meaning (at
  most 150, with their attributes and the dimension's other element names) to `ModelClient` and asks for JSON per
  element (opaque, meaning, confidence; no meaning where the model can't tell); nothing is taken over without the
  designer. The load writes the meanings (etlcomponents `DimensionLoad.writeMeanings`, `etlcore-architecture.md`).

### 3.19 Undo (`undo`)

One list of changes with undo and redo for the web interface, the REST APIs and the MCP servers (built 2026-12-24, plan
`resource/doc-internal/plans/undo-core.md`). `mcp`, `rest` and the web interface use the package, never the reverse.

- **Objects** (`ObjectType`): project settings, ETL component (also a KJUB connection's settings), project variable, View,
  dashboard, dimension settings, dynamic element, composite attribute, access restriction, cell format. Each names the
  database tables that make it up. A row belongs to one object: a dashboard's Views, widgets and their own dynamic elements
  are the dashboard's.
- **Snapshot** (`Rows`): the object's rows as JSON (`to_jsonb`), read and written with SQL. No field can be forgotten (a new
  column is covered as it is), ids stay the same also after the undo of a delete, so favourites, links and references keep
  working, and a component's secrets stay encrypted. A **new table** that belongs to one of the objects must be added
  to `ObjectType`: `ApplicationUndoTest` fails for a foreign key it doesn't know. A change is recognised by a hash of the
  content, without version, dates, users and the ids of widgets and filters, so a save that changes nothing records nothing,
  and a bulk edit by SQL is noticed.
- **Recording** (`UndoRecorder`): what writes says so. `touch(entity)` **before** the first write, `created(entity)` after the
  persist; for a new **part** of a stored object (a View's own element, a dashboard's View) `touch` that object before the persist,
  else the change is logged as an error and not recorded (an undo would delete the whole object); `touchWithVariables(project)` where a project is saved with its variables. The state before is read from the database at the
  first call per object; before the commit the states are compared and one `ObjectChange` with an `ObjectChangeItem` per
  object is written in the same transaction. So one transaction is one change, however many objects it touched and whatever called
  what, and a failed save leaves nothing. A failure of the recording itself is logged and never fails the save;
  the user is told that the change can't be undone and why (`problem()`: in the bar, and in the answer of an MCP tool). `off()`
  switches it off for a transaction that writes a whole project or connection; more than 500 objects are not recorded, which the user is told too; a View's XML may have up to 250 million characters, and a
  comparison counts more than 10,000 changed lines instead of listing them; without a user (scheduled runs,
  start-up) nothing is. `draft(entity)` marks what an editor writes before its save (a dashboard's new View): not
  listed, it becomes part of the user's next save.
- **Calls** sit in `HibernateUtil.checkManaged`/`checkMerge`, `EntityController.persist`, `ModuleList`, the editors and panels
  with a save of their own, `OlapRestSupport.requireEditable`/`requireDeletable`, `Components` and the REST write methods.
  `UndoCoverageTest` lists every writing request of the ETL and OLAP API as recorded or as not recorded with the reason: a
  new one has to be decided. **`UnrecordedWrites`** finds a forgotten call: a Hibernate interceptor, only in dev mode and the
  application tests, that compares what Hibernate writes for a user with what was recorded. In a test the write fails, in dev
  mode the log has the error "… without a call of UndoRecorder". It doesn't see SQL statements (`executeUpdate`).
- **Undo and redo** (`UndoService`): one's own changes only, for administrators too; newest first per object; refused when the content is
  not what the change left, naming who changed it since; the right (`manage`; a repeated delete `admin`) and the access to the object are checked again; a name
  taken meanwhile, or a new object that is in use, refuses with the reason; a change of several objects goes back as
  a whole. It runs in a transaction of its own; a second one then brings the ETL engine's copy of the components, the
  schedules and the cell formats up to date. An undo is recorded too, hence redo; the undone change stays in the list. A component's runs and history are lost with its delete.
- **Kept** in the tables `objectchange` and `objectchangeitem`: `colibri.undo.days` (30) and `colibri.undo.max-changes` (200
  per user), purged with `colibri.cleanup.cron`.
- **Not recorded**: creating, deleting, copying, importing and restoring whole projects and OLAP connections (there is the
  backup), global variables, job intervals, removing a tag everywhere, files, runs, user data, and OLAP data (planning has its own undo, §3.15).
- **Web interface**: `UndoBar` (`undoBar.xhtml` in `pageFeedback.xhtml`) shows ten seconds "View "X" saved. Undo" after the commit, also over a
  redirect, one per browser tab; `EditorUndo` (`editorUndo.xhtml`) the arrows beside Save; `RecentChanges`
  (`userinfo/recentChanges.xhtml`) the list in the page header with `Comparison`. All three run `undoBar.run` in `component.js`, which asks first when there are
  unsaved changes, then reloads the page. For users with `manage` in ETL and KJUB; portal and PAD pages show nothing.
- **Stale editors**: an editor's save writes its whole state. `EntityController.unchangedElsewhere()` refuses it when the
  version was raised since the editor read the object. An undo raises the version, so an editor open in another tab
  can't write the undone state back.

## 4. Module inventory

Every module reachable from the UI, built on the generic pattern from §3.1. Grouped by vertical, matching the table's order:

| Vertical | Module class | Entity | List | Editor | `.xhtml` scope |
|---|---|---|---|---|---|
| ETL | `ETLProjectModule` | `Project` | `ModuleList<Project>` | `BaseEditorETL`-based | `ETL/project/` |
| ETL | `ConnectionModule` | `Connection` | `ComponentList<Connection>` | `ETLComponentEditor<Connection>` | `ETL/connection/` |
| ETL | `ExtractModule` | `Extract` | `ComponentList<Extract>` | `ETLComponentEditor<Extract>` | `ETL/extract/` |
| ETL | `TransformModule` | `Transform` | `ComponentList<Transform>` | `ETLComponentEditor<Transform>` | `ETL/transform/` |
| ETL | `LoadModule` | `Load` | `ComponentList<Load>` | `ETLComponentEditor<Load>` | `ETL/load/` |
| ETL | `JobModule` | `Job` | `ComponentList<Job>` | `ETLComponentEditor<Job>` | `ETL/job/` |
| ETL | `ExecutionModule` | `ExecutionInfo` | `ExecutionInfoList extends MasterDataList<ExecutionInfo>` (+ nested `ExecutionDetailList`/`ExecutionMessageList`) | `ExecutionInfoEditor extends BaseEditorETL<ExecutionInfo>`; above the details, the wall clock against their sum (`ExecutionDetailSummary`): the time not attributed to any component, or the note that parallel work counts as busy time; the details list sorts by any column, longest time first, the time with a bar against the longest (`@UIDisplay(type = "bar")`, `ExecutionDetailList.barPercent`) | `ETL/execution/` |
| ETL | `VariableModule` | `Variable` | `ModuleList<Variable>` | `BaseEditor<Variable>`-based | `ETL/` |
| ETL | `StoreModule` | `StoreInfo` | `ModuleList<StoreInfo>` | `BaseEditorETL<StoreInfo>`-based | `ETL/store/` |
| ETL | `CellFormatModule` | `CellFormat` | `MasterDataList<CellFormat>` | — | `ETL/` |
| ETL | `FetchIntervalModule` | `FetchInterval` | `MasterDataList<FetchInterval>` | — | `ETL/` |
| OLAP | `OlapProjectModule` | `Project` (OLAP scope) | `OlapComponentList<Project>` | — | `KJUB/project/` |
| OLAP | `ViewModule` | `View` | `OlapComponentList<View>` | `ViewEditor extends AbstractViewEditor<View,…>` | `KJUB/view/` |
| OLAP | `DashboardModule` | `Dashboard` | `DashboardList extends OlapComponentList<Dashboard>` | `DashboardEditor`/`CreateDashboardEditor` | `KJUB/dashboard/` |
| User/Admin | `AccountModule` | `ColibriUser` | `UserList extends ModuleList<ColibriUser>` | `UserEditor` | user scope |
| User/Admin | `GroupModule` | `ColibriGroup` | `MasterDataList<ColibriGroup>` | — | user scope |
| User/Admin | `RoleModule` | `ColibriRole` | `MasterDataList<ColibriRole>` | — | user scope |

(Editor column left as "—" where the research pass confirmed a list-only or not-yet-inventoried editor; fill in when that module is next touched.)

### 4.1 Purpose and generic capabilities of lists and editors

This is the functional counterpart to §3.1's class hierarchy — what a List or Editor actually *does* for a user, independent of which entity it's showing.

**Every List** (`ModuleList` and its specializations) gives the user, for free, without per-module code:

- a paginated, sortable, searchable table over the entity (PrimeFaces `LazyDataModel` binding — queries are paged server-side, not loaded in full);
- row multi-select with bulk **activate / deactivate / delete**;
- **export/import** (including Excel) of the selected rows;
- **favourites** (per-user pinning via `UserFavorit`, its `clazz` the entity's simple name); at a user's first web login
  (`UserSessionProvider.syncUser`; recorded in the user setting `Starter-Favourites`, also when none were given) every
  active project, dashboard, View and ETL component tagged `start` becomes a favourite (`tags/StarterFavorites`),
  access checked when the lists show them. Not at the user's creation: a new installation creates `admin` at start
  (`TaskController.checkDBInit`), before the samples are loaded;
- column visibility toggling and saved filter groups.
A selected row arrives as an id from the browser: `ResultController.getRowData` returns the entity only when it is already selected or passes the list's own filters (`applyCustomFilters`), so a list never selects, exports or deletes what it would not show. The Groups list shows an administrator of the scope all groups, others their own; `GroupEditor` opens no other group and changes no other group's files.

`MasterDataList` narrows this to simple lookup tables (fixed sort by `sortOrder`/`label`). `ComponentList` (and OLAP's `OlapComponentList`) add ETL/OLAP-specific scope and project-authorization filtering, plus `ConfigManager` XML cleanup when a row backed by the `Component` table is deleted.

**Every Editor** (`BaseEditor` and its specializations) gives the user:

- view/create/edit of a single entity instance, with security checks on both select and persist (`preSelectSecurityCheck`/`prePersistSecurityCheck`);
- automatic `creator`/`modificator`/timestamp stamping on save;
- collapsible settings panels with unsaved-changes tracking (`hasUnsavedChanges()`, shown as the save icon's colour). The KJUB View and dashboard pages also ask before the page is left: they include `unsavedGuard.xhtml`, a marker re-rendered with every ajax response (`p:autoUpdate`) and set while the page's own editor has unsaved changes and the user has the manage permission; a `beforeunload` handler in `component.js` reads it, so links, redirects, reload and closing the tab all ask with the browser's own dialog. A dashboard's detail edit of a View has no marker of its own (its changes count for the dashboard once it is closed), and a non-ajax file download calls `skipUnsavedGuard()` in its `onclick`, because it submits the form without leaving the page. The other editors only colour the icon.
`BaseEditorETL` adds the ETL-specific chrome every ETL entity editor shares: a **flow-graph** panel (visual dependency graph via `GraphManager`), a **log** panel (live-tail for anything with an execution), and a **history** panel (`ComponentHistory` snapshots). `ETLComponentEditor` (connections/extracts/transforms/loads/jobs) further adds clone/move/delete and execute/test/validate/preview triggering — the XSD-driven field rendering itself is covered separately in §3.3.

### 4.2 Per-module purpose

**ETL**

- `ETLProjectModule` — the top-level container for an ETL project: owns its connections, extracts, transforms, loads, jobs, views, variables, and viewer-group access.
- `ConnectionModule` — manage external connections (relational DBs, file/XML/JSON, LDAP, SOAP, OLAP Palo/Jedox/XMLA, OData, Syslog, Lucanet, …) that extracts and loads attach to.
- `ExtractModule` — configure data-read components (SQL, Excel, XML/JSON, OLAP cube extract, dimension/calendar/constants/tree sources).
- `TransformModule` — configure in-flight data transforms (join/union/view, lookup, aggregation, normalizer, field transforms, R/XSLT, loop).
- `LoadModule` — configure data-write components (relational, file/XML/JSON/QVX, OLAP cube/dimension/element loaders, rule load).
- `JobModule` — compose extracts/transforms/loads/sub-jobs into an executable unit (sequential, parallel, loop, script), scheduled via a fetch interval.
- `ExecutionModule` — monitor and manage execution history: live log tail, per-component run counters, restart/stop of in-flight or failed runs.
- `VariableModule` — project-scoped name/value pairs usable as placeholders across a project's components.
- `StoreModule` — browse and manage ETL-engine-persisted intermediate tables ("datastores") created during execution.
- `CellFormatModule` — reusable number/currency display-format templates for OLAP views.
- `FetchIntervalModule` — named scheduling intervals that jobs attach to.

**OLAP**

- `OlapProjectModule` — the OLAP-facing view of a project: groups its dashboards and views.
- `ViewModule` — a single OLAP grid/table view over a connection's cube data.
- `DashboardModule` — a named collection of views/charts (`DashboardView`) with its own viewer-group restrictions.

**User/Admin**

- `AccountModule` — manage user accounts and their role/group membership.
- `GroupModule` — manage security/viewer groups.
- `RoleModule` — manage roles and their permissions.

## 5. Keeping this document living

- **What doesn't belong here**: dated narratives. A bug investigation goes to `fixes/`, a plan for work not yet built to `plans/` (see [`README.md`](README.md)).
- **What belongs here**: colibriweb's structural shape — entities, relationships, the module/list/editor pattern, process-logic flows. When that structure changes, this file should change in the same commit.
- **Commit-time reminder**: `.githooks/pre-commit` (enabled via `git config core.hooksPath .githooks`) prints a non-blocking reminder when a commit touches colibriweb's `entity`/`modules`/`editors` packages or `.xhtml` resources without also touching this file. It never blocks a manual commit.
- **When Claude is asked to commit**: per `CLAUDE.md`, checking this doc for needed updates and including them is part of the commit itself, not an optional reminder.
- The sibling architecture docs ([`etlcore-architecture.md`](etlcore-architecture.md), [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md)) are covered by the same hook; extend its path patterns rather than adding new hook scripts.
