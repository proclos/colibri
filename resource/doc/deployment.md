# Deployment

How colibri is built into a container image and run on a server. This is the deployment reference: when a
deployment fact changes (image, mounts, configuration, pipeline), change it here.

Scope: the `colibriweb` application container. The database, Keycloak and the reverse proxy are separate
services; this document only states what colibri needs from them.

Facts that are not recorded in this repository yet are listed in [Not documented yet](#12-not-documented-yet), not
guessed. A new server: [`server-setup.md`](server-setup.md).

## 1. Overview

```
build
   └─ mvn package (a public build: mvn -Dpublic package), then docker build in colibriweb  → the image

server
   └─ container from that image
        ├─ the environment's settings                   environment variables, a mounted application.properties, or both (§3)
        ├─ /opt/colibri/flux-data                       mounted: fluxolap's persistent data (full build)
        └─ /opt/colibri/vpn                             mounted, optional: OpenVPN configs

public installation (server-setup.md)
   ├─ colibri from a public build (mvn -Dpublic): no embedded OLAP engine
   └─ olap: the fluxolap server, image ghcr.io/vherolf/fluxolap:<version>, /opt/colibri/flux-data mounted there;
            no published port, network olap with colibri only; colibri reaches it as olap:7777 (flux-http)
```


## 2. Build

### 2.1 The image

```sh
mvn -B package -DskipTests            # a public build: mvn -B -Dpublic package -DskipTests
docker build -t colibri:<version> colibriweb
```

The documentation sites at `/docs/` are built in the same Maven run with Zensical
([`development.md` §6](development.md#6-documentation-in-the-repository)): install it on the build machine
(`python3 -m pip install --user -r resource/doc-site-requirements.txt`), else the image ships a placeholder page
and the build log says so.

`colibriweb/Dockerfile`:

- Base image `eclipse-temurin:25-jdk` with Ubuntu's current package updates (`apt-get upgrade`), plus `unzip`, `zip`,
  `curl` and `openvpn` (for tunnels to remote networks, §4.1). A cached layer keeps the packages of an
  earlier build: `--pull --build-arg PACKAGES_AS_OF=<date>` with a new date renews them.
- The Quarkus application (`target/quarkus-app`) in `/opt/colibri/app`, started by `/entrypoint.sh` with
  `java ${JAVA_OPTS} -jar /opt/colibri/app/quarkus-run.jar`.
- `fluxoterm` in `/usr/local/bin`, the terminal client for fluxolap's REST API (see §4.3), in the full build only:
  the profile `flux-embedded` puts it into `target/docker`, and the `Dockerfile` installs it only if it is there. A
  public build's image has none; its OLAP server's image has one.
- Exposes port **8000**.
- **Processor:** the release workflow builds the public image for x86-64 and arm64 under the same tags; Docker takes the
  one of its machine. A build of your own is for the machine it runs on (`docker build --platform linux/arm64` for another
  one): the application itself is the same for both. The OLAP server's image
  `ghcr.io/vherolf/fluxolap` has both as well since v5.1.0 (before: x86-64 only). The embedded engine
  exists for both as well, in the subscription's driver of a release (§10); a local full build has x86-64 only.

Environment variables set by the image:

| Variable | Value | Meaning |
|---|---|---|
| `QUARKUS_CONFIG_LOCATIONS` | `file:/opt/colibri/config/application.properties` | the configuration file, if one is mounted; the entrypoint unsets it when there is none |
| `APP_CONFIG_FILE` | `/opt/colibri/config/application.properties` | checked by the entrypoint; without the file: §3.4 |
| `COLIBRI_CONFIG_DIR` | `/opt/colibri/config` | |
| `COLIBRI_FLUX_DATA_DIR` | `/opt/colibri/flux-data` | default of `colibri.flux.data-dir` |
| `COLIBRI_VPN_DIR` | `/opt/colibri/vpn` | OpenVPN configs |

Set by the operator: `COLIBRI_RUN_AS`, the user colibri runs as (§4.6).

## 3. Configuration

colibri has built-in defaults. An installation overrides them with a configuration file of its own, with environment
variables, or with both:

| | Where | Overrides |
|---|---|---|
| **Built-in defaults** | inside the image, the same for every installation (in the source: `colibriweb/src/main/resources/application.properties`; a private part may add defaults of its own, which that file overrides) | – |
| **Environment variables**, optional (§3.4) | set on the container | the built-in defaults |
| **The installation's file**, optional | on the host, mounted into the container as `/opt/colibri/config/application.properties` | the built-in defaults and the environment variables |

The installation's file has the same name as the built-in one but doesn't replace it: it holds only the settings that differ,
and every setting it leaves out comes from a variable or keeps its default. **Where both
set the same setting, the file wins**: to change such a setting by a variable, remove it from the file.

An installation puts its own values into the file, into variables, or into both; the examples in these documents write
`colibri.pg.host`, which as a variable is `COLIBRI_PG_HOST`. To start, the container needs at least one of the two: the file, or
the variable `COLIBRI_PG_HOST`. Variables alone are the simplest for a new installation (the quick start and the Kubernetes manifest do it);
a file is easier to read when an installation sets many values.

Only run-time properties can be set this way. A Quarkus property that is fixed at build time
(for example `quarkus.otel.traces.exporter`) has the value it had when the image was built, whatever the
file or a variable says. Check a property's phase before relying on it (§3.3).

Lines with the `%dev.` prefix in the built-in file apply to local development only and have no effect in
the container.

### 3.1 The settings

In the file or as variables. Only what differs from the built-in default has to be set.

| Area | Properties | Built-in default |
|---|---|---|
| Database | `colibri.pg.host`, `colibri.pg.port`, `colibri.pg.user`, `colibri.pg.password`, `colibri.pg.dbname` | in the image `localhost`, `5432`, `postgres`, `${COLIBRI_PG_PASSWORD}`, `colibri` (port and name since 2026-12-29; in dev mode `5433`, `qolibri`) |
| Login (web) | `quarkus.oidc.auth-server-url`, `quarkus.oidc.client-id`, `quarkus.oidc.credentials.secret` | since 2026-12-09 the bundled Keycloak (§5.1): `http://keycloak:8080/auth/realms/colibri`, client `colibri`; secret `${QUARKUS_OIDC_CREDENTIALS_SECRET}` |
| Login (REST API) | `quarkus.oidc.api.auth-server-url`, `quarkus.oidc.api.client-id`, `quarkus.oidc.api.credentials.secret` | the web login's realm and client; secret `${QUARKUS_OIDC_API_CREDENTIALS_SECRET}` |
| ETL secrets | `colibri.etl.encryption.password` | `${COLIBRI_ETL_ENCRYPTION_PASSWORD}`: the key for stored connection passwords and encrypted variables. Without it nothing secret can be saved or read; keep a copy apart from the database backup, the values can't be recovered without it |
| Mail | `quarkus.mailer.*`, `colibri.mail.notifications` | no mail server and no sender: set `quarkus.mailer.host`, `quarkus.mailer.from` and the login (`quarkus.mailer.username`, the password from `QUARKUS_MAILER_PASSWORD`); port 587 with STARTTLS; notifications off |
| OLAP backend | `colibri.olap.connectionType` (`flux`, `flux-http` or `palo`; `legacy` is the former name of `palo`) | empty since 2026-12-09: `flux` where the embedded engine is part of the build, else `flux-http` (a fluxolap server at `colibri.olap.host`/`port`) |
| OLAP server (`flux-http`, and the Palo fallback) | `colibri.olap.host`, `colibri.olap.port`; for Palo also `colibri.olap.user`, `colibri.olap.password`, `colibri.olap.shared` | in the image `/opt/colibri/shared:/shared` for `colibri.olap.shared`; host and port `olap:7777` since 2026-12-09, the fluxolap server of the compose template (dev: `localhost:7777`); the embedded engine reads neither |
| fluxolap | `colibri.flux.data-dir`, `colibri.flux.preload`, `colibri.flux.splash-limit`, `colibri.flux.cube-cursor`, `colibri.flux.api-port` | `/opt/colibri/flux-data`, the cube cursor on, rest blank; a blank `colibri.flux.preload` uses `colibri.olap.preload` |
| API data read limits | `colibri.api.limits.inlineRows`, `.viewRows`, `.browseElements`, `.selectedElements` ([`api.md`](api.md) §5) | `10000`, `10000`, `5000`, `100000` |
| OLAP read time limits | `colibri.olap.read.timeout` (KJUB views, dashboards), `colibri.olap.api.read.timeout` (`/api/olap/data/*`, `/api/client/v1`): a duration (`120s`, `2m`, `PT2M`), `0` = none | `120s`, `240s`; a stopped read shows a message in place of the data, the APIs answer 503; ETL reads have no limit |
| External OLAP servers in KJUB | `colibri.olap.external.idle-close`: seconds a connection to an external OLAP server (`Palo`, `OlapXmla`, `Lucanet`) stays open after the last page using it was left (colibriweb-architecture §3.5) | `120` |
| OLAP virtual elements | `colibri.olap.virtual-elements`: dynamic elements with SUM summed by fluxolap in the read (colibriweb-architecture §3.5) | `true`; `false` puts every query back on the Java calculation (fewer rows of zeros suppressed, slower) |
| OLAP database transfer | `colibri.olap.transfer.name` (this installation's name in its catalog); as a target `colibri.olap.transfer.source.url`, `.source.name`, `.source.user`, `.source.password` (`${COLIBRI_OLAP_TRANSFER_PASSWORD}`), `colibri.olap.transfer.cooldown` | name: the host name; no source (blank URL); cooldown `1h`. The source user needs `viewadmin` on the source; the login uses this installation's own `quarkus.oidc.api.*` (the shared Keycloak client). Needs the embedded engine (colibri subscription) on both installations. `olap-copies.md`, `colibriweb-architecture.md` §3.14 |
| Client API (access tokens, `/api/client` for spreadsheet connectors) | `colibri.client-api.enabled` | `false`: no access tokens, `/api/client` answers 404 |
| MCP servers for AI clients (`/mcp/kjub`, `/mcp/etl`) | `colibri.mcp.enabled`; the login uses the API realm (`quarkus.oidc.mcp.*` follows `quarkus.oidc.api.*`); a Keycloak client for MCP clients in that realm (§5.1) | `false`: every tool answers that the servers are switched off |
| AI model for colibri features that ask one (meaning suggestions in the DimensionLoad editor) | `colibri.ai.endpoint` (an OpenAI-compatible chat-completions base URL, e.g. `http://ollama:11434/v1`), `colibri.ai.model`, `colibri.ai.api-key` (where the endpoint needs one; `COLIBRI_AI_API_KEY` in `.env`), `colibri.ai.timeout` (seconds, 180) | empty: no model, the editor offers no suggestions. Element names and attributes go to that endpoint, never cell values |
| Login diagnosis | `colibri.security.log-tokens` | `false`; `true` writes, at every user sync (a web session's start, each REST call), the roles colibri read and the decoded ID and access tokens to the log, at WARN, category `OidcTokenLog`. Signatures are left out, so the log holds no usable token, but it does hold personal data: switch it off again afterwards. Needs a restart. |
| ETL directories | `colibri.etl.datadir` (files ETL components read and write by relative path, and the ETL API's files), `colibri.etl.configdir` | in the image (profile `prod`) since 2026-12-13 its mounts `/opt/colibri/etldata` and `/opt/colibri/config` (§4); before, `WEB-INF/data/files` and `WEB-INF/config` inside the container, lost at its next recreation, unless the configuration set them |
| ETL: files by URL and SFTP | `colibri.settings.connections.connectTimeout` (seconds until the server has accepted the connection; for SFTP also until the login is through), `colibri.settings.connections.readTimeout` (files by URL: seconds without any data) | `30`, `600`; `0` = no limit |
| Scheduled jobs and services | `colibri.etl.cron.enabled` | `true`; `false` starts none of them, for an instance on a copy of another installation's database (e.g. the dry run of a project merge); a schedule saved meanwhile (job editor, ETL API) is stored but takes effect only at a start with `true`. A service started by hand still restarts itself after each run |
| Undo of users' changes ([`colibriweb-architecture.md`](colibriweb-architecture.md) §3.19) | `colibri.undo.days` (how long changes are kept), `colibri.undo.max-changes` (how many of each user) | `30`, `200`; each keeps the object's former state in the database (tables `objectchange`, `objectchangeitem`) |
| Scopes | `colibri.scopes.enabled` | every scope of the build (`etl,kjub`); a scope counts only where the build has its files |


The secrets appear in the built-in file as `${...}` placeholders for environment variables of the container (a mounted
file can also hold them as literal values): `COLIBRI_PG_PASSWORD`,
`QUARKUS_OIDC_CREDENTIALS_SECRET`, `QUARKUS_OIDC_API_CREDENTIALS_SECRET` (the compose template fills both from
`COLIBRI_OIDC_SECRET`), `QUARKUS_MAILER_PASSWORD`, `COLIBRI_ETL_ENCRYPTION_PASSWORD`,
`COLIBRI_OLAP_TRANSFER_PASSWORD`. On a server they are in `.env` next to the compose file, and the compose file must also
name each one under the service's `environment:`: a variable that is only in `.env` doesn't reach the container.
`colibriweb/.env` is for local development only; it is not part of the image.

### 3.2 Reverse proxy

The application listens on `0.0.0.0:8000` (plain HTTP) and expects a reverse proxy (nginx) in front that
terminates TLS. It trusts `X-Forwarded-Proto` and `X-Forwarded-Host`
(`quarkus.http.proxy.proxy-address-forwarding=true`), so the proxy must set them; otherwise the login
redirect is built with `http://`.

**Templates for nginx**, in `resource/admin/server-setup/nginx/`: the site `colibri` and its snippet
`colibri-security-headers.conf`, with TLS settings, security headers, caching and compression of static files, CORS for one
other site, and the renewal of a Let's Encrypt certificate. [`server-setup.md` §8](server-setup.md#8-nginx) installs them.

The least that works, for a certificate you already have, with colibri published on `127.0.0.1:9997` and the bundled
Keycloak on `127.0.0.1:9180` as in the compose template:

```nginx
server {
    listen 80;
    server_name bi.example.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl;
    server_name bi.example.com;
    ssl_certificate     /etc/ssl/bi.example.com/fullchain.pem;
    ssl_certificate_key /etc/ssl/bi.example.com/privkey.pem;

    client_max_body_size 500M;              # project files and backups; nginx's default is 1 MB

    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-For $remote_addr;   # not $proxy_add_x_forwarded_for: a client could then forge its address
    proxy_read_timeout 900s;                # long reads and exports; the default is 60 s
    proxy_send_timeout 900s;
    proxy_buffer_size 16k;                  # the login's cookies are large: "upstream sent too big header" otherwise
    proxy_buffers 8 16k;

    location /auth/ {                       # the bundled Keycloak; leave it out with one of your own
        proxy_pass http://127.0.0.1:9180;
    }

    location / {
        proxy_pass http://127.0.0.1:9997;
        proxy_cookie_flags ~ secure;
    }
}
```

Another proxy needs the same: the three `X-Forwarded-` headers, the original host, body size, timeouts and header buffers.

### 3.3 Checking a property's phase

Every Quarkus property has a phase. `RUN_TIME` properties can be set in a mounted file or as an environment
variable. `BUILD_TIME` and `BUILD_AND_RUN_TIME_FIXED` properties are resolved once, when the image is built, from
the built-in file; nothing set later changes them. The `quarkus.otel.*` block and
`quarkus.datasource.jdbc.telemetry` are of the second kind. The `colibri.*` properties are read at run time.

Each Quarkus extension jar carries a machine-readable configuration model (one JSON object per line):

```sh
unzip -p <extension>.jar META-INF/quarkus-config-doc/quarkus-config-model.json | grep -A3 '"your.property.name"'
```

The `"phase"` field of the enclosing object gives the answer. Quarkus also logs a warning at start-up when a
build-time-fixed property's run-time value differs from the built-in one; search the start-up log for
`build time`.


### 3.4 Environment variables

Every run-time setting can be an environment variable of the container, so no file is needed.
It applies unless the installation's file sets the same setting (§3), so both can be used together. The name: capital letters, and an underscore for
every character that is neither a letter nor a digit (`colibri.pg.host` → `COLIBRI_PG_HOST`, `colibri.flux.data-dir` →
`COLIBRI_FLUX_DATA_DIR`, `colibri.olap.connectionType` → `COLIBRI_OLAP_CONNECTIONTYPE`).

Without the file, `COLIBRI_PG_HOST` must be set; the entrypoint otherwise stops with "No configuration", so that a
forgotten mount is noticed. It also stops if the path is a directory: Docker creates one when the file to mount
doesn't exist.

What an installation usually sets:

| Variable | |
|---|---|
| `COLIBRI_PG_HOST`, `COLIBRI_PG_USER`, `COLIBRI_PG_PASSWORD` | the database; `COLIBRI_PG_PORT` and `COLIBRI_PG_DBNAME` where they aren't `5432` and `colibri` |
| `QUARKUS_OIDC_CREDENTIALS_SECRET`, `QUARKUS_OIDC_API_CREDENTIALS_SECRET` | the login's secrets; with a Keycloak of your own also `QUARKUS_OIDC_AUTH_SERVER_URL`, `QUARKUS_OIDC_CLIENT_ID` and the same with `QUARKUS_OIDC_API_` |
| `COLIBRI_ETL_ENCRYPTION_PASSWORD` | §3.1 |
| `COLIBRI_SCOPES_ENABLED` | for example `etl,kjub` |
| `QUARKUS_MAILER_HOST`, `QUARKUS_MAILER_FROM`, `QUARKUS_MAILER_USERNAME`, `QUARKUS_MAILER_PASSWORD` | mail; without a sender a job that sends mail fails with "No mail server is set up" |
| `COLIBRI_OLAP_HOST`, `COLIBRI_OLAP_PORT` | the OLAP server, where it isn't `olap:7777` |

**On Kubernetes** ([§11](#11-kubernetes)) set `enableServiceLinks: false` in the pod: otherwise a service named, for example, `colibri-pg` sets
`COLIBRI_PG_PORT` to `tcp://…`, and colibri doesn't start.

Files such as `s3.json` or a trust store still need a mount. The quick start (`resource/admin/quickstart/docker-compose.yml`)
is an example without a file.

## 4. Mounts

| Container path | Required | Contents |
|---|---|---|
| `/opt/colibri/config/application.properties` | no | settings that aren't given as variables (§3) |
| `/opt/colibri/flux-data` | with the embedded engine | fluxolap's data (§4.2); in the free edition the OLAP server's container opens it; the template mounts it in both (§10) |
| `/opt/colibri/premium` | with a subscription | the subscription's driver, fetched by the entrypoint (§10); may be empty or missing in the free edition |
| `/opt/colibri/vpn` | no | OpenVPN configs (§4.1) |
| `/opt/colibri/jdbc-drivers` | no | JDBC drivers colibri doesn't ship, for example Oracle's (§4.4) |
| `/opt/colibri/config` | when used | further configuration files: `s3.json` (S3 access), `svg.properties`, a trust store (§4.5) |
| `/opt/colibri/etldata` | when used | `colibri.etl.datadir`: files ETL components read and write by relative path |
| `/opt/colibri/Ressourcen/Logos` | when used | logos that report templates (Jasper) load by absolute path |
| `/opt/colibri/backup`, `/opt/colibri/shared` | when used | files jobs write by absolute path; `shared` is also the directory shared with the legacy OLAP server (`colibri.olap.shared`) |

Paths that ETL components name are part of the projects, so an installation cloned from another one (§7) needs
the same mounts with the same contents.


The service in a `docker-compose.yml`, reduced to what matters here (complete, with PostgreSQL, the OLAP server and Keycloak:
`resource/admin/server-setup/docker-compose.yml`):

```yaml
services:
  colibri:
    image: colibri:<version>
    restart: unless-stopped
    stop_grace_period: 120s                 # §4.2
    ports:
      - 127.0.0.1:9997:8000                 # for the reverse proxy only
    environment:
      COLIBRI_PG_HOST: db
      COLIBRI_PG_PASSWORD: ${COLIBRI_PG_PASSWORD}
      QUARKUS_OIDC_CREDENTIALS_SECRET: ${COLIBRI_OIDC_SECRET}
      QUARKUS_OIDC_API_CREDENTIALS_SECRET: ${COLIBRI_OIDC_SECRET}
      COLIBRI_ETL_ENCRYPTION_PASSWORD: ${COLIBRI_ETL_ENCRYPTION_PASSWORD}
      COLIBRI_EDITION: public
      COLIBRI_RUN_AS: "10001:10001"         # §4.6
    volumes:
      - /opt/colibri/etldata:/opt/colibri/etldata
      - /opt/colibri/backup:/opt/colibri/backup
      # with the embedded engine:
      # - /opt/colibri/flux-data:/opt/colibri/flux-data
      # settings in a file instead of, or beside, the variables:
      # - /opt/colibri/application.properties:/opt/colibri/config/application.properties:ro
```

On a host with SELinux, add `z` to each mount's options (`:ro,z`, or `:z`). Without it the container sees an
empty directory.

### 4.1 VPN: sources in remote networks

colibri can read from and write to systems in another network, such as a customer's database server or file share,
without exposing them to the internet: the container opens an OpenVPN tunnel into that network itself. ETL
connections then name the remote hosts as if they were local, and the traffic between colibri and the source is
encrypted end to end. Nothing on the colibri host changes, and other containers on the host don't see the tunnel.

**How it works.** For every `*.conf` file in `/opt/colibri/vpn` (`COLIBRI_VPN_DIR`), the entrypoint starts an OpenVPN
client as a daemon before the application starts, with `/opt/colibri/vpn` as its working directory. The log shows
`Starting OpenVPN using config: <file>` for each one. Several files open several tunnels, for example one per remote
site.

**Setting one up:**

1. Get an OpenVPN client configuration for colibri from whoever runs the remote network's VPN server: the `.conf`
   (or `.ovpn`, renamed to `.conf`) with its certificates and keys, inline or as files beside it.
2. Put the files into the host directory mounted at `/opt/colibri/vpn` (`chmod 700`: it holds the keys). Paths in the
   configuration are relative to that directory. A user name and password go into a file named by
   `auth-user-pass <file>`, not into the configuration.
3. Give the container what OpenVPN needs to open a tunnel (`docker-compose.yml`):

   ```yaml
   cap_add:
     - NET_ADMIN
   devices:
     - /dev/net/tun
   volumes:
     - /opt/colibri/vpn:/opt/colibri/vpn
   ```

4. Restart the container and check the log for the OpenVPN line and the tunnel's state.

**Route only the remote networks.** A configuration that sends all traffic through the tunnel (`redirect-gateway`)
would also send the browser sessions, the identity provider and the OLAP server's traffic there. Ask for a
configuration that routes only the remote networks, or add `route-nopull` and one `route <network> <mask>` line per
network the ETL connections need.

**Alternatives.** The VPN can also run on the host or on a separate gateway; the container then reaches the remote
networks through the host's routes, and `vpn/` stays empty. Without a `*.conf` file nothing is started, and the
container needs neither `NET_ADMIN` nor `/dev/net/tun`.

### 4.2 fluxolap data

The embedded OLAP engine keeps its databases in `colibri.flux.data-dir`: `registry.bin.zst` plus one
`db-<id>-<name>.bin.zst` per database.

- **The directory must be a mounted volume.** Without one, the data lives in the container and is lost when
  the container is replaced.
- Data is saved when an ETL execution finishes and on shutdown, not in between. Stop the container
  gracefully so the shutdown save can run, and give it the time: Docker and Podman kill a container 10 s after
  `stop` by default, so set `stop_grace_period: 120s` on the service in `docker-compose.yml`.
- The engine runs inside the JVM process. Memory it uses is native memory, on top of the Java heap; size the
  container's memory accordingly.

**A public installation** has no embedded engine: the fluxolap server (container `olap`, `server-setup.md`) keeps
the same files in its `FLUXOLAP_DATA_DIR`, `/opt/colibri/flux-data` mounted there. The same rules hold: the mount,
`stop_grace_period`, and memory, here the server container's. colibri asks the server to save after an ETL
execution as the embedded engine does. Both read the same files, so moving an installation between the two means
moving that directory.

The server's image runs as user 10001 since fluxolap 5.0.0 (before: as root) and doesn't start if it can't write to
`flux-data`. So an installation with an older image needs one step more when the compose file changes to
`ghcr.io/vherolf/fluxolap:v5.0.0` or later:

```sh
cd /opt/colibri
docker compose stop colibri olap              # olap saves its databases
chown -R 10001:10001 /opt/colibri/flux-data
docker compose pull olap && docker compose up -d
```

Going back to 4.0.0 needs no such step: root can read the files.

**The embedded engine with a subscription** checks its licence with our licence server
([`joc-flux-embedded-architecture.md` §1.2](joc-flux-embedded-architecture.md#12-the-licence-check)):

- `COLIBRI_LICENCE_KEY` (or `colibri.flux.licence-key`) holds the installation's key, `CLB-…`. Without it, or when
  the key is refused, the embedded engine doesn't open and colibri uses the fluxolap server at
  `colibri.olap.host`/`port` (unless `colibri.olap.connectionType` is `flux`; then OLAP connections fail with the
  reason).
- `COLIBRI_LICENCE_SERVER` (or `colibri.flux.licence-server`) overrides `https://licence.proclos.com`.
- The container needs outgoing HTTPS to the licence server: at the first start, and then every few hours. A lease
  runs 14 days and is stored in `<data-dir>/.licence/`, so the engine starts and runs without the server for that
  long.
- `.licence/instance` identifies the installation. It moves with the data directory, so an installation moved to
  another host keeps its key. Two installations running from copies of one data directory are recorded on the server
  as a conflict.
- The System page shows the subscription's state (`administration.md` §4).
- How an installation is switched to the subscription and back: §10.

### 4.3 Diagnosis of the OLAP engine

Set `colibri.flux.api-port` to open fluxolap's REST API on `127.0.0.1` inside the container, then:

```sh
docker exec -it <container> fluxoterm http://127.0.0.1:<port>
```

The API has no authentication and can change data. Leave the property blank in normal operation, and never
publish the port.

In a public installation the OLAP server's container has `fluxoterm` and the API is always on:
`docker exec -it colibri-olap-1 fluxoterm http://127.0.0.1:7777`.

### 4.4 JDBC drivers colibri doesn't ship

The image contains the JDBC drivers for H2, HSQLDB, MariaDB, MySQL, PostgreSQL, SQL Server and SQLite. Drivers
whose licence doesn't allow shipping them with colibri (Oracle, Db2, MaxDB, Ingres, and any other database for the
`GenericDB` connection) are added by the administrator: obtain the driver from its vendor, under the vendor's terms,
and place its jar in the mounted directory `/opt/colibri/jdbc-drivers` (the environment variable
`COLIBRI_JDBC_DRIVERS_DIR` names it; the image sets it). colibri reads the directory when a connection opens and
again when its files change, so a new or replaced jar needs no restart. A driver its jar declares (JDBC 4, almost all
current drivers) is found by the connection's URL; an older one by the driver class the connection type names.

The log names the drivers it read (`JDBC drivers from /opt/colibri/jdbc-drivers: oracle.jdbc.OracleDriver`). A
connection whose driver is neither in colibri nor in the directory fails with "JDBC driver … not found … Place the
driver's jar in /opt/colibri/jdbc-drivers". Keep the jars with the rest of `/opt/colibri` (§9.1): a restored
installation needs them again. Some drivers need further jars (Oracle's `oraclepki.jar` for wallets, for example):
place them in the same directory.

### 4.5 Certificates of outside servers

colibri checks the certificate of an https server it connects to (file URLs, Soap, OLAP servers, `RemoteJob`)
against the certificate authorities of the image's Java. A connection's option `ssl=trust` skips the check for that
connection only; it changes nothing else. For servers whose certificates come from a company's own certificate
authority, give Java a trust store with that authority instead: a copy of the image's, with the authority added.

```sh
IMAGE=...   # the colibri image in use
podman run --rm --entrypoint cat "$IMAGE" /opt/java/openjdk/lib/security/cacerts > /opt/colibri/config/cacerts
podman run --rm -v /opt/colibri/config:/c:Z --entrypoint keytool "$IMAGE" -importcert -noprompt \
  -keystore /c/cacerts -storepass changeit -alias company-ca -file /c/company-ca.pem
```

and start the container with `JAVA_OPTS=-Djavax.net.ssl.trustStore=/opt/colibri/config/cacerts`. The copy does not
follow the image's Java updates: make it again from a new image now and then. Earlier versions read `ssl.properties`
and a `keystore` in this directory; they are no longer read and can be deleted.

### 4.6 The user colibri runs as

With `COLIBRI_RUN_AS=<uid>:<gid>` (numbers; the templates use `10001:10001`), only the entrypoint runs as root: it opens the VPN
tunnels, fetches a subscription's driver and gives that user the mounted data directories (`etldata`, `backup`, `shared`,
`premium`, and `flux-data` unless the OLAP server has it). colibri itself then runs as that user, without any privilege of
its own. Without the variable, colibri runs as root in the container, as before.

Set it wherever you can: an ETL author (role `etlmanager`) can run scripts and read and write files on the server, as far as
colibri's own user may. Give that role only to people you would also trust with a login on the server.

Switching an existing installation over:

- The user must be able to read a mounted configuration file: `chown root:10001 application.properties && chmod 640 application.properties`,
  likewise other files in `config` (`s3.json`, a trust store). The entrypoint stops with a message if it can't.
- The first start changes the owner of the files in the data directories, which takes a moment for many files. On the host they
  then belong to uid 10001; scripts there that write into these directories need root or that user.
- Other directories that projects write to by absolute path have to be writable for that user.
- A platform that forbids root altogether can start the container as `10001:10001` itself, with `HOME=/tmp`. The entrypoint then
  changes no owners (the data directories must already belong to that user) and can't open a VPN tunnel.
- A `known_hosts` file for SFTP sources belongs in `/tmp/.ssh` of the container, the user's home directory.

## 5. Other services

| Service | What colibri needs |
|---|---|
| PostgreSQL | the database of `colibri.pg.*`; the write connection (`colibri.pgw.*`) defaults to the same server and uses the databases `colibristore` and `colibridrill` |
| Keycloak | a realm with a web client and an API client (§5.1) |
| Reverse proxy | TLS termination and forwarded headers (§3.2) |
| Legacy OLAP server (Palo) | only while `colibri.olap.connectionType=palo` (or `legacy`); `colibri.olap.shared` maps the directory shared with it |

### 5.1 Keycloak

Colibri has no user management of its own for login: users, passwords and roles come from Keycloak (OIDC). How
the application uses the two clients and which paths need which role: [`colibriweb-architecture.md` §3.9](colibriweb-architecture.md#39-authentication-and-path-policies).

**The bundled Keycloak** (since 2026-12-09): the setup of [`server-setup.md`](server-setup.md) and the
[quick start](quickstart.md) run Keycloak 26 as the container `keycloak`, served under `/auth` of colibri's own host
name (nginx forwards `/auth/`). At its first start it imports `resource/admin/server-setup/keycloak/colibri-realm.json`,
with placeholders filled from its environment: the realm `colibri`, the confidential client `colibri` (PKCE S256,
redirect URIs and web origin the installation's URL, back-channel logout to colibri inside the network) with colibri's
roles as client roles, the public client `colibri-mcp`, and the user `admin` (`etladmin`, `viewadmin`, password to be
changed at the first login). colibri's built-in configuration points at it: `http://keycloak:8080/auth/realms/colibri`,
client `colibri`, for the web login, the API and MCP alike; one secret (`COLIBRI_OIDC_SECRET`) serves both tenants.
Keycloak issues tokens under its public URL (`KC_HOSTNAME`) while colibri talks to it inside
(`KC_HOSTNAME_BACKCHANNEL_DYNAMIC`); MCP clients get the public URL from
`QUARKUS_OIDC_MCP_RESOURCE_METADATA_AUTHORIZATION_SERVER`. `BundledRealmRolesTest` checks that the realm's roles are
colibri's. An installation with a Keycloak of its own sets the URLs and client ids in its configuration
([`server-setup.md` §10.2](server-setup.md#102-a-keycloak-of-your-own)); the rest of this section applies to both.

| What | Used for | Settings |
|---|---|---|
| Web client (confidential, standard flow) | browser login of the JSF application | `quarkus.oidc.auth-server-url`, `quarkus.oidc.client-id`, `quarkus.oidc.credentials.secret` |
| API client | bearer tokens for `/api/etl` and `/api/olap` | `quarkus.oidc.api.auth-server-url`, `quarkus.oidc.api.client-id`, `quarkus.oidc.api.credentials.secret` |
| MCP client (public, standard flow with PKCE S256), only where `colibri.mcp.enabled` | AI clients such as Claude Code (directly, with this client's id) or Claude Desktop (through `mcp-remote`) log in as an API user of the API realm; their tokens are accepted at `/mcp/*`, with the token's roles and groups (not stored) | none: the tenant `mcp` uses the API realm (since 2026-11-30; MCP counts as an API). In Keycloak, in the API realm: client id e.g. `colibri-mcp`, redirect URIs `http://localhost:*` and `http://127.0.0.1:*` (the client's local callback), a group membership mapper to the claim `groups` (full path off) as the API client has: without it the token has no groups and access to Views, projects and data restrictions by group don't apply. Users who log in from Claude Code need the realm role `offline_access`, since Claude Code always asks for that scope ([`server-setup.md`](server-setup.md)) |

- **Roles** are read from the access token: realm roles and the client roles of the tenant's client
  (`realm_access/roles`, `resource_access/<client-id>/roles`, for the web login and the API each with its own client
  id; until 2026-12-09 fixed to `cube` and `web-client`). Roles on another client need
  `quarkus.oidc.roles.role-claim-path` or `quarkus.oidc.api.roles.role-claim-path`. The REST APIs require an ETL role (`etluser`, `etlmanager`, `etladmin`; `/api/etl/*`),
  a KJUB role (`viewer`, `viewmanager`, `viewadmin`; `/api/olap/*`).
- **Redirect URI:** the application always returns to `/index.xhtml` (`quarkus.oidc.authentication.redirect-path`)
  and from there forwards to the page first requested (`restore-path-after-redirect=true`); both are built in. The web client can therefore list the exact URI
  `https://<host>/index.xhtml` per host name instead of a wildcard.
- **PKCE:** the web login sends a S256 code challenge (`quarkus.oidc.authentication.pkce-required=true`, built in
  since 2026-12-09); the client can therefore require PKCE in Keycloak, and one that
  doesn't accepts it as well. The code verifier travels encrypted in the state cookie, with the client
  secret as key if it has at least 32 characters, otherwise with a key generated at start (a restart then only
  breaks logins that are in progress).
- **Refresh tokens:** with *Revoke Refresh Token* on, the realm needs *Refresh Token Max Reuse* above 0, or
  *Revoke Refresh Token* off (the Keycloak default). The tokens live only in the session cookie, and every request
  refreshes an expired access token on its own, with no lock per session (`quarkus.oidc.token.refresh-expired`,
  `refresh-token-time-skew`, 90 seconds: longer than the 60-second keep-alive poll, so an open page refreshes its
  token before it expires instead of logging "The JWT is no longer valid" right after). A page sends many requests at once (resources under proactive authentication, the
  keep-alive and Live polls, a second tab), so several of them present the same refresh token at the same moment;
  with Max Reuse 0 Keycloak accepts only the first and answers the others `invalid_grant`. Users then see parts of
  a page not loading, failing actions or a sudden redirect to the login, sporadically. This happened before and
  was fixed by raising Max Reuse; the setting was later lost in a change to the customer's realm (2026-11), so
  check it after every realm change. Since Quarkus 3.40 the application also guards against it itself:
  `quarkus.oidc.token.refresh-token-cache-time-to-live=5S` (built-in file) lets requests that bring the same
  refresh token within 5 seconds share one refresh. The cache lives in the application's memory, which is enough
  for one instance per installation; keep the realm setting anyway.
- **Logout:** the web client needs the post-logout redirect `/loggedout.html` and, for back-channel logout, the
  URL `/back-channel-logout` of the application. The logout request names the client
  of `quarkus.oidc.client-id`.
- **`RemoteJob` and `SyncJob`** (ETL jobs that call another installation) sign in there as the user of their
  configuration: it needs `etladmin`, and for a `SyncJob` also `viewadmin` (OLAP data; `olapadmin` until 2026-12-03) when it copies that.
- **Token for API calls:** from the API client's realm, by client credentials (service account with the role)
  or by password grant for a user with the role; an example call: [`quickstart.md` §3](quickstart.md#3-log-in).

### 5.2 Migrations

After them, at every start, colibri drops the check constraints Hibernate's schema update puts on enum columns
(`system/EnumCheckConstraints`): they list an enum's values of the day the table or column was created and are never
updated, so a new value (a new dynamic element type, a new component class) would fail with "violates check
constraint" on a database whose schema the update created (2026-12-03: rankings). Only checks of exactly
that form are dropped (a value list or 0…n on one column); the log names them.

Data migrations run at start-up: the ones listed in `colibri.system.migration` (built-in file) that the database
hasn't recorded yet. A failing migration is rolled back and logged, the ones after it are skipped; the application still starts.
A listed migration whose class the image doesn't have is skipped with a log line and not recorded: a private part's
migrations in a build without it (since 2026-12-09).
An installation that sets `colibri.system.migration` itself overrides the built-in list, an empty value included
(then none runs), and would have to add every new migration by hand. So don't set it:
follow the image's list. The list holds only the migrations an existing installation still needs (2026-12-29: M35–M43), the older classes stay for reference. The layout migrations
(M34, M41) commit per view instead: an interrupted or failing run keeps what it repaired, and the next start
continues, since they change nothing a second time.

**Not a migration: the conversion of View layouts to version 2** (`colibriweb-architecture.md` §3.6). It needs the
OLAP databases, which a start-up migration can't rely on, so it is started by hand once they are loaded:
`POST /api/olap/views/layouts/conversion` (`?dryRun=true` first), its state at `GET` on the same path. It changes nothing
a View shows and nothing a second time; layouts whose database is missing stay in version 1, which every build reads.


The schema itself follows the entities through Hibernate (`quarkus.hibernate-orm.schema-management.strategy=update`): new
tables, columns and sequences are created at start-up, but nothing is ever dropped. What an entity no longer maps stays in
the database until a migration removes it, as `M32` did on 2026-10-21 (unmapped tables, columns and sequences, found by
comparing the model Hibernate builds from the entities with the databases). Do that comparison again when entities lose
fields.

## 6. Environments

Each installation records its own values (host, paths, memory, its compose file) outside this document; a new one
starts from [`server-setup.md`](server-setup.md).


## 7. Cloning an installation

An installation is its PostgreSQL databases, its mounted directories and its configuration; the image is the
same for every installation of a version. Cloning one (for example a test installation to a new production) copies the first two and
writes the third for the new environment.

1. **Stop the source's colibri** (`docker compose stop <service>`), gracefully: fluxolap writes its data on shutdown
   (§4.2). Its database server keeps running.
2. **Dump the databases**: colibri's (`colibri.pg.dbname`) and the write databases (`colibri.pgw.store`,
   `colibri.pgw.drill`). The drill database holds the loaded source data and can be by far the largest, so check its
   size and the target's disk first (`select pg_size_pretty(pg_database_size('<db>'))`).

   ```sh
   pg_dump -Fc -h <host> -p <port> -U postgres -d <db> -f <db>.dump
   pg_restore -h <target> -p <port> -U postgres --create -d postgres <db>.dump
   ```

   `pg_dump` must be at least the server's version; where the host has an older client, run it from the server's
   image (`podman run --rm --network host postgres:18 pg_dump …`). A colibri database of 360 MB dumps and
   restores in about 10 s each.

   A plain dump does not carry database settings (`ALTER DATABASE … SET`). **Set `xmloption = document` on the
   target's colibri database again**, or later restores of large projects fail with "invalid XML content". Check the source's settings first:
   `select datname, setconfig from pg_db_role_setting join pg_database on oid = setdatabase`.

   ```sql
   ALTER DATABASE colibri SET xmloption = document;
   ```

   `pg_restore` itself loads the rows with `SET xmloption = content` (written into every dump, it overrides the
   database setting). A database whose largest value is 54 MB restores that way without errors. Should a
   restore ever report "invalid XML content", load it with the setting replaced:
   `pg_restore -f - <db>.dump | sed 's/^SET xmloption = content;/SET xmloption = document;/' | psql -d <db>`.

3. **Copy the mounted directories** (§4) as they are, `flux-data` after step 1. Use the same PostgreSQL major
   version on the target or a newer one.
4. **Write the target's configuration** from the source's (its configuration file, the compose file's variables and `.env`), changing what is the environment's own: the
   database host and password, the login (Keycloak realm, client, secret, §5.1), mail, memory (`JAVA_OPTS`). **`colibri.etl.encryption.password` must be the source's**: the projects'
   stored secrets (connection passwords, encrypted variables) are encrypted with it, also those inside a project
   backup file. With another one they have to be entered again.
5. **Projects that point at other systems** travel with the database: connections and variables naming hosts,
   queues, SFTP targets or mail recipients. If the source keeps running, decide per job which installation runs it, so
   that nothing is delivered twice.
6. **Start the target with `colibri.etl.cron.enabled=false`** (no scheduled jobs or services), check: the log
   (no errors, migrations), login, a project's views and dashboards with data, a manual run of a job without outside
   effects. Then remove the property (or set it `true`) and restart.

The source can be started again at any time; until the target takes over, nothing has changed there.

## 8. Rolling out a new image

The new image is built (§2) and reachable from the server: in a registry, or loaded with `docker load`.


1. **Have the image**: a green build, or for ours a green pipeline of the branch.
2. **Look at the System page** ([`administration.md` §4](administration.md#4-system-page)): a restart stops running
   executions. Choose a time after the nightly run, with no long job running.
3. **Pull and restart** only the application; the database keeps running:

   ```sh
   C="docker compose --project-directory /opt/colibri -f /opt/colibri/docker-compose.yml"
   $C pull colibri && $C up -d colibri
   ```

   The restart can take up to the 120 s of `stop_grace_period`, as fluxolap
   saves at shutdown ([§4.2](#42-fluxolap-data)).
4. **Check the start:**

   ```sh
   docker logs --since 10m colibri-colibri-1 2>&1 | grep -E "Listening on|ERROR|System migration"
   ```

   The application starts, without `ERROR` lines, and new migrations are reported as applied. A failing migration is rolled
   back and logged, and the application starts anyway ([§5.2](#52-migrations)): read the log, don't rely on the login
   working. A migration or an engine change can make the first start much longer. Which commit the server runs, without a
   login: `curl -s http://localhost:<port>/api/etl/status` answers with `build` (abbreviated git commit) and `buildTime`.
5. **Check the application:** log in, open a View with data, and look at the version on the System page.

**Going back:** name the older image in the compose file, by its tag or, for an image pushed as `latest`, by its digest.
Schema changes are only ever added ([§5.2](#52-migrations)), but a data migration isn't undone: if the release contains
one, restore the `colibri` dump from before it ([§9.3](#93-restoring)).

### 8.1 Versions and image tags

colibri stays at major version **42**. The minor version counts the releases, the last digit the bug fixes:

| Version | What it may contain |
|---|---|
| `42.1.0`, a **release** | new features, migrations of the database ([§5.2](#52-migrations)), changes of the REST APIs (they keep no older form, [`api.md`](api.md)): read its release notes before rolling it out |
| `42.1.3`, a **bug fix** | fixes only: no migration, no API change; safe to roll out |

So the major version says nothing about compatibility, unlike semantic versioning: tools that update minor versions by
themselves (Renovate, Dependabot) would take a release for harmless.

The public image is `ghcr.io/<owner>/colibri` with these tags: `42.1.3` (exactly that version), `42.1` (the latest bug
fix of the release 42.1), `42` and `latest` (the latest release). Name `42.1` in the compose file to get bug fixes with
a `pull`, and change it by hand for the next release. A pre-release (`42.2.0-rc1`) has only its own tag. Between releases
the development state is `42.<next>-SNAPSHOT`.

Each release on GitHub carries `colibri-quickstart.zip`, the quick start ([`quickstart.md`](quickstart.md)) with that
release's image, built by `resource/admin/quickstart/make-bundle.sh` in the release workflow.

In the subscription edition every version, bug fixes included, has its own driver, which the entrypoint fetches by
itself after the update ([§10.2](#102-upgrading)).

## 9. Backup and restore

### 9.1 What has to be saved

| What | Where | How, with the server-setup templates |
|---|---|---|
| projects, Views, users' settings | database `colibri` | daily dump, VM backup |
| OLAP databases | `flux-data` (colibri's, or the OLAP server's in a public installation) | nightly zips, VM backup |
| drill-through data | database `colibridrill`, by far the largest | VM backup only |
| ETL working space | database `colibristore` | not saved: it can be rebuilt |
| configuration and mounted directories | `/opt/colibri` | VM backup |

A backup of the whole machine (for example the hypervisor's VM backup) covers everything. On top of it,
`/opt/colibri/scripts/backup.sh` writes into `/opt/colibri/db-dumps/<date>/`:

- `db`, daily at 23:50 (`colibri-backup-db.timer`): a `pg_dump -Fc` of `colibri`, checked with `pg_restore -l`, then the
  rotation: the 14 newest days and the 8 newest Sundays are kept.
- `olap`, **at the end of the nightly run, not by the clock**, as its length varies: the nightly job writes the OLAP backups
  with `dirtyOnly` (only the databases written since their last backup, counted in memory, so a restart between a load and the backup leaves that database out until its next write) and then the marker
  `/opt/colibri/backup/.nightly-done`; `colibri-backup-olap.path` sees it and copies the zips written since the previous
  run into `olap/`. Unchanged databases are not stored twice: `/opt/colibri/backup` keeps the newest zip of every database. A
  night that fails before the backup step writes no marker and copies nothing.

The dumps stay on the machine: keep a copy elsewhere as well (the machine's backup, or a copy of `db-dumps`).

### 9.2 Setting it up on a new server

The files are in `resource/admin/server-setup/`, copied to `~/setup` in [`server-setup.md` §2](server-setup.md#2-files-to-the-server):

```sh
install -m 755 ~/setup/scripts/backup.sh /opt/colibri/scripts/
install -m 644 ~/setup/systemd/colibri-backup-* /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now colibri-backup-db.timer colibri-backup-olap.path
systemctl start colibri-backup-db.service && journalctl -u colibri-backup-db.service -n 5
```

The script expects the container `colibri-db-1`, which is what `/opt/colibri` as compose directory gives. In the
installation's nightly backup job, add a step after `OLAP.backupDatabases` that writes the marker
`/opt/colibri/backup/.nightly-done`.

### 9.3 Restoring

- **The `colibri` database:** stop colibri, then `pg_restore -d colibri --clean` from a dump, then start it. The database
  must keep `xmloption = document` ([§7](#7-cloning-an-installation)).
- **One OLAP database:** `PUT /api/olap/databases/{name}/backup` with a zip, or **restore** in the OLAP explorer
  ([`administration.md` §3](administration.md#3-olap-explorer)). For "as of day X" take the newest zip up to X from the dated
  folders, else the one in `/opt/colibri/backup`.
- **One project:** from a project file, `PUT /api/etl/projects/{name}/backup`; all projects of a file with several:
  `PUT /api/etl/backups/projects`. A project isn't backed up by itself; it is in
  the `colibri` dump, so restore that dump into a scratch database or installation and take the project from there.
- **Everything, or `colibridrill`:** the VM backup.

Restoring a dump overwrites what happened since. Stop the services and scheduled jobs first if they would write in between.

## 10. Subscription

With a colibri subscription, an installation runs the **embedded OLAP engine** instead of the fluxolap server: the
same data files in `flux-data`, opened by colibri itself, plus planning, Shared Cubes ([copies of OLAP databases](olap-copies.md)) and the engine's
virtual elements. The image stays the public one; the engine is a driver that colibri fetches with the
installation's licence key ([`joc-flux-embedded-architecture.md` §1.2](joc-flux-embedded-architecture.md#12-the-licence-check)).

### 10.1 The two editions

The compose template of `server-setup.md` has both, chosen in `.env`:

| `.env` | Free edition | Subscription |
|---|---|---|
| `COMPOSE_PROFILES` | `public`: the service `olap` runs | empty: `olap` doesn't run |
| `COLIBRI_EDITION` | `public` | `subscription` |
| `COLIBRI_LICENCE_KEY` | not needed | the installation's key, `CLB-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX` |

A key is for one installation. The first start binds it to that installation's `flux-data` (the file
`flux-data/.licence/instance`); another installation with the same key is refused. Moving the installation with its
`flux-data` keeps the key; for a new installation without the old data, ask for the key to be released.

### 10.2 Upgrading

`scripts/upgrade-to-subscription.sh` (from the template's `scripts/`, copied to `/opt/colibri/scripts` at setup) does
it, as root on the host:

```bash
/opt/colibri/scripts/upgrade-to-subscription.sh --key CLB-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX
```

Before it changes anything it checks the template (both editions in it), Docker Compose (2.20 or newer), that the
licence server has a driver for the image's colibri version, and the key: it fetches the driver with it. It shows the
memory the OLAP server uses beside colibri's heap, and asks. Then it dumps the colibri database (`scripts/backup.sh
db`), stops `olap` (which saves its databases), copies `flux-data` to `db-dumps/<date>/flux-data-before-subscription`,
changes `.env` (the old one kept as `.env.before-edition-<time>`), starts colibri and shows what its log says about the
driver and the licence. `--no-backup` skips the dump and the copy, `--yes` the questions. An installation in
another directory than `/opt/colibri` (a second one on the host, `server-setup.md` §5) names it in `COLIBRI_DIR`.

By hand, the same steps:

1. Back up the colibri database and the OLAP data (§9).
2. `docker compose stop olap`: it saves its databases. It has to be stopped explicitly: `docker compose up` leaves a
   service whose profile was switched off running, and colibri's start guard (below) then refuses to start.
3. In `/opt/colibri/.env`: `COLIBRI_LICENCE_KEY=CLB-…`, `COLIBRI_EDITION=subscription`, `COMPOSE_PROFILES=` (empty).
4. `docker compose up -d --remove-orphans`.
5. Memory: the OLAP databases now live in colibri's process, as native memory beside the Java heap. The VM needs no
   more memory than before, but `-Xmx` in `JAVA_OPTS` must leave room for them: the memory the `olap` container used.
6. Check the System page: the OLAP card shows the subscription (holder, last day, lease) and the connector
   "fluxolap embedded".

Nothing in projects, Views or users changes.

**At every start** in the subscription edition, colibri's entrypoint (`edition.sh` in the image):

- refuses to start while the fluxolap server still answers at `olap:7777` (two engines must never open the same
  files): stop it first, step 2;
- fetches the driver for the image's colibri version from the licence server, made for this key, into
  `/opt/colibri/premium/drivers` (mounted). With a driver there for this version and key it only asks whether the
  licence server's package is still the same (its checksum, kept in `drivers/.package`) and fetches it again only
  when not, e.g. a corrected driver for the same version. After an image update it fetches the new version's driver
  by itself. If the licence server can't be reached, a driver already there is kept; without one, colibri starts
  without the embedded engine and the next start tries again;
- points colibri at that folder (`JOC_DRIVERS_DIR`).

The driver then checks its licence: a lease from the licence server, renewed every few hours and valid for 14 days,
kept in `flux-data/.licence/`. The container needs outgoing HTTPS to `licence.proclos.com` (or
`COLIBRI_LICENCE_SERVER`), not all the time: the engine runs for the lease's 14 days without it.

### 10.3 Ending a subscription, downgrading

30 days before the subscription's last day the System page warns. After it, a grace period follows; then the engine
no longer opens at the next start and colibri falls back to the fluxolap server, which doesn't run in this edition:
OLAP is unavailable until you switch back. That is a deliberate step, never automatic:

`scripts/upgrade-to-subscription.sh --back` does it. With `COLIBRI_API_TOKEN` (a bearer token of an OLAP admin,
[`api.md`](api.md)) it lists copies and open planning sessions and stops if there are any (`--force` goes on anyway);
without, it asks you to check them. By hand:

1. Commit or undo open planning sessions, and detach copies of OLAP databases (`olap-copies.md`): the free edition
   can do neither.
2. `docker compose stop colibri`: it saves the databases. First, or `up` would start `olap` on the same files while the
   old colibri still holds them.
3. In `.env`: `COLIBRI_EDITION=public`, `COMPOSE_PROFILES=public`. The key can stay or go.
4. `chown -R 10001:10001 flux-data`, if colibri ran without `COLIBRI_RUN_AS`: the OLAP server runs as that user.
5. `docker compose up -d`: `olap` starts on the same `flux-data`, then colibri.

Dynamic elements keep working, calculated in colibri instead of the engine.

### 10.4 Problems

| Symptom | Cause |
|---|---|
| colibri doesn't start: "needs the licence key" | `COLIBRI_EDITION=subscription` without `COLIBRI_LICENCE_KEY` |
| colibri doesn't start: "the OLAP server answers" | `olap` still runs: `docker compose stop olap` (`COMPOSE_PROFILES` empty), then `up -d` |
| log: "The OLAP driver could not be fetched (HTTP 401)" | the key is wrong (typing error) or not one of ours |
| log: "… (HTTP 403)" | the key was revoked or the subscription has ended |
| log: "… (HTTP 404)" | no driver for this colibri version yet: stay on the previous image until it is there |
| System page, Note: "bound-elsewhere" | the key runs in another installation, or this one was set up again without its `flux-data`: ask for the key to be released |
| System page, Note: "unreachable" | no connection to the licence server at the first start; later the lease covers 14 days |

## 11. Kubernetes

colibri runs on a cluster too, although it gains little there: it is **one instance that must never run twice**, not a service
that scales. This is a quick start to try the free edition on a cluster you have, with everything it needs: PostgreSQL, the
OLAP server, Keycloak and colibri, one pod each. Without a cluster, the [quick start](quickstart.md) with Docker is simpler.

Tried on 2026-12-29 with Kubernetes 1.37 (`kind`, one node): start, login, samples, restart with the data kept.

### 11.1 Quick start

You need `kubectl` with rights on a new namespace, a default storage class, about 6 GB of free memory and `openssl`. In a checkout:

```sh
git clone https://github.com/proclos/colibri.git && cd colibri

kubectl create namespace colibri
kubectl label namespace colibri pod-security.kubernetes.io/enforce=restricted
kubectl -n colibri create configmap colibri-pginit --from-file=resource/admin/server-setup/pginit
kubectl -n colibri create configmap colibri-realm --from-file=resource/admin/server-setup/keycloak/colibri-realm.json

pw() { openssl rand -hex 16; }
kubectl -n colibri create secret generic colibri \
  --from-literal=pg-password=$(pw) --from-literal=keycloak-db-password=$(pw) \
  --from-literal=keycloak-admin-password=$(pw) --from-literal=oidc-secret=$(pw) \
  --from-literal=etl-encryption-password=$(pw) --from-literal=admin-password=admin

kubectl apply -f resource/admin/kubernetes/colibri.yaml
kubectl -n colibri rollout status statefulset/colibri     # a few minutes: the images, Keycloak's first start, then colibri
```

Then make both addresses available on your computer, each in a terminal of its own (ports 8000 and 8080 must be free):

```sh
kubectl -n colibri port-forward service/colibri 8000:8000
kubectl -n colibri port-forward service/keycloak 8080:8080
```

Open `http://localhost:8000` and sign in as `admin` with the password `admin`; Keycloak asks for a new one.

**The samples** ([`quickstart.md` §4](quickstart.md#4-the-samples)), if you want them:

```sh
kubectl cp resource/samples colibri/colibri-0:/tmp/samples -c colibri
kubectl -n colibri exec -i colibri-0 -c colibri -- env SAMPLES_DIR=/tmp/samples KEYCLOAK_ADMIN=kcadmin \
  KEYCLOAK_ADMIN_PASSWORD=$(kubectl -n colibri get secret colibri -o jsonpath='{.data.keycloak-admin-password}' | base64 -d) \
  bash -s < resource/admin/quickstart/load-samples.sh
```

**Remove everything**, data included: `kubectl delete namespace colibri`.

If something fails: `kubectl -n colibri get pods`, `kubectl -n colibri describe pod colibri-0` and
`kubectl -n colibri logs colibri-0 -c colibri` (`-c wait`: which service it is waiting for). Pods that stay `Pending`
usually lack memory or a default storage class.

### 11.2 Beyond trying it out

- **One pod:** colibri and the OLAP server stay StatefulSets with `replicas: 1`; no autoscaling. A Deployment starts the new
  pod before it stops the old one. Never force-delete the pod: the old one may still be writing.
- **An address of your own:** an Ingress with TLS for both services, `/auth` to `keycloak:8080` and the rest to `colibri:8000`,
  with timeouts above 240 s and a body size of 500 MB. In the manifest, the `http://localhost:…` addresses change to it
  (`KC_HOSTNAME`, `COLIBRI_URL`, `QUARKUS_OIDC_MCP_RESOURCE_METADATA_AUTHORIZATION_SERVER`), and Keycloak needs
  `KC_PROXY_HEADERS=xforwarded`. Do it **before the first start**: `COLIBRI_URL` goes into the realm only then.
- **Memory:** raise the limit of `olap` with your cubes, and colibri's together with `-Xmx` in `JAVA_OPTS`.
- **Images:** name a release instead of `latest`, the same one after every restart.
- **Secrets:** keep the Secret `colibri` outside the cluster too. Without `etl-encryption-password`, the passwords stored in
  ETL connections can't be read again.
- **Backups:** the volumes of `db` and `olap`, or dumps as in [§9](#9-backup-and-restore).
- **Node maintenance** ends running jobs when it moves the pod: choose the time, or keep it with a PodDisruptionBudget.
- **VPN, JDBC drivers, `s3.json`:** as in [§4](#4-mounts); a VPN belongs into the cluster's network, not into the pod.
- **OpenShift and OKD** (not tried) give pods user ids of their own choice and refuse the fixed ones in this manifest, unless the
  namespace's service account may use the constraint `nonroot-v2`.

## 12. Not documented yet

To be added by whoever has the facts:

- Monitoring in general. What there is: `GET /api/etl/status` answers 200 without a login when the application runs (for a
  health check), and `/q/metrics/json` holds the metrics (Micrometer), behind the web login with the role `etladmin`,
  so a monitoring system can't collect them. `/q/health` needs the web login too.
- Tracing is off in the image (`quarkus.otel.traces.exporter=none`, fixed at build time).
- An arm64 installation: the images exist (§2.1), but no complete installation has been tried.
