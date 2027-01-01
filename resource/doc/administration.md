# Administration

**Living document.** Running a colibri installation from the application: who may do what, and the pages under
ETL → Admin. Related: [`server-setup.md`](server-setup.md) for a new server, [`deployment.md`](deployment.md) for rolling out
an image and for backups, [`olap-copies.md`](olap-copies.md) for copies of OLAP databases.

## 1. Roles

Users, their passwords and their roles are maintained in **Keycloak**, not in colibri. colibri reads the roles from the
login token and shows them in ETL → Admin → User. A role that is changed in Keycloak applies from the user's next login.
colibri creates the roles below in its database at start-up.

Each scope is one area of the application. Its roles build on each other: an admin role includes everything below it.

| Scope | Admin | Manager | User | Guest |
|---|---|---|---|---|
| ETL (`etl`) | `etladmin` | `etlmanager` | `etluser` | `etlobserver` |
| KJUB (`kjub`) | `viewadmin` | `viewmanager` | `viewer` | `reporter` |

| Level | Permissions | Means |
|---|---|---|
| Admin | admin, manage, edit, view | everything in the scope, including deleting and the admin pages |
| Manager | manage, edit, view | creating objects; outside ETL also the scope's admin page, for their own groups |
| User | edit, view | changing objects |
| Guest | view | reading only |

**Further roles:**

| Role | For |
|---|---|
| `planner` (KJUB) | the permission `plan`, with edit and view: writing plan figures into a cube. It comes on top of a KJUB role; `viewadmin` has `plan` as well. |

**REST APIs** check the role first and the scope's permissions after that:

| Path | Role |
|---|---|
| `/api/etl/*` | an ETL role (`etluser`, `etlmanager`, `etladmin`; not `etlobserver`), and for each action the same rights as in the ETL UI: `etluser` reads and stops its own executions, `etlmanager` changes and runs, `etladmin` deletes, imports and holds the admin menu's settings. Until 2026-12-03 `etladmin` alone |
| `/api/olap/*` | a KJUB role (`viewer`, `viewmanager`, `viewadmin`; not `reporter`), and for each object the same rights as in KJUB: `viewmanager` to create and change, `viewadmin` to delete, for copies of databases and for raw cell reads. Until 2026-12-03 the API had its own role `olapadmin` |

Which scopes an installation has is set by `colibri.scopes.enabled`.


**What a role can't do alone:** a role decides what a user may *do*. What they may *see* in KJUB depends on
their groups. The KJUB help explains this on its page Administration.

Installations with a long history can also list `admin`, `user`, `dashboardadmin` and `GraficEditor`. They have no
permissions, and nothing checks them.

### 1.1 Users in the bundled Keycloak

