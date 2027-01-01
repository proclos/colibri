# colibri

**Self-hosted business intelligence: load your data, model it as OLAP cubes, analyse it in the browser, and let AI
assistants ask the questions.**

colibri brings together three things that are usually separate products:

- **An ETL engine.** It reads data from databases, files and services, transforms it, and loads it into cubes.
- **An OLAP engine.** [fluxolap](https://github.com/vherolf/fluxolap) is an in-memory multidimensional database
  written in Rust.
- **A web front end, KJUB.** It is for the people who read the numbers: Views, dashboards and Excel exports.

On top of these, colibri offers **MCP servers**. With them, an AI assistant such as Claude can read your cubes, explain
them and build Views. It works with the same permissions as the person using it.

It runs on your own server or laptop with Docker. Your data stays where you put it.

## Try it

You need Docker, about 4 GB of memory and a checkout of this repository:

```sh
git clone --recurse-submodules https://github.com/proclos/colibri.git && cd colibri
mvn -Dpublic -DskipTests package && docker build -t colibri:local colibriweb
cd resource/admin/quickstart && COLIBRI_IMAGE=colibri:local docker compose up -d
```

Then open <http://localhost:8000> and sign in as `admin` with the password `admin`; you're asked for a new one at once.
The full walk-through, including how to stop and remove it: [quick start](resource/doc/quickstart.md).

For a server with its own domain and TLS, see [Setting up a server](resource/doc/server-setup.md).

## What it does

**ETL: getting data in.** Projects of connections, extracts, transforms, loads and jobs:

- **Sources:** relational databases (PostgreSQL, MySQL/MariaDB, Oracle, SQL Server, Db2, H2, SQLite and others), CSV,
  Excel, XML and JSON files, REST/OData, SOAP and LDAP, OLAP servers (fluxolap, Palo/Jedox, XMLA).
- **Remote networks:** the container can open OpenVPN tunnels itself, so sources in another network (a customer's
  database server, a file share at another site) are read and written securely without exposing them to the
  internet ([VPN](resource/doc/deployment.md#41-vpn-sources-in-remote-networks)).
- **Transforms:** SQL wherever it fits; tree and table transforms where it doesn't, among them joins, unions,
  normalizers, aggregations, field functions and Groovy.
- **Loads:** dimensions with hierarchies and attributes, cube data, relational tables, files and Jasper reports.
- **Jobs:** sequences, parallel branches, loops and schedules. Every run keeps its log and timing.

Each component type has its reference in the [ETL help](resource/doc/etl-components/README.md).

**OLAP: the model.** Cubes with dimensions, hierarchies, consolidations, weights and attributes. fluxolap keeps
them in memory and answers area reads of millions of cells in a fraction of a second. colibri can also connect to
Palo/Jedox and XMLA servers.

**KJUB: the analysis.**

- **Views:** pivot tables you can drill into, with filters, formats and charts.
- **Dynamic elements:** computed members such as filter compilations, timespans, time comparisons with a forecast,
  rankings (top N, ABC analysis), and "all the rest".
- **Dashboards:** built from Views, with common filters.
- **Exports:** Excel, and drill-through to the source rows.

See the [KJUB help](resource/doc/kjub-help/README.md).

**AI assistants (MCP).** Two MCP servers, `/mcp/kjub` and `/mcp/etl`:

- **On KJUB:** an assistant lists and describes cubes, reads values and runs Views. With the right role it also
  creates Views and dynamic elements, and can undo what it changed.
- **On ETL:** it helps designers build and run projects.

It reads only what the signed-in user may read. Setup for Claude Desktop, Claude Code and Open WebUI:
[AI assistants](resource/doc/kjub-help/ai-assistants.md).

**APIs.** REST APIs for ETL and OLAP, described by OpenAPI ([api.md](resource/doc/api.md)). There is also a client
API for spreadsheet connectors.

**Access.** Sign-in through Keycloak, which ships preconfigured, or your own OpenID Connect provider. Access is set
per area with roles, and groups can be restricted to parts of a dimension.

## How it fits together

```
browser ─┐
AI (MCP) ┼─► colibri (Java 25, Quarkus) ──► PostgreSQL      projects, Views, users, drill-through data
API     ─┘        │                     ──► fluxolap        the cubes (container "olap", REST on the internal network)
                  └─ sign-in ──────────────► Keycloak (OIDC)
```

| Module | What |
|---|---|
| `etlcore`, `etlcomponents` | the ETL engine and its components (plain Java, no framework) |
| `colibriweb` | the web application: UI, REST APIs, MCP servers (Quarkus, JSF/PrimeFaces) |
| `joc` (submodule) | Java OLAP Connectivity: the OLAP API and its drivers (fluxolap, Palo, XMLA), like JDBC for OLAP |

## Documentation

- [Quick start](resource/doc/quickstart.md), [Setting up a server](resource/doc/server-setup.md),
  [Deployment](resource/doc/deployment.md), [Administration](resource/doc/administration.md)
- Help for users: [KJUB](resource/doc/kjub-help/README.md), [ETL components](resource/doc/etl-components/README.md)
- For developers: [Building and running locally](resource/doc/development.md), the architecture documents
  ([index](resource/doc/README.md))

The same documents are served by every colibri installation under `/docs/`.
Paths under `resource/doc-internal/` in the documents and code comments name the maintainers' internal plans and
records; they are not part of this repository.

## Where it comes from

colibri's ETL core has been in production for 20 years: it started in the mid-2000s as Jedox's open-source ETL
server, later Jedox Integrator. colibri itself, built on that core with its own generic user interface, started in
2016; KJUB followed. Its OLAP API comes from Jedox's palojlib, which Jedox
relicensed under the LGPL. fluxolap is a reimplementation of the Palo OLAP engine from scratch. In 2026 the application was modernised: Java 25,
Quarkus, a new OLAP engine, REST APIs and MCP. Who contributed: [CONTRIBUTORS.md](CONTRIBUTORS.md).

## License

colibri is free software under the **GNU General Public License, version 2** ([LICENSE](LICENSE)). The JOC modules are
under the LGPL 2.1 or later, or MIT/Apache-2.0. Third-party parts and their licences are listed in [NOTICE](NOTICE).
How to contribute: [CONTRIBUTING.md](CONTRIBUTING.md).
