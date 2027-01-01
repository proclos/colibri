# Development

**Living document.** How to build and run colibri locally. Deployment to a server is in [`deployment.md`](deployment.md).

## 1. Prerequisites

- JDK 25, Maven.
- Rust with cargo, only for a tree with the embedded OLAP engine (a public build, `-Dpublic`, needs none): the `joc-flux-embedded` module builds its native library with cargo during the Maven build
  (`-DskipNativeBuild=true` skips that step when the library is already built).
- `python3` (standard library only): with `-Dconnector.skip=false`, colibriweb's build packs the LibreOffice connector
  from `native/fluxolap/clients/libreoffice` (execution `build-libreoffice-connector`), which the account panel then
  offers for download. Off by default since 2026-11-09 (not in active work): without it the panel shows no download link.
- The submodules: `git submodule update --init --recursive`. `joc` holds the OLAP API and drivers and is part of the
  Maven build, so the build needs it; the full tree also has `native/fluxolap`.
- A PostgreSQL server and a Keycloak realm (§3).

## 2. Build and run

```sh
mvn install            # all modules, from the repository root
cd colibriweb
mvn quarkus:dev        # http://localhost:8000
```

Started in `colibriweb`, dev mode takes the other modules from the local Maven repository: after a change in `etlcore`,
`etlcomponents` or `joc`, run `mvn install` again, or start it from the repository root with
`mvn -pl colibriweb -am compile io.quarkus:quarkus-maven-plugin:<quarkus.version of the pom>:dev`.

**A private part.** The Maven profile `ticketing` adds a private part where `colibriweb/src/ticketing` exists; this
tree has none. Core code reaches such a part only through `com.proclos.colibriweb.extension`
(`colibriweb-architecture.md` §2.4). `mvn test -Dpublic` in `colibriweb` builds without it and without the embedded
OLAP engine (next paragraph), as CI does.

