# Colibri documentation

Colibri ("BI made easy") is a self-hosted business intelligence appliance: an ETL engine, an OLAP server
integration and a web portal with a dashboard designer over OLAP data. It has about 20 years of history; the
current work is the modernization of a working system, not a rewrite.

**Stack:** Java 25, Jakarta EE 10, Quarkus 3.40 LTS, PrimeFaces 15 with MyFaces 4.1 and OmniFaces (JSF UI),
Hibernate ORM, PostgreSQL, Keycloak (OIDC), Quarkus Scheduler, Micrometer, OpenTelemetry, Rust (the embedded
OLAP engine).

## Modules

| Module | Role | Document |
|---|---|---|
| `joc` (submodule, repository `proclos/joc`) | JOC ("Java OLAP Connectivity"), one Maven project: `joc-api` (the interfaces, exceptions and driver registry colibri and its OLAP drivers program against, like `java.sql` for JDBC; JDK only), `joc-core` (value classes, the element tree drivers build on), `joc-palo` (the Palo/Jedox driver, `joc:palo://host:port`), all LGPL-2.1-or-later; `joc-xmla` (an XMLA client and the read-only XMLA driver, `joc:xmla:<endpoint URL>`; MIT OR Apache-2.0). | [`joc-architecture.md`](joc-architecture.md) |
| `etlcore` | ETL engine core: component model, execution engine, configuration, persistence abstractions. Plain Java, no Quarkus dependency. | [`etlcore-architecture.md`](etlcore-architecture.md) |
| `etlcomponents` | The concrete ETL components (connections, extracts, transforms, loads, jobs). Plain Java. | [`etlcore-architecture.md` §8](etlcore-architecture.md#8-etlcomponents-component-inventory) |
| `colibriweb` | The Quarkus web application: JSF UI, OLAP and dashboard editors, entities, REST APIs, scheduling, authentication. | [`colibriweb-architecture.md`](colibriweb-architecture.md) |
| `joc-flux-embedded` | The JOC driver that embeds the Rust OLAP engine `fluxolap` into the JVM (`joc:flux:`); until 2026-11-16 `fluxolapconnector`. | [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md) |
| `native/fluxolap` (submodule) | The OLAP engine itself, a repository of its own. | [`fluxolap-architecture.md`](fluxolap-architecture.md) |


The command-line client lives in its own repository, `proclos/colibri-cli`.

## What to read

**Reference documents** (this directory) describe the system as it is and are kept current with the code:

| Document | Content |
|---|---|
| [`colibriweb-architecture.md`](colibriweb-architecture.md) | entity model, the module/list/editor UI pattern, OLAP analysis, REST API, page themes, authentication |
| [`etlcore-architecture.md`](etlcore-architecture.md) | configuration, component and processor models, execution engine, persistence layer, component inventory |
| [`joc-flux-embedded-architecture.md`](joc-flux-embedded-architecture.md) | the Java-to-Rust binding, the adapters, the rollout from the legacy OLAP server |
| [`fluxolap-architecture.md`](fluxolap-architecture.md) | the OLAP engine's own architecture |
| [`api.md`](api.md) | the REST APIs (ETL, OLAP, client): who may call what, errors, paging, data reads and their limits, long-running work, backups |
| [`observability.md`](observability.md) | how execution logs reach the database and the UI, and what is traced (OpenTelemetry) |
| [`deployment.md`](deployment.md) | image build, CI, configuration, container mounts, required services, rolling out an image, backup and restore |
| [`administration.md`](administration.md) | for administrators: roles per scope, the OLAP explorer, the System page, checking a problem, AI assistants (MCP) |
| [`server-setup.md`](server-setup.md) | for administrators: setting up a new server, generic, with templates in `resource/admin/server-setup/`; it brings its own Keycloak |
| [`quickstart.md`](quickstart.md) | trying colibri on one's own computer: all services in Docker, from `resource/admin/quickstart/` |
| [`olap-copies.md`](olap-copies.md) | for administrators: taking a copy of an OLAP database from another installation, how it stays current, detach |
| [`development.md`](development.md) | building and running locally |

**Help** (the folders of this directory, with `help.md` as their start page) is written for the people who
work in a scope of the application, one section per scope:

| Folder | Content |
|---|---|
| `etl-components/` | ETL: reference of the ETL components and their options, for people who build ETL projects |
| `kjub-help/` | KJUB: a description of every panel, opened by the panel's help icon |

The running application shows them as sites with navigation and search (how they are built:
[`development.md` §6](development.md#6-documentation-in-the-repository)):

| Site | Address | Readers |
|---|---|---|
| help | `/docs/index.html` | every signed-in user |
| architecture, this page and the reference documents | `/docs/architecture/index.html` | the role `etladmin`; linked from ETL → Admin → Info |



Contributors: `CONTRIBUTORS.md` at the repository root.

## Where new documentation goes

- A fact about how the system works now: the reference document of that area, in the same commit as the code.
