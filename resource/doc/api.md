# REST APIs: overview

colibri has four JSON APIs. This page is the map: who may call what, and the conventions they share. Each API's
endpoints and inner workings are in [`colibriweb-architecture.md`](colibriweb-architecture.md) (sections linked
below); every operation is also described in the OpenAPI description at `/q/openapi` (`?format=json` for JSON), the
complete and current list of endpoints. A browser gets it behind the web login, Swagger UI at `/q/swagger-ui` too; an API
client reads it with its bearer token, like an API call (since 2026-12-09):
`curl -H "Authorization: Bearer $TOKEN" "https://<host>/q/openapi?format=json"`.

## 1. The APIs

| API | Base path | For | Who | Details |
|---|---|---|---|---|
| ETL | `/api/etl` | projects, components, executions, data reads, schedules, variables, backups of projects and users, files | an ETL role: `etluser`, `etlmanager`, `etladmin` (bearer token; not `etlobserver`); per action the same rights as in the ETL UI: `view` to read, `edit` to stop one's own executions, `manage` to change and run, `admin` to delete, import and the admin menu's settings; `GET /api/etl/status` public; `GET /api/etl/status/details` (`admin`) the System page's reading, the active users and the start-up migrations | [§3.11](colibriweb-architecture.md#311-etl-rest-api-apietl) |
| OLAP | `/api/olap` | OLAP projects, connections, dimensions, views, dashboards, dynamic elements, cell formats, data reads, planning, databases, transfers | a KJUB role: `viewer`, `viewmanager`, `viewadmin` (bearer; not `reporter`); per object the same rights as in KJUB: reads with the caller's dimension access rules, `manage` to create and change, `admin` to delete, raw cell reads `viewadmin`, `plan` (`planner`, `viewadmin`) to write plan variants (§8) | [§3.7](colibriweb-architecture.md#37-olap-rest-api-apiolap), transfers [§3.14](colibriweb-architecture.md#314-olap-database-transfer-olaptransfer) |
| Client | `/api/client/v1` | OLAP reads for spreadsheet clients (LibreOffice) | an access token issued by colibri (`colibri-key`), values through the user's restrictions; off unless `colibri.client-api.enabled` | [§3.12](colibriweb-architecture.md#312-client-api-apiclient-and-access-tokens) |