**The embedded OLAP engine.** `joc-flux-embedded` (fluxolap in process, the premium edition's engine) is built in
by the Maven profile `flux-embedded`, in the root `pom.xml` (the module) and in `colibriweb/pom.xml` (the driver
dependency, `fluxoterm` for the image, and the tests that need the engine in process, `colibriweb/src/flux-embedded-test`).
Like `ticketing`, it is active wherever the module is there, unless the build is the public one (`-Dpublic`). Without
it, OLAP connections without a type of their own go to a fluxolap server (`flux-http`). Tests in `src/test` must
pass both ways. Background: `resource/doc-internal/plans/olap-public-engine.md`.


**Tests of the ETL engine and its components.** `etlcore/src/test` holds unit tests, `etlcomponents/src/test` tests that run
whole ETL projects, both part of every build: `mvn test -pl etlcomponents -am` takes about 15 seconds. A component test
writes its project as XML and lets the real engine run it, with colibri's registry and XSD checks but without the
application; the engine's own tables are in H2 instead of PostgreSQL. `TestProject` is the helper, `TestProjectTest` shows
its use:

```java
TestProject p = new TestProject("my-test", table("Sales", "k|Jan", "x|1"), "<transform …>…</transform>");
p.assertRows("transforms.ByMonth", "k|m|v", "x|Jan|1");   // the columns' names, then the rows
p.run("loads.Load");                                       // fails the test if the run has errors
String reason = p.fails("loads.Broken");                   // fails the test if the run has none
List<String> warnings = p.warnings("transforms.ByMonth");
```

As in colibri, an error in a run's log makes the run fail; `ExecutionLog.counting` switches that off, to test that the
engine itself fails the run (`FailedRunTest`). Tests against a database server are tagged `databases`; they start MySQL and
MariaDB in throwaway containers and run only with `mvn test -pl etlcomponents -am -Pdatabase-tests`. SQL Server is
among them only with `ACCEPT_EULA=Y` in the environment: who sets it accepts Microsoft's licence of the container image. What needs OLAP, PostgreSQL or a component
that lives in `colibriweb` is an application test (next paragraph).

**Every component type has a test, or a reason why not.** `colibriweb/src/test/resources/component-tests.txt` has a line for each
registered type: `functions/Map = FunctionsTest`, or `connections/Oracle - no driver shipped, no server to test with`.
`ComponentTestsTest`, one of the unit tests, compares it with the registries (`component.xml`) and with the tests: it fails for a type
without a line, a line without a type, and a named test that doesn't use the type. So a new component comes with its test and its line.

**Tests that start the application.** A plain `mvn test` starts no server. The tests tagged `application`
(`colibriweb/src/test/java/com/proclos/colibriweb/application`) start colibri on an empty PostgreSQL with a fluxolap
server, both throwaway containers, so podman or docker is needed, but no Keycloak: the tests sign their own tokens. They
check that every migration runs, that every endpoint refuses who may not use it, they run ETL projects and the sample
projects from end to end, and the API test scripts (`api.md` §1; these need `python3`). They run on their own, in about a
minute and a half:

```bash
mvn test -pl colibriweb -am -Papplication-tests -DforkCount=4 -DreuseForks=true \
    -Dtest='Application*Test' -Dsurefire.failIfNoSpecifiedTests=false
```

**Tests in a browser.** The tests tagged `browser` (`ApplicationKjubTest`) use KJUB's project page of the same throwaway
installation with Playwright, whose Firefox the first run downloads to `~/.cache/ms-playwright`; a stand-in answers the web
login. They are in no pipeline: run them after a change to that page and before a release, in about a minute:

```bash
mvn test -pl colibriweb -am -Pbrowser-tests -Dtest=ApplicationKjubTest -Dsurefire.failIfNoSpecifiedTests=false
```

Dev mode's working directory is `colibriweb/`; relative paths in `%dev.` properties are resolved
against it.

Dev mode hot-swaps changed method bodies (`quarkus.live-reload.instrumentation=true`) and restarts the
application for structural changes and for changes to `application.properties`. A new resource file may need a
restart of dev mode itself.

- **Maven and dev mode don't mix:** a `mvn compile`, `test` or `install` of colibriweb while dev mode runs
  writes to the same `target/` and confuses both. Stop dev mode first.
- **One dev mode at a time:** check `ss -ltnp | grep :8000` before starting one. A second `mvn quarkus:dev` moves
  its debug port on its own (a warning, "Changed debug port to … because of a port conflict"), its start fails with
  "Port 8000 seems to be in use by another process", and it keeps running: on every file change it compiles into the
  same `target/` and breaks the other one's restarts. Quarkus has no setting that ends dev mode there; stop it.
- **The IDE's own build:** VS Code's Java extension (and Eclipse) compile into `target/classes` too. A Maven
  build running at the same time can then package a jar with classes missing (seen with `etlcomponents`:
  colibriweb no longer compiled against it). Either let the IDE use its own output folder or turn its automatic
  build off while Maven runs; a plain rerun of the Maven build repairs the jar.
- **A second checkout** (`git worktree add`, for trying an upgrade beside the working tree) builds with
  `mvn install -DskipNativeBuild=true -Drust.dir=<main tree>/joc-flux-embedded/rust`: the native fluxolap library (like
  the LibreOffice connector, which is off by default) needs the submodules, which a new worktree lacks
  (`-DskipNativeBuild=true` with `-Drust.dir` takes the library the main tree has built instead of running cargo; or add
  the submodules as worktrees of theirs at the pinned commits, `git -C joc worktree add <dir>/joc <commit>`, likewise
  `native/fluxolap`). The git-commit-id plugin uses the git command since 2026-11-17 (`useNativeGit`), which reads a
  worktree; before, it needed `-Dmaven.gitcommitid.skip=true` there.
  `-Ddocsite.skip=true` leaves out the documentation site.
- **An XMLA test server** for the XMLA driver's and library's tests: eMondrian Community's image with its FoodMart
  sample, rootless podman, nothing else of its stack needed:
  `podman run -d --name emondrian -p 127.0.0.1:18080:8080 -v <datasources.xml>:/usr/local/tomcat/webapps/emondrian/WEB-INF/datasources.xml:ro,Z -v <schema dir>:/usr/local/tomcat/webapps/emondrian/WEB-INF/schema:ro,Z docker.io/emondrian/emondrian:<version>`
  with a `datasources.xml` that lists only the FoodMart catalog (from the eMondrian Community repository), then the
  tests with `XMLA_TEST_URL=http://127.0.0.1:18080/emondrian/xmla`.
- **The second XMLA server**, Eclipse Daanse, for `XmlaDaanseTest`: a PostgreSQL container seeded with
  `colibriweb/src/test/resources/xmla/daanse/init.sql` and `eclipsedaanse/daanse-pivot-postgres` serving
  `catalog.xmi` from the same folder, both on one podman network:
  `podman network create daanse`,
  `podman run -d --name daanse-db --network daanse -e POSTGRES_DB=demo -e POSTGRES_USER=daanse -e POSTGRES_PASSWORD=secret -v <init.sql>:/docker-entrypoint-initdb.d/init.sql:ro,Z docker.io/library/postgres:17-alpine`,
  `podman run -d --name daanse --network daanse -p 127.0.0.1:18081:8080 -v <folder with catalog.xmi>:/app/catalog:ro,Z -e DAANSE_JDBC_HOST=daanse-db -e DAANSE_JDBC_DBNAME=demo -e DAANSE_JDBC_USER=daanse -e DAANSE_JDBC_PASSWORD=secret docker.io/eclipsedaanse/daanse-pivot-postgres:snapshot`,
  then `XMLA_DAANSE_URL=http://127.0.0.1:18081/xmla` (`XMLA_LARGE=1` adds `XmlaLargeTest`, cube `Big` with 10^6 cells:
  several minutes). A catalog error shows in the container's log only (the server
  then answers with an empty catalog list). The Palo tests likewise take `PALO_TEST_HOST` and `PALO_TEST_PORT`.