An installation set up with its own Keycloak ([`server-setup.md` §10.1](server-setup.md#101-the-bundled-keycloak))
keeps its users in the realm `colibri`. Its admin console is `https://<host>/auth/admin`; log in as Keycloak's
administrator, choose the realm `colibri`, then:

- **A new user:** *Users* → *Add user*: user name, e-mail, first and last name (Keycloak asks for these at the first
  login otherwise). Then *Credentials* → *Set password*, with *Temporary* on so that the user chooses their own.
- **Roles:** the user's *Role mapping* → *Assign role* → *Client roles*, filter by `colibri`, and choose the roles of
  the tables above, for example `viewer` for someone who opens Views and dashboards.
- **Groups:** *Groups* → *Create group*, then the user's *Groups* → *Join group*. colibri takes a user's groups from the
  login like the roles; the KJUB help's page Administration explains what they open.
- **A user who forgot their password:** *Credentials* → *Reset password*, temporary.

The first user, `admin`, has `etladmin` and `viewadmin`, given in Keycloak as everyone's: the name `admin` has no rights of its
own in colibri. Changes apply from the user's next login.

**To shut a user out**, disable them in Keycloak (*Users* → the user → *Enabled* off). Then also deactivate them in
ETL → Admin → User: their API and AI assistant calls and their access tokens stop at once. Deactivating alone doesn't keep them
out: a login to the web interface with a role of an enabled scope activates them again. A session that is open goes on until it ends.

## 2. The pages under ETL → Admin

You need the permission admin of the ETL scope (`etladmin`). Without it the actions are disabled.

| Page | Content |
|---|---|
| **User** | users, groups and roles, for looking up |
| **Settings** | the global lists: variables, number formats, job intervals and projects |
| **Olap** | the OLAP explorer, §3 |
| **System** | the state of the server and its actions, §4 |

## 3. OLAP explorer

The tree on the left lists the databases without loading them. A database loads when you open it in the tree. Its dimensions
and cubes then appear below it.

**With nothing selected**, the right side shows the engine:

- **Engine:** version, uptime, data directory, memory split into Java heap, JVM non-heap and native memory, with a 10-minute
  trend. The panel updates every 5 seconds.
- **Loaded databases by memory:** click one to select it in the tree.
- **Running reads:** who is reading what, for how long, and the limit. **cancel** stops a read, and its user sees that an
  administrator cancelled it.
- **Stopped reads:** those stopped in the last hour, with the reason.
- **Copies from** *source*: see [`olap-copies.md`](olap-copies.md), if a source is configured and the engine is the embedded one (colibri subscription).

**With a database, cube or dimension selected**, the right side shows its figures and these actions. Which ones appear depends on what
is selected.

| Action | What it does |
|---|---|
| **load**, **unload** | brings the database into memory, or takes it out. Unsaved changes are saved first. It loads again by itself on next use. |
| **save** | writes the changes to disk, those of all databases, as the engine has no save of a single one. ETL runs do this at their end and the application at shutdown, so it is rarely needed. |
| **compact** | folds a cube's write-optimized cells into the compressed tier. It takes time on a large cube. `POST /api/olap/databases/{name}/cubes/{cube}/compact` does the same, and `GET /api/olap/databases/{name}/cubes` shows how many cells each cube has uncompacted. |
| **backup** | downloads the database as a zip. |
| **restore** | replaces the database with an uploaded zip. It takes only backups of fluxolap, not of the legacy OLAP server. |
| **read-only**, **read-write** | rejects all writes, or allows them again. It is not lost at a restart. Don't use it on a copy: use **detach**. |
| **private**, **shareable** | whether other installations may take a copy (embedded engine only; [`olap-copies.md` §7](olap-copies.md#7-keeping-a-database-here)) |
| **rename**, **delete** | as named, for a database, a cube or a dimension. Views and dashboards address a database and a cube by name, so a renamed or deleted one leaves them without it. **delete** appears for a dimension only when no cube uses it any more: delete the cubes first. An ETL load that writes a deleted cube or dimension creates it again. |
| **create** | creates a database. |
| **engine** | back to the engine's panel. |

A plan dimension also lists its elements with role and state: **lock** makes a variant read-only for planners, **open** lets
them write it again.

A loaded database of the embedded engine, and each of its cubes, lists its **locks**:

- "planning: *user* since *time*": a planner's unsaved changes to a plan variant. They are saved with **save** in the
  View's planning bar, or when the planner's session ends.
- "an ETL cube load, while it runs (or orphaned)": a lock on the whole cube.
- "none: orphaned": a lock that nobody holds any more. The engine keeps locks with the data, so a lock that was open when
  the application stopped comes back after the restart. While it is there, nobody can write the variant it covers.
  Planners see "requested lock area overlaps an existing lock".

**release** removes a lock. A planning lock or an orphaned one is rolled back: its **Cells written** are undone, and a
planner holding it loses those unsaved changes. A whole-cube lock has nothing to undo and is committed: an ETL load still
holding it fails at its end. `GET /api/olap/databases/{name}/locks` lists the same, and
`DELETE /api/olap/databases/{name}/locks/{cube}/{id}` releases a lock.

## 4. System page

The page shows one reading, taken when it opens and on Refresh: server (version, build, uptime, Java), memory, ETL
(running and queued executions) and OLAP (databases loaded). It doesn't update by itself.

With a subscription, the OLAP card also shows its state (active, ending, grace period, renewal failing, ended …),
its holder, its last day and until when the current lease runs: the embedded engine renews it with our licence
server every few hours and keeps running for the lease's 14 days without the server. **Note** gives the reason when
the engine was refused (no or wrong licence key, key in use by another installation, server not reachable); colibri
then uses an external fluxolap server. **Driver not loaded** lists a driver jar in the driver folder that didn't load,
with the reason. How an installation takes up a subscription, and leaves it: [`deployment.md`](deployment.md) §10.
The same reading, with the start-up migrations, comes from the ETL API: `GET /api/etl/status/details` ([`api.md`](api.md)).

**Actions:**

| Action | What it does |
|---|---|
| **Stop all ETL jobs** | stops every running and queued execution, of all users. |
| **Reboot ETL** | restarts the ETL executor. Running executions are stopped and end as interrupted, queued ones as aborted. Use it when the executor hangs and stopping jobs doesn't help. |
| **Reboot OLAP** | saves all databases, unloads them, and loads the preloaded ones again. Reads have to wait for their database to load. |

**Settings:**

- **Global log level:** DEBUG, INFO, WARN or ERROR. The change is immediate. Set it back after a diagnosis, as DEBUG writes a lot.
- **Mail notification:** switches mails on or off.

**Links** lead to this documentation among others. **Active users** lists who is logged in, with their sessions.

## 5. Checking a problem

| Symptom | Where to look |
|---|---|
| a View shows "Query stopped" | Stopped reads in the OLAP explorer; the limits are `colibri.olap.read.timeout` and `colibri.olap.api.read.timeout` ([`deployment.md` §3.1](deployment.md#31-the-settings)) |
| the server is slow | Running reads; memory on the System page; running executions |
| a user lacks a function | their roles in ETL → Admin → User, then in Keycloak; a change needs a new login |
| a user sees "You have no access yet" | the login worked, but the token holds no role of an enabled scope; the log says "has no role in any scope". Keycloak is the place to fix it: at the next correct login the roles and groups come back by themselves. |
| a user is listed twice, once with a long id as name | the login token has no user name: in Keycloak the client needs the client scopes `profile` and `email` as defaults |
| users sporadically lose parts of a page, see failing actions or land on the login again | the realm in Keycloak: with *Revoke Refresh Token* on, *Refresh Token Max Reuse* must be above 0 ([`deployment.md` §5.1](deployment.md#51-keycloak)) |
| a user sees "Something went wrong" or "You are not authorized to open this page" | the application's log has the exception; the page itself shows no details outside development |
| you need to see what Keycloak really sends | `colibri.security.log-tokens=true` and a restart, then one login: the log shows the decoded tokens ([`deployment.md` §3.1](deployment.md#31-the-settings)). Switch it off afterwards. |
| a job didn't start | its schedule, and whether the installation has `colibri.etl.cron.enabled=false` |
| an AI assistant can't log in or sees too little | §6: the MCP client's redirect URIs and group mapper in Keycloak, `offline_access` for Claude Code; the help page **AI assistants** lists what users see |
| the engine's data is in question | `fluxoterm` ([`deployment.md` §4.3](deployment.md#43-diagnosis-of-the-olap-engine)) |
| you ask others for help | the support bundle, §5.1 |

### 5.1 The support bundle

`colibri-support.sh`, from the server template's `scripts/`, packs what is needed to look into a problem from outside into
one archive. It works on a server set up by [`server-setup.md`](server-setup.md), as root:

```bash
/opt/colibri/scripts/colibri-support.sh bundle --ticket 1234
```

It only reads and **sends nothing**. The archive goes to `/opt/colibri/support/`, readable for root only. It works with
colibri or its database down too; `problems.txt` in it then says what is missing.

| Option | Meaning |
|---|---|
| `--ticket 1234` | goes into the archive's name |
| `--since 7d` | how far back, in hours or days (default `48h`) |
| `--output DIR` | another directory |
| `--no-executions` | without the ETL executions and their messages |

In it are the versions, the state and memory of the containers, their logs, the compose file and
`application.properties`, the names (not the values) of the variables in `.env`, database sizes, the list of ETL
executions, and the messages of those that failed or warned.

**Masked** are the passwords and keys of `.env` and of the configuration wherever they appear, whatever else looks like a
password, key or token, and e-mail addresses. A password that is very short or an ordinary word (`admin`,
`colibri`, your company's name in a host name) can't be searched for: it is masked only where its name stands beside it,
and the script names it on the screen, not in the archive. Look for it yourself before you send the archive. **Not recognised** are other personal data, user names,
server names and figures in log lines and messages. So look through the archive before you pass it on, send it only on a
way that others can't read, never into a public issue, and delete it afterwards.

## 6. AI assistants (MCP)

Users can connect an AI assistant (Claude Desktop, Claude Code, Open WebUI and other MCP clients) to colibri's MCP
servers. The assistant works in the user's name, with the user's rights:

| Server | For | May |
|---|---|---|
| `/mcp/kjub` | users with a KJUB role | read cubes, Views and the designers' notes, preview Views; with `viewmanager` or `viewadmin` also create and change Views and dynamic elements (no sharing, no deletes; the user's changes can be undone) |
| `/mcp/etl` | users with an ETL role | read projects, components and executions, check and preview components, browse connections, profile their data, check cube loads and jobs, compare cubes with their sources, follow executions and analyse their logs; with `etlmanager` or `etladmin` also save components, run them, write a project's guide, set project variables (not hidden ones) and schedule a job (never as a service), stop executions they started themselves |

The ETL server has no draft: a save replaces the component at once, after the same validation as in the editor. The
assistant can undo the changes it made, by the change id each save answers (a component or project variable it created
is then deleted). They are in the user's **Recent changes** in the page header too, marked AI, and can be undone there
(help page **Home and lists**, `kjub-help/navigation.md`). Changes are kept for 30 days, the last 200 of each user
(`colibri.undo.days`, `colibri.undo.max-changes`, see `deployment.md`); the component's
history keeps the previous versions, which the ETL editor restores. Passwords and other secrets in component
settings are never sent to the assistant; it sees `(hidden)` and the stored value stays, and it can't write a secret
of its own. Connections to other systems, remote and sync jobs are set up by a designer in the ETL editor: through
the assistant only OLAP connections (database of this installation) and the drill-through connection can be created
or changed. Deleting and renaming components and variables, hidden (secret) variables, and changes to projects are not offered; schedules only as above. How users connect: the help page **AI
assistants** (`kjub-help/ai-assistants.md`); for the ETL server they use the address `…/mcp/etl`.

**What users need from you:** the server's address (`https://DOMAIN/mcp/kjub`, or `…/mcp/etl`), the client id of the MCP client in
Keycloak (e.g. `colibri-mcp`), and for Claude Code the realm role `offline_access`.

**Switching it on:**

1. With the bundled Keycloak ([`server-setup.md` §10.1](server-setup.md#101-the-bundled-keycloak)) nothing: its realm
   has the client `colibri-mcp`, and its users have `offline_access`. With a Keycloak of your own, in the realm of
   the API login (the MCP server counts as an API): a public client, e.g. `colibri-mcp`,
   standard flow only, PKCE S256 required, redirect URIs `http://localhost:*` and `http://127.0.0.1:*`, and the
   same group membership mapper as the API client (claim `groups`, full path off). Without the mapper the assistant
   sees no group-restricted projects, Views or data ([`server-setup.md`](server-setup.md),
   [`deployment.md` §5.1](deployment.md#51-keycloak)).
2. `colibri.mcp.enabled=true` in the configuration file, or `COLIBRI_MCP_ENABLED=true` as a variable, then a restart.
3. Check that the server tells clients where to log in:
   `curl -s https://DOMAIN/.well-known/oauth-protected-resource/mcp` answers with `authorization_servers`.

**Who may use it:** every user with a KJUB role (`/mcp/kjub`) or an ETL role (`/mcp/etl`). The assistant sees what the user sees in KJUB or ETL; roles and groups
come from the login token at every call, and nothing of them is stored. Users log in with their account of the
API realm; where the web login uses another realm, they need an account there too.

**Claude Code** always asks for the scope `offline_access`. Give users who work with Claude Code the realm role
`offline_access` (or add it to the realm's default roles); without it Keycloak refuses the login after the browser has
shown it as successful.

**Open WebUI** logs in on the server side, so it uses a confidential client instead of the public one:

1. In Keycloak, in the same realm: a confidential client, e.g. `colibri-openwebui`, standard flow, redirect URI
   `https://OPENWEBUI/oauth/clients/mcp:<tool id>/callback` (`<tool id>` is the id you give the tool server in step 3),
   the group membership mapper as above.
2. Open WebUI needs its own public address set (`WEBUI_URL`), since it builds the redirect URI from it.
3. In Open WebUI's administration, under the external tool servers: a connection of type MCP (streamable HTTP), URL
   `https://DOMAIN/mcp/kjub`, authentication OAuth 2.1 with a static client (the client id and secret of step 1), and
   the tool id of step 1. Grant the tool server to the users or groups who should have it; by default only Open
   WebUI's administrators see it.
4. Each user connects the tool once with their own Colibri account. Colibri sees that user, not the administrator who
   set up the tool.

Open WebUI passes colibri's server instructions to the model. Smaller models still tend to ask the user where the data
is instead of looking; a short system prompt in a model preset helps ("for every question about figures, look it up
yourself: first list_cubes, then describe_cube; figures come only from the tools").

**Data protection:** what a tool returns goes to the assistant's model, so to its provider for a cloud model. Whether
a cloud model or one of your own may be used is your organisation's decision; colibri doesn't enforce it. The help
page tells users so.

**Reads in the OLAP explorer:** the assistant's reads appear there like those of KJUB and the APIs, with the source
MCP, and are subject to the same limits.