A private part may add an API of its own under `/api/<scope>`, built the same way
([§3.10](colibriweb-architecture.md#310-apis-of-a-private-part)).

The bearer tokens of ETL and OLAP come from the installation's API realm (OIDC tenant `api`); how paths
choose their login is in [§3.9](colibriweb-architecture.md#39-authentication-and-path-policies). A call acts with its
token's roles and groups and stores neither: the groups and roles colibri keeps for a user come from the web login
only (since 2026-11-30; before, every API call wrote its token's into the user).

Two contracts are used by programs outside colibri and do not change: the client API as a whole (its `snake_case`
fields, RFC 7807 errors, the version in the path). Everything else is used by
colibri's own installations (`RemoteJob`/`SyncJob`, which require the same version on both sides), scripts and
administrators.

Test scripts against a running server: `scripts/etl-api-test.py` (creates a project of its own and removes it) and
`scripts/olap-api-test.py` (`--write` for the checks that create and remove a throwaway project). Address and login come
from environment variables, listed at the top of the first one. The application tests (`development.md` §2) run both.

## 2. Errors

ETL and OLAP answer an error as

```json
{"status": 409, "error": "the first or only message", "problems": ["…", "…"]}
```

`problems` only when there are several (a validation's messages). The client API answers RFC 7807
(`application/problem+json`: `title`, `status`, `detail`, a `code` such as `not_found`).

| Status | Meaning in all APIs |
|---|---|
| 400 | the request is wrong: a missing or invalid field, a body that is not valid JSON (the message names the field, line and column), a query parameter the endpoint does not take (ETL, OLAP and PAD, since 2026-12-17: the message names the ones it takes; a data read's options, `lines` among them, go in the JSON body) |
| 401 | no or an invalid token; 403: the token lacks the role, or the object's access rules refuse it |
| 404 | the object does not exist, or no endpoint has this path (also a path parameter of the wrong type, `/views/abc`). The ETL API adds up to three close names of projects (the ones you may open) or components ("Project Humingsun not found; did you mean Hummingsun?") |
| 409 | the request conflicts with the state: a wrongly configured component (also in a data read; `error` says what), a name taken, an object still in use, a component that does not validate, a project file with two components of the same name, a component's name that two components have (older data: rename or delete one with `?id=`) |
| 502 | the OLAP server cannot be reached; 503: an OLAP read was stopped (time limit or cancelled) |

401 and 403 of the path rules come before the API and have no body. A login whose token could not be renewed (e.g.
Keycloak unreachable) is a 401 as well, not a 500.

## 3. Changes made meanwhile

An ETL component or project also answers with its `id` and `editor`, the address of its editor page in the web UI relative to
the application (`/ETL/extract/edit.xhtml?id=31303`).

Components and projects (ETL), views, dynamic elements and projects (OLAP) answer with `version`. A `PUT` (components also `PATCH`) that gives
it back, as field `version` or header `If-Match` (`"12"`, `W/"12"`, `12`), is refused with 409 when the object was
changed meanwhile; without a version it goes through as before. A dynamic element's version also moves when only its
filter rows change (`/dynamic-elements/{id}/filters`).

Deleting an object that others use answers 409 and names them, unless `force=true`: a dynamic element that Views,
dashboard charts or other dynamic elements use, a synthetic attribute that Views or dashboard charts show
(`DELETE /api/olap/dimensions/{id}/synthetic-attributes/{attributeId}`, since 2026-12-12).

A dashboard's structure changes one step at a time under `/api/olap/dashboards` (since 2026-12-23), without the XML
import, which gives every View and widget of the dashboard a new id: `POST /dashboards` creates one (empty, with its
filter View), `GET`/`PATCH /dashboards/{id}` read and change its settings, `POST …/{id}/copy` copies it,
`POST …/{id}/views` adds a View (a copy of a View, or a cube and layout) with its first widget,
`DELETE …/{id}/views/{viewId}` removes one, `PUT …/{id}/order` orders the Views and the widgets in them,
`POST …/{id}/views/{viewId}/widgets` adds a widget, `DELETE …/{id}/widgets/{widgetId}` removes one (the last one with its
View), `GET …/{id}/widgets` and `PATCH …/{id}/widgets/{widgetId}` read and change widgets (title, no-data texts,
top/bottom switch, row count, sizes, chart type, NORMAL/SELECTION/PDF and their settings). A View's layout, and the
filter bar's (the filter View), change with `PUT /views/{id}`. Every change takes the dashboard's `version` (body,
`?version=` or `If-Match`; 409 when it changed meanwhile) and raises it; the dashboard editor in KJUB refuses to save
over such a change. The rules are the editor's (400 otherwise): one table per View, a SELECTION or PDF widget alone in
its View, the last SELECTION widget stays while others depend on it. Who sees a dashboard (viewer groups, group
resolver, portal page, audience) stays with KJUB. The order is the wiring: SELECTION widgets stand in a column of their
own, in the dashboard's order, and each one's selection filters every other widget and the SELECTION widgets after it.

A field an OLAP `PUT` leaves out (or sends as `null`) is not changed; an empty text (`""`) clears a text field, such
as a view's `title`, `description` or `language` or a dynamic element's `description`, `script` or `orderProperty`
(since 2026-12-08; before, `""` was stored as is and nothing cleared such a field), as already a dimension's or
attribute's description. A view's `maxRows` 0 means no limit.

## 4. Lists and paging

One page shape for all APIs: `{"total": …, "offset": …, "limit": …, "items": […]}`. `total` counts what matches the
filters and the caller may see, before paging; `offset` is at least 0 (default 0), `limit` between 1 and 1,000 (default
100; an execution's log: default 1,000, at most 10,000).

Paged lists: ETL projects, components, executions and an execution's log; OLAP projects,
connections, dimensions, views, dynamic elements and dashboards (since 2026-11-20, before plain arrays). Short lists
that don't grow with the data stay arrays (OLAP cell formats, databases, reads, transfer copies; ETL schedules).

To find an object's id without listing everything, the OLAP lists take filters that compare exactly: `name` on all six,
`projectId` or `project` (the project's name) on all but projects, `connectionId` on views and dimensions, `connection`
(its name) on dimensions, `dimensionId` and `viewId` on dynamic elements. The view list returns the Views of KJUB's view list (`kind=view`, the
default); `kind=dashboard` lists the views inside dashboards, `kind=all` both. Every view carries its `kind` (`view`,
`dashboard`, `dashboardFilter`) and a dashboard's view its `dashboardId`: change those only together with their dashboard. Example: the dimension Product of the connection
olap in the project Hummingsun (a sample of the quick start), `GET /api/olap/dimensions?project=Hummingsun&connection=olap&name=Product`. Filtered by connection, the dimension list
first registers the database's dimensions that aren't managed yet (a new connection, a dimension a load just created), as
opening the connection in KJUB does. A filter that matches nothing answers an empty page. The ETL lists have their own filters (`q`, part of a name, among them), see the OpenAPI
description.

## 5. Data reads

| Read | Path | Answer | Limits |
|---|---|---|---|
| a component's data | `POST /api/etl/projects/{p}/{scope}/{name}/data` | CSV or XML in `data`, or `header` + `rows` (`format=json`) | `lines` (default 100, `0` all); up to `inlineRows` in memory, more, all, or XML streamed |
| an extract or transform not stored | `POST /api/etl/projects/{p}/adhoc/data` | as above; a query must be one read-only statement, the session is read-only where the database supports it. Needs the ETL permission `manage` | as above |
| a cube load's source against its cube | `POST /api/etl/projects/{p}/loads/{name}/reconcile` | sums per measure and, with `by`, per element of one more dimension, in the source and in the cube's base cells: `agrees`, the groups that differ, those only in the cube, those that agree. For a check after a scheduled load: `agrees` and `complete` both true (`complete`: both sides were read to their end). The same as the ETL MCP server's `reconcile_cube` | `maxRows` per side (at most 5,000,000), `timeout` seconds per read (default 300, at most 600: the answer comes after both, set the client's own timeout accordingly), `groups` listed (default 1,000, at most 10,000) |
| a saved view, an ad-hoc view layout | `POST /api/olap/data/views/{id}`, `/data/query` | `grid` or `records`, as KJUB computes it; each column names its whole header tuple and each row its outer members, where the view shows them once (a record key: the headers joined with ` / `, `Rechnung / Anzahl`) | `maxRows`, at most `viewRows`, and `offset` for the next page (while `truncated`, read on with `offset` + `count`; a later page takes longer, the rows before it are computed too); a layout selects at most `selectedElements`; an ad-hoc layout may use the global dynamic elements and, with `viewId`, that saved view's own ones (`·Frei`), to change one of its selections without saving it |
| a dashboard as a reader sees it | `POST /api/olap/data/dashboards/{id}` | per widget what it draws: a chart's labels and series (the Rest slice and the compression included), a table's rows, KPI cards, ranking and event list entries, or no data; the filter bar's values and warnings. `selections` (row dimension → element names) applies clicks on selection widgets as the page does; without it a widget's preselection is named (`preselects`), not applied | `rows` per widget (default 20, at most 500); `labelCount`/`seriesCount`/`rowCount` give the full sizes |
| the largest or smallest elements | `POST /api/olap/data/rank` | the elements below a parent (`depth` 1 its children, 0 all its base elements) by one measure, for one slice (`select`: dimension → element, left out = its single top): value, share of the parent's total (0.25 = 25 %), the element above, and the listed ones' sum. As the caller, with their access rules; the same as the KJUB MCP server's `rank_elements` | `limit` (default 10, at most 1,000); at most 20,000 elements compared |
| values of chosen elements | `POST /api/olap/data/values` | every combination of the elements in `select` (dimension → names; left out = its single top, named in `totalsUsed`), with their readable names. As the caller sees them and as KJUB computes them, dynamic elements too, which the raw cells don't. The same as `query_cells` | 100,000 cells |
| attributes of a dimension | `POST /api/olap/dimensions/{id}/attribute-values` | several OLAP and composite attributes at once, for `elements`, the children of `parent`, or from the top down. The same as `read_attributes` | `limit` (default 1,000, at most 10,000); `total` counts all |
| raw cells | `POST /api/olap/data/cells` | as the cube query: path and value per cell, streamed | `limit` optional |
| a cube extract's query | `POST /api/olap/data/cube-query` | path and value per cell, streamed | `limit` optional |
| a dimension | `GET /api/olap/dimensions/{id}/elements` (browse), `POST …/query` (extract filter, tree or flat, streamed) | elements with their `id` and attributes, only those the access rules of the caller's groups leave; browse's `attribute` also takes a synthetic (composite) attribute, a multi-column one's columns in `attributeValues` | browse: at most `browseElements` per level |
| client reads | `/api/client/v1/…` | see §3.12; a saved view as `/api/olap/data/views/{id}` gives it | 100,000 cells; a view as above, `max_rows` and `offset` |

An element's `id` is its number in the OLAP database: a cube's drill-through table stores it when the load keeps ids
(`<drillthrough ids="true"/>`), so `POST …/query` with `"format": "flat"` translates such a table. A dynamic element has none.

In the ETL API, values for variables sent with a read, and validating XML that is not stored, need `manage` as well: a variable is
put into a query or script as text. Without `variables` a read uses the project's values and needs `view`.

**One rule for the limits** (since 2026-11-20): an answer built in memory has a cap, a streamed answer none but the
caller's own `limit`/`lines`. Every data read answers `count` (rows or cells returned) and `truncated` (a limit cut it
short; an ETL count-only read has neither). The caps are settings, `colibri.api.limits.*` ([`deployment.md`](deployment.md)):

| Setting | Default | What |
|---|---|---|
| `inlineRows` | 10,000 | ETL data reads up to this many rows (offset + lines) in memory, more streamed |
| `viewRows` | 10,000 | rows of an OLAP view read |
| `browseElements` | 5,000 | elements per level of the element browser |
| `selectedElements` | 100,000 | selected elements of a layout submitted through the API |

A streamed answer is written while the read runs: the HTTP status is 200 before the end, so read the last fields
(`count`, `truncated`, and `execution` of an ETL read) to know how it ended. OLAP reads of all APIs run
under `colibri.olap.api.read.timeout` (240 s) and can be cancelled in the OLAP explorer; a dashboard is one read, with one limit
for all its widgets. A view or dashboard of a deactivated project answers 409 in every API.

## 6. Long-running work

One pattern for work that may outlast a request: **202 Accepted** means "started, not finished": the body says what
was started, and the table says where to look for the outcome. 200/201 means the work has ended (successfully or
not: an ETL execution that failed is a finished execution with its `status`, not an HTTP error).

| Work | Start | 202 when | Then |
|---|---|---|---|
| ETL execution (job, load, …) | `POST /api/etl/executions` (`start`, default true; `wait`, `timeout`) | `wait=true` and the execution has not ended within `timeout` seconds (default 60, at most 3,600); without `wait`: 201 at once | `GET /api/etl/executions/{id}?wait=true&timeout=…` (202 while it runs), its log `GET …/{id}/log`, stop `POST …/{id}/stop` |
| ETL data read in memory, metadata, outputs, test | `POST …/{scope}/{name}/data`, `/metadata`, `/outputs`, `/test` (`timeout`) | not ended within `timeout` | the execution's `id` in the answer, then as above; the data of a read that ended later is not delivered: read again |
| ETL data read, streamed (§5) | as above | never: 200 at once | `execution` last in the answer; no time limit; closing the connection stops the execution |
| OLAP read (any read of §5, `/api/client/v1`) | the read itself | never: it answers when done | 503 after `colibri.olap.api.read.timeout` (240 s) or a cancel; running reads in `GET /api/olap/reads`, cancel with `DELETE /api/olap/reads/{id}` (also in the OLAP explorer) |
| copy of an OLAP database from another installation | `POST /api/olap/transfer/copies/{name}` | always: it runs in the background | `GET /api/olap/transfer/copies` (its state); 409 while a copy of that name runs; 501 without the embedded engine (copies are part of the subscription) |
| conversion of the stored View layouts to version 2 | `POST /api/olap/views/layouts/conversion` (`projectId`, `dryRun`) | always: it runs in the background | `GET /api/olap/views/layouts/conversion` (counts, the layouts kept with the reason, selections that no longer resolve); 409 while one runs |

The ETL execution states, as `status` of an execution: queued and running (`finished: false`), then completed,
completed with warnings or errors, failed or stopped (`finished: true`, `errors`, `warnings`, `firstError`).

## 7. Backups and moving an installation

What each endpoint moves, and the verbs: a backup is downloaded with `GET` and restored with `PUT` on the same
path; lists that are exported and imported in a format of their own (the files of the list pages) use
`GET …/export` and `POST …/import`.

**Formats.** Project, user and portal backups, and the files of the list pages, are gzip-compressed XML:
`application/gzip`, named `….xml.gz`; their restore takes `application/gzip` or `application/octet-stream` (until
2026-12-15 they were labelled `application/zip` and named `.zip`, although they were never zip archives; such old
files restore as `application/octet-stream`). OLAP database backups and copies are zip archives
(`application/zip`).

| What | Download | Restore | Notes |
|---|---|---|---|
| a project (ETL components, views, dashboards, dynamic elements, …) | `GET /api/etl/projects/{p}/backup` | `PUT /api/etl/projects/{p}/backup`; several at once `PUT /api/etl/backups/projects` | replaces the project; without its OLAP data |
| users | `GET /api/etl/backups/users` (all, `?group=`, `?user=`) | `PUT /api/etl/backups/users` | with their groups and roles by name; found by user name and updated, else created |
| users' settings and favourites | `GET /api/etl/user-data` (one user: `GET /api/etl/user-data/{username}`) | `PUT /api/etl/user-data` | by names, not ids: what the target lacks is left out and listed; `PUT` replaces a user's settings and favourites, one favourite alone: `POST`/`DELETE /api/etl/user-data/{username}/favourites` |
| group files (export templates) | `GET /api/etl/group-files` (list), `GET /api/etl/group-files/{id}/content` | `PUT /api/etl/group-files/content` (by group and file name) | one file at a time |
| an OLAP database of the shared connection | `GET /api/olap/databases/{name}/backup` | `PUT /api/olap/databases/{name}/backup` | admin permission of the OLAP scope |
| the OLAP database of a project's connection | `GET /api/olap/connections/{id}/backup` | `PUT /api/olap/connections/{id}/backup` | what `SyncJob` moves with a project; admin permission of the OLAP scope |
| an OLAP database from another installation | — | `POST /api/olap/transfer/copies/{name}` | pulled by the target, see [`olap-copies.md`](olap-copies.md) |

**Moving an installation, in this order** (each step needs what the steps before brought):

1. A private part's own backups, if the installation has one.
2. Users: `PUT /api/etl/backups/users` (or let them log in once: a login brings their groups and roles). A user
   restore creates a group it does not find as an empty one.
3. Group files: `PUT /api/etl/group-files/content` per file (views name them as export templates).
4. Projects: `PUT /api/etl/backups/projects` or one by one, then their OLAP data: `PUT /api/olap/connections/{id}/backup`
   per connection, `PUT /api/olap/databases/{name}/backup` for databases of the shared connection (or copies,
   `/api/olap/transfer`).
5. User data: `PUT /api/etl/user-data` (favourites and settings point at projects, dashboards and groups by name).

Deactivated projects are not moved: deactivate them on the target by hand. Details per endpoint:
[§3.11](colibriweb-architecture.md#311-etl-rest-api-apietl) (`UserDataResource`, `BackupResource`),
[§3.7](colibriweb-architecture.md#37-olap-rest-api-apiolap).

## 8. Planning

Cubes with a plan dimension are planned through `/api/olap/planning` as in a View (KJUB help, *View*, Planning): the
permission `plan` (roles `planner`, `viewadmin`), the connection readable, and the embedded OLAP engine (the
subscription; otherwise 501). A cell is given as dimension name → element name; a dimension left out takes its single
top element. Every element of the cell must be within the caller's dimension access, and a total only when the caller
sees all of its parts (it is spread onto them); a copy needs access to the whole cube (403 otherwise).

| What | Endpoint | Notes |
|---|---|---|
| the planning cubes of a connection | `GET /api/olap/planning/cubes?connectionId=` | the actual element, the plan variants (`open` or `locked`, who edits one), the comparisons, measure and time dimensions, `mayPlan` |
| write a cell | `POST /api/olap/planning/write` | `value` with `kind` `SET_TO` (default), `CHANGE_BY`, `CHANGE_PERCENT`; a total `spread` `PROPORTIONAL` (default) or `EVENLY`, or `like` a reference (`reference`, default the actual element; `from`/`to` shift the period, e.g. `2026` → `2027`); answers the value before and after and the edit session |
| copy a version | `POST /api/olap/planning/copy` | `from` (the actual element or a variant) onto the open variant `to`; `kind` `CHANGE_PERCENT` (default, `value` 0: an exact copy), `SET_TO` or `CHANGE_BY` with `measure`; `period` (`dimension`, `from`, `to`) copies one period onto another; saved at once |
| the caller's edit sessions | `GET /api/olap/planning/sessions` | one per cube and variant written and not yet saved |
| save, undo | `POST /api/olap/planning/save`, `/undo` | all of the caller's API sessions, or those of `connectionId`, `cube`, `variant`; answer the sessions saved or undone; 409 when one can't be saved now: its changes are kept, try again |
| a cell's history | `POST /api/olap/planning/history` | the audit, newest first (`limit`, default 10) |

Writes go into an edit session of the caller's own, apart from their browser sessions: others see the values at once
but can't write the variant (409, "being edited by …") until it is saved or undone; it is saved by itself after 30
minutes without a write. The actual element, comparisons and locked variants are refused with 409. The KJUB MCP server
offers the same as tools (`list_planning_cubes`, `write_plan`, `copy_plan_version`, `save_plan`, `undo_plan`,
`plan_history`). Details: [§3.15](colibriweb-architecture.md#315-planning-in-cube-views-olapplan).

## 9. Checks and descriptions

What the MCP servers offer an AI model for designing and interpreting, the REST APIs offer a program (since 2026-12-24): one
class computes both answers. Where the table says `report`, the JSON answer carries the MCP tool's text (Markdown) in that
field beside the structured fields. Everything here only reads, except the job steps and the undo; `view` is enough unless noted.

| What | Endpoint | Notes | MCP tool |
|---|---|---|---|
| profile the data of an extract or transform | `POST /api/etl/projects/{p}/{scope}/{name}/profile`, `/adhoc/profile` (`xml`, or `connection` and `query`; `manage`) | per column type, empty and distinct values, range, the values where they are few; `dependencies`: which column is a level above which; `report` | `profile_data` |
| dry run of a cube load | `POST …/loads/{name}/check`, `/adhoc/check` (`xml`; `manage`) | `ok` and `complete`, `problems`, `notes`, per dimension column the unknown and consolidated values; `sourceXml` another source (`manage`); `report` | `check_cube_load` |
| check a job | `GET …/jobs/{name}/check` | `ok`, `problems`, `notes`, `schedule`; `report` | `check_job` |
| change a job's steps | `PATCH …/jobs/{name}/steps` (`add`, `after`, `remove`, `version`; `manage`) | steps as `load Sales`; validated and saved as a component's `PUT` | `edit_job` |
| the OLAP databases a project reaches | `GET …/olap?connection=` | cubes with their dimensions, dimensions with type, sizes, tops, attributes | `describe_olap` |
| what a connection's metadata can list | `GET …/connections/{name}/selectors` | selector → filters, for the connection's `metadata` read | `describe_connection` |
| follow an execution | `GET /api/etl/executions/{id}/progress?wait=&after=` | waits up to `wait` seconds (default 0, at most 300; earlier at the end or a new error); loads done, the new warnings and errors, the usual runtime; `after` from the last answer; `report` | `watch_execution` |
| analyse a log | `GET /api/etl/executions/{id}/analysis?level=&component=&text=&compare=` | messages grouped by pattern, against the last run without errors (`change`, `gone`); `report`. `component` and `text` also filter `…/{id}/log` | `analyze_log` |
| the component reference | `GET /api/etl/reference`, `/reference/{page}?section=` | Markdown; the outline of one type's XML also in `component-types?scope=&name=` | `read_reference`, `component_types` |
| find elements | `GET /api/olap/dimensions/{id}/search?text=&limit=` | by name or readable name, with `id`, parents, number of children and meaning | `find_elements` (without `id`) |
| describe a cube | `GET /api/olap/connections/{id}/cubes/{cube}/description` | Markdown | `describe_cube` |
| the designers' guides for the data | `GET /api/olap/connections/{id}/guides` | of the connection's project and of others on the same database | `read_guide` |
| the caller's changes, what they did, undo and redo | `GET /api/etl/changes`, `/api/olap/changes` (`source`, `type` and `object`, `limit`), `GET …/changes/{change}/comparison`, `POST …/changes/{change}/undo`, `/redo` (`manage`) | newest first; `source` is `WEB`, `REST` or `MCP`; `possible`, or `problem` with the reason; an object's changes go back newest first (409 otherwise, or when it was changed since), `next` names the one before; `report` | `list_changes`, `undo_component`, `undo_change`, `redo_change` |
| the KJUB help | `GET /api/olap/help`, `/help/{page}` | Markdown | `read_help` |

The other tools of the MCP servers have had their endpoints before: Views, dashboards, planning, components, variables, runs,
rankings (§5) and the comparison of a cube with its source (§5). The reverse is intended: renaming and copying components, creating projects, and
deleting Views and dashboards are offered by the REST APIs only.

**Undo covers each user's own changes, wherever they made them**: through these APIs, in the web interface or through an AI client. One request
is one change, also when it touches several objects (a rename with its references), and goes back as a whole. Recorded are project settings,
components, project variables, Views, dashboards, dimension settings, dynamic elements, composite attributes, access restrictions and cell
formats; what was deleted comes back with its ids. Not recorded are whole projects and OLAP connections (create, delete, copy, restore: use the backup),
global variables, schedules, files, runs and OLAP data (planning has its own undo, §8). Changes are kept 30 days, the last 200 of each user
(`colibri.undo.days`, `colibri.undo.max-changes`). A refusal is a 409 with the reason; `undo` of a delete needs `manage`, repeating one `admin`.