- **OLAP drivers are found, not wired** (JOC, `resource/doc-internal/plans/olap-connector-spi.md`): colibriweb has
  `joc-flux-embedded` as a `runtime` dependency, and `JocDriverManager` finds its driver by `ServiceLoader` on first
  OLAP use (log line `OLAP drivers found: [flux]`). Main code can't import a driver class; tests can, and a test may
  also register a driver by hand (`JocDriverManager.register`).
- **Dev mode resolves dev-only artifacts** the packaged build doesn't need (for example the Grafana LGTM dev
  service's jar, although `quarkus.devservices.enabled=false` keeps its container off), so the first start after
  a Quarkus update needs the Maven repository online (no `-o`).


## 3. Local configuration

There is one configuration file, `colibriweb/src/main/resources/application.properties`. Lines with the `%dev.`
prefix apply to dev mode only.

**Secrets** go into `colibriweb/.env` (not in the repository): copy `.env.example` and fill it in. Dev mode
and tests load it from the working directory.

| Variable | For |
|---|---|
| `COLIBRI_PG_PASSWORD` | the application database |
| `QUARKUS_OIDC_API_CREDENTIALS_SECRET` | the `api` OIDC tenant's client secret |
| `QUARKUS_MAILER_PASSWORD` | mail |
| `COLIBRI_ETL_ENCRYPTION_PASSWORD` | encrypted values in ETL projects |
| `COLIBRI_REPOSITORY_PASSWORD` | only `buildDockerImage.sh` (image registry) |

What dev mode expects on this machine:

