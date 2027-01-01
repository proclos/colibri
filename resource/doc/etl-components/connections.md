# ETL components: connections

A connection says where data is read from or written to. Shared options and concepts: [`common.md`](common.md). Index of
all components: [`README.md`](README.md).

Contents: [external connections](#external-connections) · [OLAP](#olap-connections) ·
[relational databases](#relational-databases) · [files](#files) · [services and messaging](#services-and-messaging) ·
[colibri's own data](#colibris-own-data)

## External connections

A connection of any type can, instead of its own options, refer to a connection defined in another project. The
attribute `external="true"` marks it; without it the connection is read as an ordinary one and the reference is not followed.

```xml
<connection name="shop" type="Mysql" external="true">
  <external>
    <project>Globals*</project>
    <connection nameref="shop" />
  </external>
</connection>
```

| Option | Required | Meaning |
|---|---|---|
| `external/project` | yes | the project that defines the connection |
| `external/connection/@nameref` | yes | the connection's name in that project |

This keeps hosts and credentials in one place. It is the usual form for database connections.

**Variables.** The referenced connection's options may contain variables. Its own project's variables are the
defaults; the variables of the project that uses the connection, and those of the execution, override them. So the
defining project can hold the host (`${shop-host}`) and the using project the part that differs per project, such as
a database name (`shop_${year}`).

**One project per installation.** Keep the connections that name an installation's outside systems (database hosts,
message queues, file stores) and their variables in a project of their own, for example `Globals*`, and refer to
them from the other projects. Moving a project to another installation (backup and restore, `SyncJob`) then carries
only the reference, and the target installation's own connections apply. That project itself is not moved between
installations; a clone of a whole installation copies it, so check its values on the clone.

**Certificates (`ssl`).** Connections that talk to an https server have the option `ssl`. `verify` and `off` check
the server's certificate and name as Java does, against the certificate authorities Java trusts. `trust` accepts the
server's certificate without any check, its name included, for that connection only: other connections still check
theirs. Use `trust` for a test server with a self-signed certificate. For a company's own certificate authority, add
it to Java's trust store instead, so that `verify` accepts its certificates (see the deployment documentation).

## OLAP connections

<!-- component: connections/Olap -->
## Olap

**Purpose.** Names an OLAP database of the installation: the one that cube, dimension and rule extracts read
from and that cube, dimension and rule loads write to. Use it for every access to colibri's own OLAP data.
The OLAP engine itself belongs to the installation; a connection only chooses the database.

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `database` | text | yes | | the OLAP database |

**Outdated options.** `host`, `port`, `user`, `password`, `ssl`, `timeout` and `connectionType` belong to the
legacy OLAP server and its replacement phase. They have no effect or will be removed with the legacy server.

**Example**

```xml
<connection name="olap" type="Olap">
  <database>Sales</database>
</connection>
```

**Notes**

- Testing the connection warns when the database does not exist; a dimension load can create it.

<!-- component: connections/Jedox -->
## Jedox

**Deprecated, marked for removal.** The same as `Olap`, under an old name. Use `Olap`.

**Example**

```xml
<connection name="olap" type="Jedox">
  <database>Sales</database>
</connection>
```

<!-- component: connections/Palo -->
## Palo

**Purpose.** Connects to a Palo or Jedox OLAP server of its own, outside this installation, with a user and a
password. Cube and dimension extracts read from it; cube and dimension loads write to it. For the installation's
own OLAP data use `Olap`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `host` | text | yes | | the server |
| `port` | text | no | `7777` | the server's port |
| `database` | text | yes | | the OLAP database |
| `user`, `password` | text | no | | credentials; the password is encrypted on save ([common options](common.md#3-references)) |
| `ssl` | `verify`, `trust`, `off` | no | `verify` | no effect: the connection talks unencrypted to the server's port |
| `timeout` | number | no | | seconds until the server answers |

- **One session per execution:** the connection logs in when an extract or load first uses it and logs out when
  the execution ends.
- **Rules** of the server's cubes are kept as the server has them (a cube load can deactivate them while it
  writes).

**Example**

```xml
<connection name="planning" type="Palo">
  <host>olap.example.com</host>
  <port>7777</port>
  <database>Planning</database>
  <user>etl</user>
  <password encrypted="false">secret</password>
</connection>
```

## XMLA servers

`OlapXmla` and `Lucanet` read from an OLAP server of another vendor through XMLA. They are read-only: a load
with such a connection is refused when the project starts. Like `Palo`, each opens its connection on first use
and closes it when the execution ends. Both also take `timeout` (seconds).

<!-- component: connections/OlapXmla -->
## OlapXmla

**Purpose.** The connection to any OLAP server that offers XMLA (XML for Analysis), to read its cubes and
dimensions with the cube and dimension extracts. Tested with Mondrian (eMondrian) and Eclipse Daanse.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `host` | text | yes | | the XMLA service's URL, for example `https://olap.example.com/xmla` |
| `database` | text | yes | | the catalog |
| `user`, `password` | text | no | | credentials; the password is encrypted on save ([common options](common.md#3-references)) |
| `ssl` | `verify`, `trust`, `off` | no | `verify` | for an `https` URL: `trust` accepts the server's certificate without verification (see Certificates above) |
| `timeout` | seconds | no | | seconds until the server answers |

- **Read-only**: cubes and dimensions are read, never written.
- **User and password** are sent to the server (HTTP Basic authentication) when a user is set.
- **A dimension** is the members of its default hierarchy. An element's name is the member's unique name, for
  example `[Store].[USA].[CA]`; its caption is the attribute `Name`. The member properties of each level are the
  dimension's attributes, with their values.
- **Each cube has its own dimensions**: two cubes' dimensions of the same name can differ, so a cube extract uses
  the cube's.
- **Reading cells**: a dimension without a filter contributes all its elements (only the base elements when the
  extract reads base elements only), as with the other OLAP connections. Until November 2026 such a dimension was
  aggregated instead.

**Example**

```xml
<connection name="mondrian" type="OlapXmla">
  <host>https://olap.example.com/xmla</host>
  <database>FoodMart</database>
  <user>reader</user>
  <ssl>verify</ssl>
</connection>
```

<!-- component: connections/Lucanet -->
## Lucanet

**Purpose.** An XMLA connection to a LucaNet server. The URL is built as
`http(s)://<host>:<port>/xmla/database=<database>`; `https` unless `ssl` is `off`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `host` | text | yes | | the LucaNet server |
| `port` | text | no | | its port, if not the protocol's |
| `database` | text | yes | | the LucaNet database, part of the URL |
| `virtualDB` | text | yes | | the catalog that the extracts address |
| `timeout` | seconds | no | | seconds until the server answers |
| `user`, `password` | text | yes | | the LucaNet user; the password is encrypted on save ([common options](common.md#3-references)) |
| `ssl` | `verify`, `trust`, `off` | no | `verify` | `trust` accepts the server's certificate without verification (see Certificates above); `off` uses `http` |

**Example**

```xml
<connection name="lucanet" type="Lucanet">
  <host>lucanet.example.com</host>
  <port>443</port>
  <database>Consolidation</database>
  <virtualDB>Group</virtualDB>
  <user>reader</user>
  <password encrypted="false">secret</password>
</connection>
```

## Relational databases

All relational connections share these options. A relational connection is used by the `Relational` and
`RelationalTable` extracts, the `Relational` and `RelationalSQL` loads, and as drill-through target of the
`Cube` load.

| Option | Type | Default | Meaning |
|---|---|---|---|
| `host` | text | | the database server |
| `port` | text | per type | the database server's port |
| `database` | text | | the database (or file, for the file-based types) |
| `user`, `password` | text | | credentials; the password is encrypted on save ([common options](common.md#3-references)) |
| `encoding` | text | | the character encoding of the data; set it when the database does not deliver UTF-8, so that it is converted |
| `fetch` | `buffered`, `full` | `buffered` | `buffered`: rows are streamed as they are read. `full`: the whole result is read into memory before the first row is delivered; for JDBC drivers that cannot stream on an open cursor |
| `parameters/parameter` | name and value | | additional properties passed to the JDBC driver, appended to the connection URL |
| `mode` | per type | | only for the file-based databases: how the database is opened |

Which options are required differs per type and is listed there.

<!-- component: connections/Mysql -->
### Mysql

**Purpose.** A MySQL database. Required: `host`, `port` (default 3306), `database`, `user`.

**Example**

```xml
<connection name="shop" type="Mysql">
  <host>db.example.com</host>
  <port>3306</port>
  <database>shop</database>
  <user>etl</user>
</connection>
```

**Notes**

- `zeroDateTimeBehavior=convertToNull` and `serverTimezone=UTC` are added to the connection unless given as
  `parameters`.
- With `fetch` `buffered` (the default), rows are streamed one by one from the server. While they are, the connection can do nothing
  else: a transform that reads two sources of one connection at the same time, such as a `TableJoin`, fails with "Streaming
  result set … is still active". Give one of them a `cache` (`disk`), or set `fetch` to `full`.
- Schemas are not supported: tables are addressed by database.

<!-- component: connections/MariaDB -->
### MariaDB

**Purpose.** A MariaDB database, with the MariaDB JDBC driver. Options and behaviour as `Mysql`. With `fetch` `buffered`, rows are
streamed from the server 500 at a time.

**Checked with** MariaDB 11: reads with the `Relational` and `RelationalTable` extracts, and the `Relational` load
creating a table, adding and updating rows.

**Example**

```xml
<connection name="shop" type="MariaDB">
  <host>db.example.com</host>
  <port>3306</port>
  <database>shop</database>
  <user>etl</user>
</connection>
```

<!-- component: connections/Postgresql -->
### Postgresql

**Purpose.** A PostgreSQL database. Required: `host`, `port` (default 5432), `database`, `user`.

**Example**

```xml
<connection name="erp" type="Postgresql">
  <host>db.example.com</host>
  <port>5432</port>
  <database>erp</database>
  <user>etl</user>
</connection>
```

<!-- component: connections/Oracle -->
### Oracle

**Untested.** colibri doesn't ship a JDBC driver for Oracle: the administrator places Oracle's driver in the
installation's directory for JDBC drivers (`/opt/colibri/jdbc-drivers`, described in the deployment guide). This
type has not been run against a Oracle server with this version.

**Purpose.** An Oracle database (thin driver). Required: `host`, `port` (default 1521), `database` (service
name or SID), `user`.

**Example**

```xml
<connection name="erp" type="Oracle">
  <host>oracle.example.com</host>
  <port>1521</port>
  <database>ERP</database>
  <user>etl</user>
</connection>
```

**Notes**

- The connection is first tried with the database as service name, then as SID.

<!-- component: connections/Sqlserver -->
### Sqlserver

**Purpose.** A Microsoft SQL Server database. Required: `host`, `port` (default 1433), `database`, `user`.

**Example**

```xml
<connection name="crm" type="Sqlserver">
  <host>sql.example.com</host>
  <port>1433</port>
  <database>CRM</database>
  <user>etl</user>
  <parameters>
    <parameter name="encrypt">true</parameter>
  </parameters>
</connection>
```

**Notes**

- Without user and password, or with the parameter `integratedSecurity=true`, Windows authentication is used.
- A query that starts with `exec` (a stored procedure) is supported by the `Relational` extract.

<!-- component: connections/GenericDB -->
### GenericDB

**Purpose.** Any database with a JDBC driver, addressed by its JDBC URL. Use it when there is no type of its own for
the database. colibri ships the drivers for H2, HSQLDB, MariaDB, MySQL, PostgreSQL, SQL Server and SQLite; the
administrator adds others to the installation's directory for JDBC drivers (`/opt/colibri/jdbc-drivers`, described in
the deployment guide).

| Option | Type | Required | Meaning |
|---|---|---|---|
| `url` | text | yes | the JDBC URL |
| `driver` | text | no | the driver's class name; if it is the driver of a known type, that type's SQL dialect is used; otherwise the start of the URL decides (`jdbc:mysql:`). Only for databases of a type that can be written to can the `Relational` load use the connection |
| `user`, `password`, `encoding`, `parameters` | | no | as above |

**Example**

```xml
<connection name="warehouse" type="GenericDB">
  <url>jdbc:postgresql://dwh.example.com:5432/dwh</url>
  <driver>org.postgresql.Driver</driver>
  <user>etl</user>
</connection>
```

<!-- component: connections/Db2 -->
### Db2

**Untested.** colibri doesn't ship a JDBC driver for Db2: the administrator places IBM's driver in the
installation's directory for JDBC drivers (`/opt/colibri/jdbc-drivers`, described in the deployment guide). This
type has not been run against a Db2 server with this version.

**Purpose.** An IBM Db2 database. Options as in the table above; none is declared required.

**Example**

```xml
<connection name="host" type="Db2">
  <host>db2.example.com</host>
  <port>50000</port>
  <database>SAMPLE</database>
  <user>etl</user>
</connection>
```

<!-- component: connections/Maxdb -->
### Maxdb

**Untested.** colibri doesn't ship a JDBC driver for MaxDB: the administrator places SAP's driver in the
installation's directory for JDBC drivers (`/opt/colibri/jdbc-drivers`, described in the deployment guide). This
type has not been run against a MaxDB server with this version.

**Purpose.** A SAP MaxDB database. Options as in the table above; none is declared required.

**Example**

```xml
<connection name="sap" type="Maxdb">
  <host>maxdb.example.com</host>
  <port>7210</port>
  <database>MAXDB</database>
  <user>etl</user>
</connection>
```

<!-- component: connections/Ingres -->
### Ingres

**Untested.** colibri doesn't ship a JDBC driver for Ingres: the administrator places Actian's driver in the
installation's directory for JDBC drivers (`/opt/colibri/jdbc-drivers`, described in the deployment guide). This
type has not been run against a Ingres server with this version.

**Purpose.** An Ingres database. Options as in the table above; none is declared required.

**Example**

```xml
<connection name="legacy" type="Ingres">
  <host>ingres.example.com</host>
  <port>21064</port>
  <database>legacy</database>
  <user>etl</user>
</connection>
```

<!-- component: connections/Hsqldb -->
### Hsqldb

**Purpose.** An HSQLDB database, either as a file on the server or on an HSQLDB server.

| Option | Values | Meaning |
|---|---|---|
| `database` (required) | | the database file's path (`Embedded`) or the database name (`Server`) |
| `mode` | `Embedded`, `Server` | `Embedded`: a file opened by colibri itself; `Server`: a running HSQLDB server at `host` and `port` |

**Example**

```xml
<connection name="local" type="Hsqldb">
  <database>/data/hsqldb/local</database>
  <mode>Embedded</mode>
</connection>
```

<!-- component: connections/H2 -->
### H2

**Purpose.** An H2 database: a file on the server, an H2 server, or a database in memory.

| Option | Values | Meaning |
|---|---|---|
| `database` (required) | | the database file's path or name |
| `mode` | `Embedded`, `Server_Tcp`, `Memory` | `Embedded`: a file opened by colibri; `Server_Tcp`: an H2 server at `host` and `port`; `Memory`: exists only while the connection is open |

**Example**

```xml
<connection name="work" type="H2">
  <database>work</database>
  <mode>Memory</mode>
</connection>
```

**Notes**

- The aggregate functions `FIRST` and `LAST` are added to the database when it is opened.

<!-- component: connections/H2Memory -->
### H2Memory

**Purpose.** An H2 database in memory only: `H2` restricted to the mode `Memory`.

**Example**

```xml
<connection name="scratch" type="H2Memory">
  <database>scratch</database>
  <mode>Memory</mode>
</connection>
```

<!-- component: connections/Sqlite -->
### Sqlite

**Purpose.** An SQLite database file. Required: `database`, the file's path; the folder must exist, the file is made if
there is none.

SQLite has no types for dates and booleans. The `Relational` load stores them as text: `2026-12-30`,
`2026-12-30 10:11:12.0`, `true`. Numbers keep their decimals.

**Example**

```xml
<connection name="sensors" type="Sqlite">
  <database>/data/sensors.db</database>
</connection>
```

## Files

File connections share these options:

| Option | Type | Default | Meaning |
|---|---|---|---|
| `location` | `FileSystem`, `URL`, `FileManager`, `S3`, `SFTP` | | where the file lives, see below; required |
| `database` | text | | the file, in the form the location needs |
| `user`, `password` | text | | credentials for the location (for `S3` the access key and secret, for `SFTP` the account); the password is encrypted on save ([common options](common.md#3-references)) |
| `ssl` | `verify`, `trust`, `off` | `off` | for `URL`: how the server's certificate is checked, see Certificates above; for `SFTP`: `trust` accepts any host key |
| `encoding` | text | | the file's character encoding |

| `location` | Where | Form of `database` |
|---|---|---|
| `FileSystem` | the server's file system | a path |
| `URL` | a web address | the address |
| `FileManager` | colibri's own file manager: files uploaded by a user or shared with a group, kept in colibri's database | `filename` |
| `S3` | an S3 bucket | `path/filename@bucket` |
| `SFTP` | an SFTP server | `sftp://host/path/filename` |

`URL` and `SFTP` give up after 30 seconds when the server does not accept the connection, and `URL` after 10 minutes
without any data; an administrator can change both. Connections with different logins do not share cookies.

<!-- component: connections/File -->
### File

The default connection type.

**Purpose.** A delimited text file (CSV). Read with the `File` extract, written with the `File` load.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `location`, `database`, `user`, `password`, `ssl`, `encoding` | | `location`, `database` | | as above |
| `delimiter` | text | yes | `;` | the column separator; `\t` for a tab |
| `quote` | text | no | `"` | the character that encloses values |
| `enableEscape` | boolean | no | `true` | treat the backslash inside quoted values as escape character |
| `header` | boolean | no | `true` | whether the first line holds the column names |
| `skip` | number | no | `0` | lines to skip at the beginning of the file |
| `start`, `end` | number | no | | first and last line to read, counted without regard to the header |
| `columns` | number | no | | number of columns to read |

**Example**

```xml
<connection name="Orders_file" type="File">
  <location>FileSystem</location>
  <database>orders/Orders.csv</database>
  <header>true</header>
  <delimiter>,</delimiter>
  <quote>"</quote>
  <encoding>UTF-8</encoding>
</connection>
```

**Notes**

- A file connection can be queried with SQL by the `File` extract: the file is then loaded into colibri's
  working database first.

<!-- component: connections/Directory -->
### Directory

**Purpose.** A directory, to work on several files: the list of its files can be read as rows (file name, is
directory, last modified, hidden, readable, writable, executable, absolute path), typically to loop over the
files.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `location`, `database`, `user`, `password`, `ssl`, `encoding` | | `location`, `database` | | as above; `database` is the directory |
| `pattern` | regular expression | no | | only files whose name matches |
| `recursive` | boolean | no | `false` | include sub-directories |

**Example**

```xml
<connection name="Inbox" type="Directory">
  <location>FileSystem</location>
  <database>inbox</database>
  <pattern>.*\.csv</pattern>
  <recursive>false</recursive>
</connection>
```

<!-- component: connections/ExcelFile -->
### ExcelFile

**Purpose.** An Excel workbook (`.xlsx`), read with the `Excel` extract.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `location`, `database`, `user`, `password`, `ssl` | | `location`, `database` | | as above |
| `memoryOptimised` | boolean | no | `true` | read the workbook as a stream, which needs little memory; `false` loads it completely and also reads the old `.xls` format (deprecated) |

**Example**

```xml
<connection name="Budget_xlsx" type="ExcelFile">
  <location>FileManager</location>
  <database>Budget2026.xlsx</database>
</connection>
```

**Notes**

- A `password` without a `user` is taken as the workbook's own password, not the location's.
- The loads `Excel` and `ExcelMulti` accept any host key of an `SFTP` server unless `ssl` is set to `verify` or `off`.

<!-- component: connections/XmlFile -->
### XmlFile

**Purpose.** An XML document, read with the `Xml` and `XmlTree` extracts and written with the `Xml` and
`XmlTree` loads.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `location`, `database`, `user`, `password`, `ssl`, `encoding` | | `location`, `database` | | as above |
| `xsd` | file | no | | a schema (XML Schema 1.0) the document is validated against; it also guides how the `Xml` load builds a document |
| `validation` | `none`, `info`, `warning`, `error` | no | `none` | the level at which validation problems are reported; `error` fails |
| `xslt` | file | no | | a stylesheet applied to the document before it is read |

**Example**

```xml
<connection name="Catalog_xml" type="XmlFile">
  <location>URL</location>
  <database>https://data.example.com/catalog.xml</database>
  <validation>none</validation>
</connection>
```

<!-- component: connections/JsonFile -->
### JsonFile

**Purpose.** A JSON document, in a file or, mostly, at a web address.
Read with the `Json` extract, written with the `Json` load.

Options: `location`, `database`, `user`, `password`, `ssl`, `encoding`, as above; `location` and `database` are required.

**Example**

```xml
<connection name="Rates_json" type="JsonFile">
  <location>URL</location>
  <database>https://api.example.com/v1/rates?date=${Date}</database>
  <encoding>UTF-8</encoding>
</connection>
```

<!-- component: connections/QvxFile -->
### QvxFile

**Purpose.** A QVX file (QlikView data exchange) on the server's file system, written with the `Qvx` load.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `database` | text | yes | the file's path |
| `encoding` | text | no | has no effect: a QVX file is always UTF-8 |

**Example**

```xml
<connection name="Export_qvx" type="QvxFile">
  <database>/data/export/Sales.qvx</database>
</connection>
```

<!-- component: connections/BinaryFile -->
### BinaryFile

**Purpose.** A file taken as it is, without reading its content as data: delivered as one row with the
columns `path` and `binary`. Used to hand files on: templates and results of the `Jasper` and `Excel` loads.

Options: `location`, `database`, `user`, `password`, `ssl`, as above; `location` and `database` are required.

**Example**

```xml
<connection name="Template" type="BinaryFile">
  <location>FileManager</location>
  <database>InvoiceTemplate.jrxml</database>
</connection>
```

<!-- component: connections/SAPED (proclos) -->
### SAPED

**Inactive:** not offered for new connections; existing ones keep working. It needs the PHP interpreter on the
server, which colibri's image does not contain.

**Purpose.** A file that holds a PHP array dump (an object export of a SAP system), converted to JSON and then
read like a `JsonFile`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `location`, `database`, `user`, `password`, `ssl`, `encoding` | | `location`, `database` | | as above |
| `executable` | path | no | `/usr/bin/php` | the PHP interpreter used for the conversion |

**Example**

```xml
<connection name="SapExport" type="SAPED">
  <location>FileSystem</location>
  <database>sap/export.php</database>
</connection>
```

**Notes**

- The file's content is executed by the PHP interpreter on the server. Use it only for files from a trusted
  source.

## Services and messaging

<!-- component: connections/Soap -->
### Soap

**Purpose.** Calls an operation of a SOAP web service and delivers the answer as an XML document, read with
the `Xml` and `XmlTree` extracts.

The connection reads the service's WSDL for the operation, the address and the SOAP version (1.1 or 1.2, by the
port), and refuses an operation, service or port the WSDL does not have, naming those it has. A fault the service
answers with becomes the extract's error.

**Checked with** the public demo services TempConvert of w3schools (SOAP 1.1 and 1.2) and CountryInfo of oorsprong.org.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `wsdl` | URL | yes | the service's WSDL |
| `operation` | text | yes | the operation to call |
| `service`, `port` | text | no | the WSDL's service and port, if it has several |
| `url` | URL | no | the service's address, if it differs from the WSDL's |
| `parameters/parameter` | name and value | no | the operation's parameters; `parameters/element` nests them for structured parameters |
| `header/parameter`, `header/element` | | no | values for the SOAP header, in the same form |
| `headerXML`, `bodyXML` | XML | no | the header or body as literal XML, instead of parameters |
| `xmlInfo` | boolean | no | for debugging: print the service's answer |
| `user`, `password` | text | no | credentials |
| `timeout` | seconds | no | seconds until the service answers |
| `ssl` | `verify`, `trust`, `off` | no | how the certificate of the WSDL's and the service's server is checked; `trust` accepts it without verification (see Certificates above) |
| `encoding` | text | no | the character encoding of the answer |

**Example**

```xml
<connection name="Currency" type="Soap">
  <wsdl>https://services.example.com/currency?wsdl</wsdl>
  <operation>GetRates</operation>
  <parameters>
    <parameter name="currency">EUR</parameter>
  </parameters>
</connection>
```

<!-- component: connections/OData -->
### OData

**Purpose.** Reads from an OData service and delivers the answer as an XML document, read with the `Xml` or
`XmlTree` extract. The connection asks the service for Atom XML, which OData version 2 and 4 services can
deliver; a service that answers only in JSON is refused with an error.

**Checked with** the public OData demo services Northwind (version 2 and 4).

| Option | Type | Required | Meaning |
|---|---|---|---|
| `service` | URL | yes | the service's root address |
| `operation` | text | yes | the request below that address: entity set and query options |
| `user`, `password` | text | no | credentials (basic authentication) |
| `windowsAuthentication` | boolean | no | use NTLM instead of basic authentication |
| `windowsDomain` | text | no | the domain for NTLM |

**Example**

```xml
<connection name="Products" type="OData">
  <service>https://services.example.com/odata/</service>
  <operation>Products?$filter=Discontinued eq false</operation>
</connection>
```

The `Xml` extract reads the entries of the Atom answer; without declared namespaces they are stripped, so the
properties are `content/properties/<name>`:

```xml
<extract name="ActiveProducts" type="Xml">
  <connection nameref="Products" />
  <query>
    <level>//entry</level>
    <fields>
      <field>content/properties/ProductID</field>
      <field>content/properties/ProductName</field>
    </fields>
  </query>
</extract>
```

**Notes**

- The operation is appended to the service address as written: entity set, key and query options
  (`$filter`, `$select`, `$top`); spaces are allowed and are sent quoted.

<!-- component: connections/Ldap -->
### Ldap

**Purpose.** A directory server (LDAP), read with the `Ldap` extract.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `host` | text | yes | | the directory server |
| `port` | text | no | `389` | its port |
| `user`, `password` | text | no | | the bind user (simple authentication); without a user the search is anonymous |
| `encoding` | text | no | | the character encoding of the entries |

**Example**

```xml
<connection name="Directory" type="Ldap">
  <host>ldap.example.com</host>
  <port>389</port>
  <user>cn=reader,dc=example,dc=com</user>
</connection>
```

<!-- component: connections/Syslog -->
### Syslog

**Purpose.** A network stream of delimited lines, as a syslog daemon sends them: read with the `Stream`
extract, written with the `Stream` load.

| Option | Type | Meaning |
|---|---|---|
| `host`, `port` | text | the address to send to (default port 514, or what the network uses). Reading listens on `port`, default 5556, at every address of the server |
| `delimiter`, `quote` | text | how a line is split into columns |
| `encoding` | text | the character encoding of the lines |

**Example**

```xml
<connection name="Events" type="Syslog">
  <host>0.0.0.0</host>
  <port>5140</port>
  <delimiter>;</delimiter>
</connection>
```

**Notes**

- Lines go over TCP. A line that can't be sent fails the load. It carries the server's name, as the syslog format wants it, and
  an empty line follows the last row.
- Reading delivers `_host`, `_facility`, `_date` and `_level`, then the message's columns (`column1`, …), as many as the
  extract's `columns` says. An empty message ends the extract.

<!-- component: connections/MQ -->
### MQ

**Purpose.** A message queue: rows are sent as messages with the `Stream` load, messages are received as rows
with the `Stream` extract. Use it to exchange data with other systems as events.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `protocol` | `tcp`, `amqp`, `rabbitmq` | no | `tcp` | the broker's protocol: `tcp` ActiveMQ (OpenWire), `amqp` AMQP 1.0 (ActiveMQ, Artemis and others), `rabbitmq` RabbitMQ |
| `host`, `port` | text | `host` | | the broker |
| `database` | text | yes | | the queue |
| `user`, `password` | text | no | | the broker's user |
| `ssl` | `verify`, `trust`, `off` | no | `off` | connect to the broker encrypted (for `tcp` OpenWire's `ssl` transport, for `amqp` `amqps`): `verify` checks the broker's certificate against the server's trust store and its name, `trust` accepts any certificate, as the `ssl` option of files; `true` and `false`, the former values, mean `trust` and `off` |
| `messageFormat` | `string`, `map`, `json` | no | | how a row becomes a message: a delimited line, a map of column names to values, or a JSON object (empty values left out) |
| `delimiter`, `quote` | text | no | | for the format `string` |
| `terminationCode` | text | no | | a message with this content ends reading |
| `declare` | boolean | no | `false` | for `rabbitmq`: declare the exchange and the queue (both named `database`, durable, bound with an empty routing key) if they do not exist; without it they must exist |
| `exclusive` | boolean | no | `false` | for `rabbitmq` with `declare`: declare the queue exclusive |
| `logMessages` | boolean | no | `false` | write each message to the execution log |
| `treeQuery` | | no | | for JSON messages: how nested content becomes rows, as in the `Json` extract |
| `parameters/parameter` | name and value | no | | further settings for the broker client |

**Example**

```xml
<connection name="Bookings" type="MQ">
  <protocol>amqp</protocol>
  <host>mq.example.com</host>
  <port>5672</port>
  <database>bookings</database>
  <messageFormat>json</messageFormat>
  <declare>true</declare>
</connection>
```

**Notes**

- When the broker closes the connection of a `Stream` extract that has been receiving (a broker's maintenance,
  a failover to another node, a network break), the extract connects again and goes on; the log shows a warning
  and, once it receives again, how long the broker was gone. The same happens when the broker doesn't answer in
  time, for example under load. After 10 minutes without the broker it fails. An
  extract that can't connect at its start, a wrong login and a missing queue fail at once.

<!-- component: connections/GoogleAnalytics -->
### GoogleAnalytics

**Purpose.** Access to Google Analytics 4 (GA4) through Google's Analytics Data API, read with the
`GoogleAnalytics` extract. It signs in with a key file as Google issues it: the key of a service account, or the
login of a person (a key file of type `authorized_user`).

| Option | Type | Required | Meaning |
|---|---|---|---|
| `credentials` | JSON | yes | the key file's text; best an encrypted variable (`${GA_KEY}`) instead of the key in the project |
| `property` | text | no | the GA4 property id (digits, on the property's admin page); the default of the extracts, and the property whose dimensions and metrics the designer lists |
| `application` | text | no | **outdated**, without effect |

**Example**

```xml
<connection name="GA" type="GoogleAnalytics">
  <credentials>${GA_KEY}</credentials>
  <property>123456789</property>
</connection>
```

**Notes**

- The account of the key needs at least the role *Viewer* on the property: in GA4 under Admin, Property access
  management, add the service account's e-mail address (`…@….iam.gserviceaccount.com`).
- The Google Cloud project of a service account must have the "Google Analytics Data API" enabled.
- The connection's test signs in, and with a `property` also reads the property's field list, so a missing
  access shows up there.
- The designer's lists of dimensions and metrics include the property's custom ones; without a `property` they
  hold the common ones only.

## Colibri's own data

<!-- component: connections/ColibriDrill (proclos) -->
### ColibriDrill

**Purpose.** The installation's drill-through database, where `Cube` loads store the rows behind the cube's
cells. It has no options: the database belongs to the installation, and the project's name is the schema.
Use it as `drillthrough/@connection` of a `Cube` load and to query those rows.

**Example**

```xml
<connection name="Drillthrough" type="ColibriDrill" />
```

<!-- component: connections/ColibriModel (proclos) -->
### ColibriModel

**Purpose.** Read-only access to colibri's own application database (projects, users, views, execution
history), to report on the installation itself. It has no options; the connection is always read-only.

**Example**

```xml
<connection name="Colibri" type="ColibriModel" />
```

