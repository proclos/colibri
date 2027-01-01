# Quick start: colibri on your own computer

**Living document.** colibri with everything it needs, on one computer, to try it out: no server, no domain, no
Keycloak of your own. Allow 15 minutes. For an installation that others use, follow
[`server-setup.md`](server-setup.md) instead: the quick start uses fixed passwords and plain http on `localhost`.
On a Kubernetes cluster: [`deployment.md` §11](deployment.md#11-kubernetes).

It runs four containers from its `docker-compose.yml` (in the bundle, or `resource/admin/quickstart/` in a checkout), and a fifth once at each start that loads
the sample projects:

| Container | What |
|---|---|
| `db` | PostgreSQL 18: colibri's databases and Keycloak's |
| `olap` | the OLAP server (fluxolap), reachable by colibri only |
| `keycloak` | the login, `http://localhost:8080/auth`, with the realm `colibri` and a first user `admin` |
| `colibri` | the application, `http://localhost:8000` |
| `samples` | loads the samples ([§4](#4-the-samples)) that are not there yet, then ends |

## 1. What you need

- **Docker** with the compose plugin: [Docker Desktop](https://docs.docker.com/desktop/) on Windows and macOS,
  [Docker Engine](https://docs.docker.com/engine/install/) on Linux. Check with `docker compose version`: Docker from
  a Linux distribution's own package (`docker.io`) often lacks the
  [compose plugin](https://docs.docker.com/compose/install/linux/). Rootless
  Podman doesn't work: PostgreSQL can't take over its directories there.
- **Memory:** about 4 GB free (colibri takes up to 2 GB, Keycloak and PostgreSQL about 1 GB together, the OLAP server
  what your cubes need).
- **Ports** `8000` and `8080` on `localhost` free.

No checkout, no Java, no Maven: the quick start comes as a small bundle with each release, and colibri as a ready
image (`ghcr.io/proclos/colibri`).

## 2. Start

```sh
curl -fLO https://github.com/proclos/colibri/releases/latest/download/colibri-quickstart.zip
unzip colibri-quickstart.zip
cd colibri-quickstart
docker compose up -d
```

Without `curl` or `unzip`, download
[`colibri-quickstart.zip`](https://github.com/proclos/colibri/releases/latest/download/colibri-quickstart.zip) in the
browser and unpack it. The bundle holds the compose file, the login's realm, the database scripts and the samples, and
starts the image of its own release.

**From a checkout** instead: `docker compose up -d` in `resource/admin/quickstart` starts the latest release's image. To
run your own build ([`development.md`](development.md); `-Dpublic` builds colibri as published, without the parts that
only our own installations have):

```sh
mvn -Dpublic -DskipTests package
docker build -t colibri:local colibriweb
cd resource/admin/quickstart
COLIBRI_IMAGE=colibri:local docker compose up -d
```

The first start takes a minute or two: Keycloak creates its database and imports the realm, then colibri starts.
`docker compose ps` shows all four services as running, `db`, `olap` and `keycloak` as healthy. The samples take a
minute or two more; `docker compose logs -f samples` shows how far they are, and ends with "loaded" for each.

## 3. Log in

Open `http://localhost:8000`. The login page is Keycloak's: user `admin`, password `admin`. Keycloak asks for a new
password at once. `admin` is administrator of both scopes, ETL and KJUB.

What to try first:

- **ETL** (the start page): projects that load data into OLAP cubes. A new project starts at *Projects*.
- **KJUB** (`http://localhost:8000/KJUB/home/home.xhtml`): Views and dashboards on the cubes.
- **Help**: the question mark in the application, or `http://localhost:8000/docs/index.html`.
- **REST APIs**: [`api.md`](api.md). A token for `admin` comes from Keycloak (here read with `jq`):

  ```sh
  TOKEN=$(curl -s -d grant_type=password -d client_id=colibri -d client_secret=colibri-quickstart \
    -d username=admin --data-urlencode "password=<your new password>" \
    http://localhost:8080/auth/realms/colibri/protocol/openid-connect/token | jq -r .access_token)
  curl -H "Authorization: Bearer $TOKEN" http://localhost:8000/api/etl/projects
  ```

## 4. The samples

The first start loads two sample projects, each with its OLAP database, cubes, Views, a dashboard and a guide for
AI assistants. They come from `resource/samples/`:

| Sample | What | Cubes |
|---|---|---|
| **Climate** | real data: CO₂ emissions per country, year (1850 on) and source; the CO₂ concentration at Mauna Loa and the global temperature anomaly per month | `Emissions`, `Atmosphere` |
| **Hummingsun** | a fictitious installer of solar panels, batteries, heat pumps and wallboxes in Austria: orders, revenue and margin against budget, installations and lead times, 2019 on | `Sales`, `Installations` |

Where to look:

- **Home pages**: a user signing in for the first time gets what is tagged `start` as favourites, here the two
  projects, their dashboards, two Views each and their job `default`. If you sign in before the samples are loaded,
  star them yourself.
- **KJUB**: the dashboards *Climate at a glance* and *Hummingsun at a glance*, and each project's Views.
- **ETL**: the projects `Climate` and `Hummingsun`. Climate loads CSV files (in the ETL data folder under
  `samples/climate/`); Hummingsun builds its figures in SQL from three small files and loads them through dimension
  and cube loads. Each project's job `default` loads everything again.

Climate's figures come from the Global Carbon Budget via Our World in Data (CC BY 4.0), NOAA's Global Monitoring
Laboratory and NASA's GISTEMP; whoever shows them credits these sources (`resource/samples/climate/README.md`).
Hummingsun and everything in it are invented.

The samples are loaded only where their project is missing: a project you change or delete stays so at the next
start. To load one again, delete its project in ETL and run `docker compose up -d` (or `docker compose run --rm
samples`). To start without them, set `COLIBRI_SAMPLES=` (empty) before the first start; `COLIBRI_SAMPLES=climate`
loads only one.

## 5. An AI assistant

colibri has two MCP servers for AI assistants, switched on in the quick start: `http://localhost:8000/mcp/kjub`
reads the cubes as KJUB does (and creates Views and dynamic elements when asked), `http://localhost:8000/mcp/etl` reads
and builds ETL projects. The assistant logs in as you, through Keycloak, with the client id `colibri-mcp`. With
[Claude Code](https://code.claude.com/docs/en/setup):

```sh
claude mcp add --transport http --client-id colibri-mcp --callback-port 33418 colibri http://localhost:8000/mcp/kjub
claude mcp add --transport http --client-id colibri-mcp --callback-port 33418 colibri-etl http://localhost:8000/mcp/etl
```

then `/mcp` in a Claude Code session, each of the two servers, **Authenticate**, and log in as `admin`. Other assistants (Claude
Desktop, Open WebUI, Strata with a local model): the help page *AI assistants* (`http://localhost:8000/docs/kjub-help/ai-assistants.html`).

Questions to start with:

- Which five countries emitted the most CO₂ in 2024, and how has China's share changed since 2000?
- What was the average temperature anomaly of the 1990s?
- Which adviser brought Hummingsun the most orders in 2025, and how good is their margin?
- Why was Hummingsun's revenue in 2024 so far below budget?

And one that builds (with `colibri-etl`): "In the project Hummingsun I'd like to see the order backlog: orders that are
not installed yet, per installation team, product and month of order, with their number, order intake and kWp. Propose
the cube, then build it without waiting for my OK, check it before you run it, run it, and compare its totals with the
source." The assistant adds a cube `Backlog` with its loads and job; every change has an id to undo it by.

More, with what each one checks: `questions.md` in each sample's folder. What a tool returns goes to the assistant's
model, for a cloud model to its provider.

## 6. More users

Keycloak's admin console is `http://localhost:8080/auth/admin`, user `kcadmin`, password `kcadmin`. Users and their
roles are added in the realm `colibri` ([`administration.md` §1.1](administration.md#11-users-in-the-bundled-keycloak)).

## 7. Stop, start again, remove

```sh
docker compose stop          # stops; `docker compose start` or `up -d` continues where it stopped
docker compose down          # removes the containers; the data stays in the volumes
docker compose down -v       # removes the data as well: the next start is a new installation
```

The data lives in four Docker volumes: `pgdata` (the databases, including Keycloak's users), `fluxdata` (the OLAP
databases), `etldata` (files of ETL projects) and `backup`.

## 8. Settings

The passwords are defaults written into the compose file. To choose your own, put them into a file `.env` beside it
**before the first start** (Keycloak reads them only then):

| Variable | Default | What |
|---|---|---|
| `COLIBRI_ADMIN_PASSWORD` | `admin` | first password of colibri's user `admin` |
| `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD` | `kcadmin`, `kcadmin` | Keycloak's own administrator |
| `COLIBRI_OIDC_SECRET` | `colibri-quickstart` | the secret colibri and Keycloak share |
| `COLIBRI_PG_PASSWORD`, `KEYCLOAK_DB_PASSWORD` | `colibri`, `keycloak` | the databases' passwords |
| `COLIBRI_ETL_ENCRYPTION_PASSWORD` | `colibri-quickstart` | encrypts the passwords stored in ETL connections; set your own before entering real ones, a later change makes the stored ones unreadable |
| `COLIBRI_SAMPLES` | `climate hummingsun` | the samples to load ([§4](#4-the-samples)); empty: none |

colibri's configuration is the variables under `colibri:` → `environment:` in the compose file; [`deployment.md` §3](deployment.md#3-configuration)
lists the settings and how a setting's name becomes a variable. A change takes effect with `docker compose up -d`.

## 9. When something fails

| Symptom | Cause, fix |
|---|---|
| "denied" or "not found" when the image is pulled | the release's image is public on `ghcr.io`; check the name in `docker-compose.yml` or `COLIBRI_IMAGE` |
| `curl` ends with "The requested URL returned error: 404", or `unzip` finds no zip file | the download failed: check the address; the bundle comes with releases of colibri from 42.0.0 on |
| `docker compose up -d` says "unknown shorthand flag: 'd'" or "'compose' is not a docker command" | Docker without the compose plugin: install it ([Docker's guide](https://docs.docker.com/compose/install/linux/); with Ubuntu's `docker.io`: `sudo apt install docker-compose-v2`) |
| "port is already allocated" | something else uses port 8000 or 8080: stop it |
| `db` keeps restarting, "chown: … Operation not permitted" | rootless Podman: use Docker |
| `olap` keeps restarting after an update, its log says it can't write to `/data` | the volume is from a quick start with fluxolap 4.0.0 or older, which ran as root: `docker compose run --rm --no-deps --user 0 --entrypoint chown olap -R 10001:10001 /data`, then `docker compose up -d` |
| the login page says "Invalid username or password" for `admin`/`admin` | the password was changed already, or `.env` set another one before the first start; start anew with `docker compose down -v` |
| the browser shows "Cookie not found" at the login | the browser blocks cookies for `localhost`: allow them |
| `docker compose logs samples` ends with an error | it names the step: Keycloak or colibri not reachable (see their logs), or a job `default` with errors (its log in ETL, the project's executions); delete the project and load it again ([§4](#4-the-samples)) |
| colibri's log (`docker compose logs colibri`) shows errors at the start | `docker compose logs keycloak db` for the cause; colibri waits for both to be healthy |