| Service | Dev setting |
|---|---|
| PostgreSQL | `localhost:5433`, database `qolibri`, user `postgres` (`colibri.pg.*`) |
| Keycloak, browser login | `http://localhost:51521/realms/oidc-auth-test`, client `web-client` (`%dev.quarkus.oidc.*`) |
| Keycloak, REST APIs | the `api` tenant: the browser login's realm and client, unless `%dev.quarkus.oidc.api.*` names another |
| OLAP backend | fluxolap embedded (`colibri.olap.connectionType` empty means `flux` when the embedded driver is built), data in `~/.colibri/fluxolap`; `flux-http` uses a fluxolap server at `colibri.olap.host`/`port` instead (`localhost:7777` in dev) (its driver's tests: `FLUXOLAP_SERVER=<native/fluxolap/target/release/fluxolap>`) |

Quarkus Dev Services are switched off: nothing is started in containers automatically.

## 4. Calling the REST APIs

`/api/etl/*` and `/api/olap/*` take a bearer token of the `api` tenant's realm, with an ETL role or a KJUB role
([`colibriweb-architecture.md` §3.9](colibriweb-architecture.md#39-authentication-and-path-policies)). A caller needs the token
URL, the client and its secret, or a user.

```sh
TOKEN=$(curl -s -X POST "$OLAP_API_TOKEN_URL" \
  -d grant_type=client_credentials \
  -d client_id="$OLAP_API_CLIENT_ID" \
  -d client_secret="$OLAP_API_CLIENT_SECRET" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')

curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8000/api/olap/dashboards
```

The OpenAPI description is at `/q/openapi`, Swagger UI at `/q/swagger-ui` (behind the web login since 2026-11-20).

## 5. Tracing locally

Trace export is off by default. With a local Jaeger (OTLP on `localhost:4317`), start dev mode with the
`jaeger` profile: `mvn quarkus:dev -Dquarkus.profile=jaeger`. What is traced: [`observability.md` §5](observability.md#5-traces).

## 6. Documentation in the repository

- [`resource/doc/README.md`](README.md) is the index.
- The architecture docs are living documents: a commit that changes code they describe updates them in the
  same commit. `git config core.hooksPath .githooks` enables a non-blocking reminder for that.
- The running application shows the documentation as two sites: the help at `/docs/index.html` (every
  signed-in user; the help icons of the panels link into it) and the architecture documents at
  `/docs/architecture/index.html` (`etladmin`; linked from ETL → Admin → Info). A private part may add a help
  site of its own.

**The documentation sites.** All are static sites built from `resource/doc` with
[Zensical](https://zensical.org), a static site generator: navigation, search and rendered diagrams.

| Site | Sources in `resource/doc` | Configuration, with the navigation |
|---|---|---|
| help, `/docs/` | `help.md` (the start page), `etl-components/`, `kjub-help/` | `resource/zensical-help.toml` |
| architecture, `/docs/architecture/` | the documents at the top level, except `help.md` | `resource/zensical.toml` |

They are separate sites because a site's navigation and search cover all its pages, and they have different
readers. A private part may bring help sites of its own, for a scope that is not enabled on every deployment: a
folder and a configuration in its `doc/sites/`, and an entry `folder:scope` in its `colibri.help.scope-sites`. The
image always ships them, and where the scope is off `HelpSites` answers 404 below the site's path, so none of its
pages shows up in the help's navigation or search there. A site is built from
one folder, so the build script first copies each site's documents into `resource/doc-build/<site>` (not in
the repository). The configurations share their theme settings; a change to them goes into every site's file.

| What | Where |
|---|---|
| Pinned version | `resource/doc-site-requirements.txt` |
| Build script | `scripts/build-doc-site.sh`, writes `resource/doc-site` (not in the repository) |
| Maven | `colibriweb` runs the script in `generate-resources` and ships the result at `/docs/` |

Install Zensical once per machine:

```sh
python3 -m pip install --user -r resource/doc-site-requirements.txt
```

- **Without Zensical** the Maven build still works: a placeholder page is shipped at `/docs/` and a warning is
  printed. `-Ddocsite.mode=require` makes that an error; `-Ddocsite.skip=true` skips the step.
- **The build is strict:** a broken link or anchor in a document fails it.
- **While writing:** run `scripts/build-doc-site.sh` and open `resource/doc-site/index.html`; the running
  application in dev mode serves the new build at once. (`zensical serve` works on the copies in
  `resource/doc-build`, not on the sources.)
- **A new document** needs an entry in the `nav` of its site's configuration; a new folder of the help also
  needs to be copied in `scripts/build-doc-site.sh`.
- **Help topics:** a panel's help icon is `<colibri:helpLink topic="..."/>`. The topic id is listed in
  `colibriweb/src/main/resources/help-topics.properties` with the page that holds its section (a private part
  lists its own topics in its `help-topics-extension.properties`), and the
  section's heading carries the id as anchor (`## Title {#topic-id}`). `HelpTopicsTest` fails when a template
  names an unlisted topic or a listed topic has no section.
- **Page width:** the theme caps the page at 61rem; `resource/doc/stylesheets/extra.css` raises that to 90rem,
  so that the content column grows on wide screens.
- **Markdown:** a list needs an empty line before it, otherwise it is rendered as running text.
- **Nothing is loaded from outside:** web fonts are off, and the diagrams use the application's own Mermaid
  (`/js/mermaid.min.js`). That is Mermaid 12, whose default theme colours every node itself and ignores the
  site's colour scheme; `resource/doc/javascripts/mermaid-theme.js` switches it to the classic theme, so
  that the diagrams follow the light and the dark scheme.

## 7. Reproducing restart-only bugs

A dev-mode live restart fires `ShutdownEvent` and builds a new application classloader, but keeps the JVM and
the base classloader (dependency jars) alive. Code written for "shutdown = process exit" can break there.

To reproduce such a bug, force real restarts in a loop, for example by adding a numbered `static final` field to
a resource class each cycle, and exercise the suspect path after each one. A handful of restarts may not be
enough: one crash took 10 cycles to show. Two real cases: `resource/doc-internal/fixes/dev-mode-restart-crashes.md`.
