# ETL components: jobs, project and script APIs

A job runs loads and other jobs. Shared options and concepts: [`common.md`](common.md). Index of all components:
[`README.md`](README.md).

Contents: [jobs](#jobs) · [the project](#the-project) · [script APIs](#script-apis)

Options that all jobs have, not repeated in the tables:

| Option | Values | Meaning |
|---|---|---|
| `failStatus` | `none`, `error`, `warning` | whether the job runs its next step after one with errors or warnings, see [below](#failstatus) (default: the installation's setting, `error`) |
| `logLevel` | `INFO`, `WARN`, `ERROR`, `DEBUG` | only messages of at least this level are stored for this job and what it runs |
| `variables/variable/@name`, `default` | | variables of the job with default values; a value given from outside wins |

### `failStatus`

| Value | The job |
|---|---|
| `error` | stops when a step ends with errors |
| `warning` | stops when a step ends with errors or warnings; the warnings then make the run fail |
| `none` | runs all its steps, whatever happened in the ones before |

- It holds for the job that has it, not for its sub-jobs: a sub-job without the option uses the installation's setting. So a job
  with `none` can run a sub-job that stops at its first error, and then the step that sends the mail.
- A step with `none` doesn't stop the job that runs it when it fails.
- A run in which a step failed ends as failed, also when the job went on.
- Stopping the run stops the job in any case, and so does a step whose configuration is invalid.

## Jobs

<!-- component: jobs/Standard -->
### Standard

The default job type.

**Purpose.** Runs loads and other jobs one after the other, in the order given. Use it as the normal way to
put the steps of a project into a sequence. For steps that may run at the same time there is `Parallel`, for
repetition `Loop`, for jobs of other projects `ExternalJob`.

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `executions/execution/@nameref` | reference | at least one | | the load or job to run |
| `executions/execution/@type` | `load`, `job` | yes | | what the reference names |
| `variables/variable/@name`, `variable/default` | | no | | variables of this job with their default values; a value given from outside (by the calling job or the execution) wins over the default |
| `failStatus` | `none`, `error`, `warning` | no | the installation's setting (`error`) | whether the job runs its next step after one with errors or warnings, see [above](#failstatus) |
| `logLevel` | `INFO`, `WARN`, `ERROR`, `DEBUG` | no | | only messages of at least this level are stored for this job and what it runs |

**Example**

```xml
<job name="default" type="Standard">
  <executions>
    <execution type="load" nameref="Customer_Load" />
    <execution type="load" nameref="Sales_Load" />
  </executions>
</job>
```

**Notes**

- A job cannot include itself.
- **Outdated:** `execution` directly below `job`, without `executions`. It is read only for backward compatibility
  and will be removed; write `executions/execution`. This applies to every job type.
- Sub-jobs run on the same thread as the job, one after the other; when a sub-job fails, the following steps
  are not run, unless [`failStatus`](#failstatus) says otherwise. Loads run directly in the job's own context.
- When the execution is stopped, the remaining steps are skipped.

<!-- component: jobs/Parallel -->
### Parallel

**Purpose.** Like `Standard`, but steps marked as parallel run at the same time. Use it when independent
loads or jobs can save time by running together.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `executions/execution/@nameref`, `@type` | | at least one | the loads and jobs to run |
| `execution/@parallel` | boolean | no | `true`: this step runs together with the neighbouring parallel steps; steps without it run alone, in their place in the order |

**Example**

```xml
<job name="Dimensions" type="Parallel">
  <executions>
    <execution type="load" nameref="Customers" parallel="true" />
    <execution type="load" nameref="Products" parallel="true" />
    <execution type="load" nameref="Measures" />
  </executions>
</job>
```

**Notes**

- A parallel step runs as an execution of its own and its messages appear under the job's execution.
- The job waits until all parallel steps have finished before it continues.

<!-- component: jobs/Loop -->
### Loop

**Purpose.** Runs its steps once for every row of a source. The row's columns are set as variables of the
same names, so the steps can use them, for example in a query or a file name. Use it to run the same loads
for each company, month or file.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `loops/loop/@nameref`, `@format` | | yes | | the source of the loop rows; exactly one. Each column must be defined as a variable |
| `executions/execution/@nameref`, `@type` | | exactly one | | the load or job run for each row; for several steps, a job that runs them |
| `enableCCC` | boolean | no | `false` | let the runs reuse cached sources that do not depend on the loop variables |

**Example**

```xml
<job name="PerCompany" type="Loop">
  <loops>
    <loop nameref="Companies" />
  </loops>
  <executions>
    <execution type="load" nameref="OrdersCube" />
  </executions>
</job>
```

**Notes**

- An empty loop source runs nothing.
- To loop inside a source instead of a job, there is the `TableLoop` transform.

<!-- component: jobs/LoopParallel -->
### LoopParallel

**Purpose.** A `Loop` whose runs execute at the same time.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `loops/loop`, `executions/execution` | | yes | as `Loop` |
| `execution/@parallel` | boolean | no | as `Parallel` |
| `bulksize` | number | no | how many loop rows run at the same time; only with parallel steps |

**Example**

```xml
<job name="PerCompanyParallel" type="LoopParallel">
  <loops>
    <loop nameref="Companies" />
  </loops>
  <executions>
    <execution type="load" nameref="OrdersExport" parallel="true" />
  </executions>
  <bulksize>4</bulksize>
</job>
```

<!-- component: jobs/ExternalJob -->
### ExternalJob

**Purpose.** Runs a job or load of another project, and can give it variable values. Use it to build an
overall process from projects that each do one thing, and to reuse a project with different parameters.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `project` | text | yes | the other project |
| `executions/execution/@nameref`, `@type` | | exactly one | the job or load of that project |
| `variables/variable/@name`, `default` | | no | values for the called project's variables |

**Example**

```xml
<job name="Geography" type="ExternalJob">
  <project>MasterData</project>
  <executions>
    <execution type="job" nameref="default" />
  </executions>
  <variables>
    <variable name="Year">
      <default>2026</default>
    </variable>
  </variables>
</job>
```

**Notes**

- A job cannot call itself.

<!-- component: jobs/Groovy -->
### Groovy

**Purpose.** A job written as a Groovy script. The script decides what runs, in which order and under which
conditions, through the script APIs below: run loads and jobs, test a result, read a source, send mail. Use it
when a process needs logic: conditions, error handling, loops with decisions.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `jobscript` | Groovy | yes | the script |

**Example**

```xml
<job name="default" type="Groovy">
  <jobscript>
    def state = API.executeLoad("Customer_Load")
    if (state.isOK()) {
      API.executeLoad("Sales_Load")
    }
  </jobscript>
</job>
```

**Notes**

- `LOG` is available in the script for messages to the execution log.
- Scripts run with restrictions on what they may call, and a stop request interrupts a running script.
- The state object returned by the `execute...` and `test...` methods has `isOK()`, `getStatus()`,
  `getErrors()`, `getWarnings()`, `getLog()` and `getLog(logLevel)`, `getStartDate()`, `getStopDate()` and
  `getData()`.

<!-- component: jobs/RemoteJob (proclos) -->
### RemoteJob

**Purpose.** Runs a job on another colibri installation and waits for it. The execution's messages, from level
INFO on, appear in the local execution. If the run there ends with errors or is stopped, this job fails.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `host`, `port` | text | `host` | the other installation: its URL, or its name for `https`; the port if it isn't part of the URL |
| `user`, `password` | text | yes | a user of that installation |
| `oidcRealm`, `clientId`, `clientSecret` | text | yes | the URL of the Keycloak realm to log in at, and the client |
| `locator` | text | yes | what to run there, as `project.jobs.name` (or `project.loads.name`) |
| `ssl` | `verify`, `trust`, `off` | no | how the certificates of the other installation and its Keycloak are checked; `trust` accepts them without verification, for this job only |
| `variables/variable` | | no | values passed to the remote job |

**Example**

```xml
<job name="RunOnProduction" type="RemoteJob">
  <host>bi.example.com</host>
  <user>etl-runner</user>
  <password encrypted="false">secret</password>
  <clientId>colibri</clientId>
  <clientSecret encrypted="false">secret</clientSecret>
  <oidcRealm>https://login.example.com/realms/example</oidcRealm>
  <locator>Sales.jobs.default</locator>
</job>
```

**Notes**

- Stopping this job doesn't stop the run on the other installation.

<!-- component: jobs/SyncJob (proclos) -->
### SyncJob

**Purpose.** Copies content between this colibri installation and another one: projects, OLAP databases, user
groups and portal entities. Use it to bring a stage installation's content to production, or production data
back to stage.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `host`, `port`, `user`, `password`, `oidcRealm`, `clientId`, `clientSecret`, `ssl` | | as `RemoteJob` | | the other installation |
| `sync/@direction` | `LocalToRemote`, `RemoteToLocal` | no | `LocalToRemote` | `LocalToRemote`: from this installation to the other one; `RemoteToLocal`: the other way |
| `sync/@schedules` | `guarded`, `file` | no | `guarded` | how the target takes the copied projects' job schedules. `guarded`: a job new there arrives manual and, if this project runs it by itself (scheduled or as a service), is marked there as waiting for someone to switch it on; a job that exists there keeps its schedule. `file`: every job takes the schedule of this copy, and runs by it at once |
| `sync/projects/project` | text | no | | projects to copy |
| `sync/olapdata/database` | text | no | | OLAP databases to copy |
| `sync/users/group` | text | no | | user groups to copy |
| `sync/portal/name` | text | no | | the portal's groups and producers to copy, by name; an empty `portal` element copies all |

**Example**

```xml
<job name="ToProduction" type="SyncJob">
  <host>bi.example.com</host>
  <user>etl-runner</user>
  <password encrypted="false">secret</password>
  <clientId>colibri</clientId>
  <clientSecret encrypted="false">secret</clientSecret>
  <oidcRealm>https://login.example.com/realms/example</oidcRealm>
  <sync direction="LocalToRemote" schedules="guarded">
    <projects>
      <project>Sales</project>
    </projects>
  </sync>
</job>
```

**Notes**

- The user this job runs as needs the role `etladmin` here, too, as stored at their last login in the browser. A
  user who only ever came with an API token has no stored role: the job fails with "Not authorized".

## The project

<!-- component: projects/default -->
### default

**Purpose.** The project itself: the container of everything above. There is one project type.

| Option | Type | Meaning |
|---|---|---|
| `@name` | text | the project's name |
| `headers/header/comment` | text | the project's description |
| `variables/variable/@name`, `default`, `comment` | | the project's variables with default values; `default/@encrypted` stores a value encrypted |
| `connections`, `extracts`, `transforms`, `loads`, `jobs` | | the components |
| `@version` | text | the format version, written by the designer |
| `@format`, `@olapId` | | **outdated**: not in use, to be removed |

**Notes**

- Testing a project tests all its loads.
- `alias_maps` (alias maps defined once and referred to by name) exists but is not in use;
  it needs testing before use.

## Script APIs

Script APIs are objects available in Groovy scripts: in `Groovy` jobs and in `Groovy` functions. Each is
reached through a fixed name. They are not components of a project file.

<!-- component: scriptapis/JobAPI -->
### JobAPI (`API` in job scripts)

**Purpose.** Controls executions from a job script.

| Methods | Meaning |
|---|---|
| `executeLoad(name)`, `executeJob(name)`, both also with `(name, logLevel)` | run a load or job of the project and return its state |
| `executeExternalJob(project, name)` | run a job of another project |
| `executeParallelLoad(name)`, `executeParallelJob(name)`, also with `logLevel` | start one in parallel and return a handle; `get()` on it waits for the result |
| `executeSource(name)` | run an extract or transform by itself |
| `testLoad(name)`, `testJob(name)`, `testSource(name)`, `testConnection(name)` | test a component without running it |
| `getJobState()` | the state of the running job: errors and warnings so far |
| `isExecutable()` | `false` once the execution has been asked to stop |
| `getConnection(name)`, `getLoadConnection(name)` | the opened connection, for direct use |
| `getConnectionMetadata(name, selector, properties)` | what the `Metadata` extract delivers |
| `initSource(name)`, `initSource(name, format, size)`, `getSource(name)` | read a source row by row in the script |
| `getMailer()` | send mail |
| `getLocalFilesDir()` | the directory of the installation's local files |
| `setProperty(name, value)`, `getProperty(name)` | values kept for the duration of the execution |
| `stopServices(locator)` | stop a running service execution |

An error in a method of `API`, `OLAP` or `DRILL` that the script isn't told of by an exception, such as a source that can't be
read or a column that isn't there, fails the job. The script runs on, but starts no further steps, unless the job has
`failStatus` `none`. The job ends when everything it started in parallel has ended, also after an error in the script.

<!-- component: scriptapis/FunctionAPI -->
### FunctionAPI (`API` in function scripts)

**Purpose.** Gives a `Groovy` function access beyond its inputs.

| Methods | Meaning |
|---|---|
| `getRowCount()` | the number of the row being processed |
| `getCalculationCount()` | how often the function has been evaluated |
| `initSource(name)`, `getSource(name)` | read another source |
| `getConnection(name)` | an opened connection |
| `setProperty`, `getProperty`, `setMapEntry`, `getMapEntry` | values kept between rows |
| `isNumeric(text)` | whether a text is a number |

<!-- component: scriptapis/FilterAPI -->
### FilterAPI (`API` in filter scripts)

**Purpose.** For scripts used as filter conditions.

| Methods | Meaning |
|---|---|
| `isPresentInSource(source, value, column)`, also with `format` | whether the value occurs in that column of another source; the source is read once and remembered |

Filter scripts are not in use at present, and their future is undecided.

<!-- component: scriptapis/OlapAPI -->
### OlapAPI (`OLAP`)

**Purpose.** Direct work on an OLAP connection from a script.

| Methods | Meaning |
|---|---|
| `data(connection, cube, coordinates)` | the value of one cell |
| `getElementByName(connection, dimension, element)`, `getElementById(...)` | an element |
| `erename(connection, dimension, oldName, newName)` | rename one or several elements |
| `clearCube(connection, cube)` | remove all values of a cube |
| `backupDatabase(...)`, `restoreDatabase(...)`, `backupDatabases(...)`, `restoreDatabases(...)` | save and restore OLAP databases |
| `convertCurrency(connection, cube, date, from, to, amount)` | convert an amount with the rates of a currency cube (dimensions `Time` and `Currencies`, rates against EUR); a missing rate is an error |
| `getConnection(connection)`, `getDatabase(connection)` | the connection's objects, for anything else |
| `setLogLevel(level)` | how much the API logs |
| `compareStructures(...)`, `migrateToFlux(...)`, `shutdownServer(connection)` | for the move from the legacy OLAP server; **outdated** once that is done. The first two take the name of a [`Palo`](connections.md#palo) connection (the old server) and compare it with, or copy it into, this installation's OLAP engine |

<!-- component: scriptapis/DrillthroughAPI (proclos) -->
### DrillthroughAPI (`DRILL`)

Available in job scripts.

**Purpose.** Maintains the drill-through data that `Cube` loads store.

| Methods | Meaning |
|---|---|
| `clearDrillthroughData(schema, table)` | delete the rows of a drill-through table; the names as the table has them, upper and lower case count (usually the cube's name, e.g. `Sales`) |
| `removeDrillthrough(key)` | drop a drill-through store (`database.cube`) with its table |
| `createDistributedStore(key, shardingDimension, sourceIdAttribute)` | for a cube that combines several existing cubes (a meta cube, named `…_All`): instead of copying their drill-through data, a drill-through request on the combined cube is passed on, in parallel, to the drill-through data of the source cubes. This is faster and avoids keeping the data twice |

<!-- component: scriptapis/ProjectAPI (proclos) -->
### ProjectAPI (`PROJECT`)

Available in job scripts.

**Purpose.** Reads the settings of the project the job belongs to, for example to mail a result to the
project's contact.

| Methods | Meaning |
|---|---|
| `getName()` | the name of the project |
| `getContactOnError()` | the address of "Contact on error" of the project settings; `null` if none is set |
| `getContactPerson()` | "Contact person" of the project settings |

```groovy
state = API.executeJob("Nightly");
log = state.getLog("WARN");          // errors and warnings of the run so far
if (!log.trim().isEmpty() && PROJECT.getContactOnError() != null) {
    mailer = API.getMailer();
    mailer.addRecipient(PROJECT.getContactOnError());
    mailer.setSubject(PROJECT.getName() + ".Nightly: " + state.getErrors() + " errors, " + state.getWarnings() + " warnings");
    mailer.setMessage(log);
    mailer.send();
}
```
