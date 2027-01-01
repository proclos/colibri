# ETL components: loads

A load writes the data of a source to a connection. Shared options and concepts: [`common.md`](common.md). Index of all
components: [`README.md`](README.md).

Contents: [OLAP](#olap) · [databases](#databases) · [files](#files) · [reports](#reports) · [streams](#streams)

Options that most loads have, not repeated in the tables: `connection/@nameref`, `source/@nameref`,
`source/@format` for a tree source ([`common.md` §4](common.md#4-tree-formats-format-treeformat)), and `mode` (§8; default `update`).

## OLAP

An OLAP load whose connection can only read (an `OlapXmla` or `Lucanet` connection) is refused when
the project starts, before any data is read.

On an installation where the load's OLAP database is a copy taken from another installation (read-only, refreshed from
there), every OLAP load into it is skipped with a warning; the same project writes the database as usual where it is
calculated.

<!-- component: loads/Cube -->
### Cube

**Purpose.** Writes a source's rows into an OLAP cube: each row is one cell, the coordinate columns name the
elements, the last column is the value. Use it to fill or refresh a cube. The cube is created if it is
missing; its dimensions must exist (see the `Dimension` load).

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `connection/@nameref` | reference | yes | | an `Olap` connection |
| `source/@nameref` | reference | yes | | the rows to load |
| `source/@format` | tree format | no | | only for a tree source |
| `mode` | `create`, `update`, `add`, `insert`, `delete` | no | `update` | see below |
| `cube/@name` | text | no | the load's name | the cube |
| `cube/dimensions/dimension/@input`, `@name` | text | no | | maps a source column (`@input`) to a dimension (`@name`); without it the columns' names are the dimensions |
| `cube/@splash` | `disabled`, `default`, `add`, `set` | no | `disabled` | what happens when a value is written to a consolidated cell; `add` and `set` only with mode `insert` or `delete` |
| `cube/@failSave` | boolean | no | `false` | load into a temporary cube and swap it in only if no error occurred; the rows for the drill-through are kept or replaced in the same way; only with `create` and `update` |
| `cube/drillthrough` | | no | | also stores the loaded rows in a relational table, for drill-through from the cube |
| `drillthrough/@connection` | reference | | | the relational connection for those rows |
| `drillthrough/@schemaname`, `@tablename` | text | | the project's name, the cube's name | where the rows go; taken as written, upper and lower case count. A load that already wrote the table keeps writing to it if only the case differs |
| `drillthrough/@ids` | boolean | | `false` | store element ids instead of element names; set it to `true`: storing names is outdated and will be removed |
| `drillthrough/@directextract` | source name | | | take the drill-through rows from this source instead of the load's source |
| `default/@type` | `warning`, `error`, `info`, `mapToDefault`, `createUnderDefault` | no | `warning` | what happens to a row whose element does not exist in a dimension |
| `default` (text) | element name | | | the element used by `mapToDefault` and `createUnderDefault` |
| `bulksize` | number | no | type default | cells written per request |
| `autoflush` | seconds | no | `0` | for a streaming source: after this time the buffered cells are written even if the bulk is not full |

**Modes**

| Mode | Effect on the cube |
|---|---|
| `create` | the cube is removed and created again, then filled |
| `update` | the cube is emptied, then filled |
| `add` | values are added to the existing cell values |
| `insert` | values replace the existing cell values; rows are not summed up beforehand |
| `delete` | the cells delivered by the source are cleared; the cube must exist |

In `create`, `update` and `add`, source rows with the same coordinates are summed before writing. In `update`,
`add` and `insert` a missing cube is created. If the number of dimensions differs from the existing cube's,
the load switches to `create` with a warning.

**Unknown elements (`default/@type`)**

| Value | Effect |
|---|---|
| `warning`, `info`, `error` | the missing element is reported at that level and the row is not written |
| `mapToDefault` | the row is written to the default element instead |
| `createUnderDefault` | the missing element is created below the default element, then the row is written |

The execution log names each unknown value once, at the level chosen. At the end of the load one warning says how many rows were not written, out of how many read, and per dimension the unknown values with the number of rows of each, the most frequent first (at most 20 per dimension). It tells how much data is missing when the source has values the dimension doesn't know, e.g. codes missing from the master data. Rows written to a default element are not counted.

The default element applies to every dimension of the cube; a `?` in its name stands for the dimension's name
(`? neu` is `Event neu` in the dimension Event). A dimension that has no such element gets a warning, and the row is
not written. With `createUnderDefault` a created element counts in the totals once it has its parent: the load
consolidates the elements it created at its end, and with `autoflush` (a streaming source, which has no end) also
every time it writes cells.

**Outdated options.** `cube/@deactivateRules`, `cube/@completelock` and `cube/@deactivateSVS` concern the
legacy OLAP server and have no effect with the current engine.

**Example**

```xml
<load name="Sales" type="Cube">
  <connection nameref="olap" />
  <source nameref="T_Sales" />
  <mode>update</mode>
  <cube name="Sales" failSave="true" />
</load>
```

**Notes**

- A drill-through load requires `splash` to be `disabled`.
- **A cube with a plan dimension** (a dimension of type `plan`, planning in views) keeps the plan variants users write. Such
  a cube is never deleted and recreated: `create` works like `update` on an existing cube, and the load is refused when
  the cube's dimensions changed (delete the cube yourself if that is intended). `create` and `update` clear only the plan
  elements that occur in the load's rows, each before its first row is written; the others stay. A load that brings the
  `Actual` element therefore replaces the actual figures and keeps every plan variant; a load that brings a variant (for
  example to fill a budget) replaces that variant. `failSave` is switched off for such a cube, with a warning.

<!-- component: loads/Dimension -->
### Dimension

The default load type.

**Purpose.** Writes a tree into an OLAP dimension: its elements, the hierarchy between them and the elements'
attributes. Use it to create and maintain every dimension. A missing dimension, and a missing database, are
created.

The load works in three steps, each with its own mode: first the elements (a flat list), then the
consolidations (which element is a child of which, with which weight), then the attribute values.

| `dimension/elements/@mode` | Effect on the elements |
|---|---|
| `update` (default) | elements that are not in the source are deleted, new ones are added at the end |
| `add` | new elements are added at the end; nothing is deleted |
| `insert` | new elements are added in the order of the source; nothing is deleted, and the existing order is kept |
| `create` | the dimension, and the cubes that use it, are deleted and the dimension is created again in the order of the source |
| `delete` | the elements delivered by the source are deleted |
| `inactive` | the step is skipped |

| `dimension/consolidations/@mode` | Effect on the hierarchy |
|---|---|
| `update` (default) | all existing consolidations are deleted and the source's are created |
| `add` | the source's consolidations are added; all existing ones remain |
| `insert` | the source's consolidations are added, keeping one parent per child: existing consolidations of the same child are deleted. If the source has several parents for a child, the last one wins |
| `insertParallel` | as `insert`, but per hierarchy: only consolidations of the same child under the same top element are deleted, so a child keeps one parent in each parallel hierarchy |
| `delete` | the consolidations delivered by the source are deleted |
| `inactive` | the step is skipped |

| `dimension/attributes/@mode` | Effect on the attributes |
|---|---|
| `update` (default) | the attributes the source delivers are deleted and created again with the source's values; attributes that are not in the source are kept |
| `add` | attribute values are written; an existing value is overwritten only if the new value is not empty (text) or not 0 (number) |
| `insert` | attribute values are written; existing values are always overwritten |
| `create` | all attributes of the dimension are deleted and the source's created again in its order |
| `delete` | the attributes delivered by the source are deleted |
| `inactive` | the step is skipped |

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `dimension/@name` | text | no | the load's name | the dimension |
| `dimension/@type` | see below | no | `normal` | the role the dimension has in colibri's OLAP views and in the portal's access restrictions |
| `dimension/@master` | depends on the type | no | see meaning | type `customerdep`, `billing`: `tenant_attribute:companyId_attribute`, which attributes of the elements hold the tenant and the company id, for the portal's access restrictions; usually left at the installation's default. Type `plan`: the element that holds the real data (see below) |
| `attributeBulkSize` | number | no | installation setting (100000) | attribute values written per request |
| `dimension/elements/@mode`, `dimension/consolidations/@mode`, `dimension/attributes/@mode` | see the tables above | no | `update` | how each of the three steps treats what the dimension already has |
| `meanings` | list of `meaning` (`element`, text) | no | | what elements mean, for people and AI models reading the cube (see below) |
| `meanings/meaning/@element` with the meaning as text | | | | the element, and what it means |

| `dimension/@type` | Meaning |
|---|---|
| `normal` | no special meaning |
| `measure` | the measure dimension; measure formats are available for it in the OLAP scope |
| `time` | a time dimension; the OLAP scope's time functions work on it. It needs a calendar: a [Calendar](extracts.md) extract among the load's sources, directly or below transforms, or, for a copy, the calendar of the copied dimension. A load that rebuilds the elements (mode `update` or `create`) without one makes the dimension `normal`, with a warning; a load that only adds elements or attributes keeps the calendar the dimension has |
| `sales` | a point-of-sale dimension; restricted in the portal for the audience "VVK" (advance-booking offices) |
| `customer` | a customer dimension; restricted in the portal for the audience "VA" (organisers) |
| `customerdep` | a dimension that is restricted in the portal for the audience "VA" depending on the customer (producer, producer's company) |
| `billing` | as `customerdep`, and also restricted for the audience "VVK" |
| `tenant` | a tenant dimension; restricted in the portal for producers with a tenant role |
| `plan` | a plan dimension: one leaf element holds the real data (the actual element), every other leaf is a plan variant that planners write in views; consolidations are read-only comparisons, for example `Budget − Actual`. The actual element is the option `master`; without it the actual element so far is kept, and a new plan dimension takes its first leaf. A `master` that is missing or consolidated stops the load. When `master` names another element, the former actual element keeps the figures loaded so far and is locked. A variant is open (writable) until it is locked in the OLAP explorer; the attribute `#_planstate_` (`open` or `locked`) holds that, and the attribute step never deletes it, so a load doesn't undo a lock. A source column `#_planstate_` would set it on every run |

**Outdated options.** `dimension/@deactivateRules` concerns the legacy OLAP server.

**Example**

```xml
<load name="Customers" type="Dimension">
  <connection nameref="olap" />
  <source nameref="Customers" />
  <dimension name="Customers" type="normal">
    <elements mode="update" />
    <consolidations mode="update" />
    <attributes mode="update" />
  </dimension>
</load>
<!-- a measure dimension with meanings for AI models -->
<load name="Measures" type="Dimension">
  <connection nameref="olap" />
  <source nameref="Measures" />
  <dimension type="measure" />
  <meanings>
    <meaning element="Gross Profit">Sales minus Cost of Sales, in euros.</meaning>
  </meanings>
</load>
```

**Notes**

- A row source is accepted too: its rows are then taken as a flat list of elements.
- **What an element means, for AI models:** where an element's name doesn't say what it is (an abbreviation, an
  internal category), a short explanation per element, e.g. for `RET`: "goods returned by the customer; quantities and
  amounts are negative". The load writes it as the attribute `#_meaning_`, hidden from KJUB's attribute
  lists and shown to an AI model that reads the cube through colibri's MCP server, beside the element. Write it only
  for elements whose name and place in the hierarchy don't already explain them. Two ways to give it:
  - **In the load (option `meanings`)**, best written in the editor's **Meanings** panel below the options: it reads
    the elements the source delivers and shows a field beside each; *Put into load* takes them into the options, saving
    the load keeps them. Where the installation has an AI model, *Suggest* asks it which of the shown elements without a
    meaning have opaque names and what they mean; each suggestion is accepted or rejected, and a name the model finds
    opaque but can't explain is marked for you to describe. Only element names and attributes are sent to the model.
    Meanings of elements the source no longer delivers are listed apart, to keep or drop.
  - **From the source**, as a column `#_meaning_` (for many elements, or where the source system knows them).

  A meaning in the load wins over the source's for the same element. Where the source delivers no `#_meaning_`, the
  load's meanings are the only ones: a meaning taken out of the option is removed from the element at the next run. A
  meaning for an element that isn't in the dimension is reported as a warning. Give meanings where the dimension is
  defined, not in a load that copies dimensions from other databases: the copy takes the attribute along.
- **Averages and ratios** can't be loaded as measures: OLAP adds values up, so a stored average would be summed
  across departments or months. Load their parts instead, for example the amounts and a count (a measure `Employees`
  with the value 1 per source row), and compute the average in KJUB as a dynamic element of the measure dimension: an
  Element Selection of the parts with the operation SCRIPT and a formula such as
  `return Employees ? Total_Pay / Employees : 0` (each selected element is a variable named as the element, with `_`
  for a space). It is calculated from the summed values of every cell, so the average of a department is that
  department's total divided by its employees. Mention such elements in the project's guide. KJUB's help:
  [Dynamic elements](../kjub-help/dynamic-elements.md#dynamic-elements).

## Databases

<!-- component: loads/Relational -->
### Relational

**Purpose.** Writes rows into a table of a relational database. The table is created from the source's
columns if it does not exist.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `table/@name` | text | no | the load's name | the table |
| `table/@schema` | text | no | | its schema |
| `mode` | `create`, `update`, `add`, `insert`, `delete` | no | `update` | see below |
| `table/@aggregate` | `true`, `false` | no | `false` | **outdated, marked for removal.** Combine the source's rows with the rows already in the table, by the column settings below. This avoids duplicates, but uses a temporary table and is slower. Without it rows are inserted directly, which is faster and fails on duplicate keys |
| `table/column/@nameref`, `@mode` | `key`, `sum`, `min`, `max`, `avg`, `count`, `first`, `last` | no | | with aggregation: `key` columns identify a row; the other columns say how the new value is combined with the stored one |
| `table/@plain` | boolean | no | `false` | write the names of schema, table and columns as they are, without the quoting that the database would otherwise get for them |
| `bulkSize` | number | no | installation setting (1000) | rows written per batch |

| `mode` | Effect on the table |
|---|---|
| `create` | the table is dropped and created again; the source's rows are inserted |
| `update` | the table is created if missing; its rows are deleted; the source's rows are inserted. In PostgreSQL a large table is emptied with `TRUNCATE` where that has the same effect and nobody else uses the table |
| `add`, `insert` | the table is created if missing; the source's rows are inserted, existing rows stay |
| `delete` | the rows that match the source's rows are deleted; a column that the source does not deliver does not restrict the deletion |

**Example**

```xml
<load name="OrdersExport" type="Relational">
  <connection nameref="warehouse" />
  <source nameref="OrdersWithCustomers" />
  <mode>update</mode>
  <table name="orders" schema="export" />
</load>
```

**Notes**

- Two loads must not write to the same table at the same time.
- A source column that an existing table doesn't have fails the load before the table is changed. `create` makes the table anew.
- For stored procedures and other statements use `RelationalSQL`.
- `table/@primaryKey` and `@primaryKeyGeneration` are hidden in the designer.
- A file connection is not accepted.

<!-- component: loads/RelationalSQL -->
### RelationalSQL

**Purpose.** Executes one SQL statement on a relational connection: an update, a delete, a procedure call,
DDL. It has no source. Use it for housekeeping in a database before or after other loads.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `query` | SQL | yes | the statement; the number of changed rows is logged |

**Example**

```xml
<load name="PurgeStaging" type="RelationalSQL">
  <connection nameref="warehouse" />
  <query>delete from staging.orders where load_date &lt; current_date - 30</query>
</load>
```

## Files

<!-- component: loads/File -->
### File

**Purpose.** Writes rows to a delimited text file through a `File` connection, in that connection's format.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `mode` | `create`, `update`, `add`, `insert` | no | `update` | `create`: a new file. `add`: the rows are appended to the existing file. `update`: the rows are written into the existing file from the line given by `skip`, overwriting the lines there. `insert`: the rows are inserted at that line, and the lines below move down |
| `skip` | number | no | `0` | with `create` and `add`: empty lines written before the data. With `update` and `insert`: the line at which writing starts |
| `ignoreEmpty` | boolean | no | `false` | do not create the file when the source has no rows |

**Example**

```xml
<load name="OrdersCsv" type="File">
  <connection nameref="Orders_out" />
  <source nameref="OrdersWithCustomers" />
  <mode>create</mode>
  <ignoreEmpty>true</ignoreEmpty>
</load>
```

**Notes**

- `add`, `insert` and `update` create the file if there is none. If its location can't be reached, the load fails and
  the file stays as it is.
- On other locations than the server's file system, `add`, `insert` and `update` read the file and write it anew, so
  the login needs read access, too.

<!-- component: loads/Xml -->
### Xml

**Purpose.** Writes rows to an XML file through an `XmlFile` connection: one element per row, with the columns
as child elements or attributes. Without `columns`, the output has the fixed elements `data`, `header`
(the columns' names), `row` and `value`; `mode` must then be `create` or `add`.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `mode` | `create`, `add`, `insert`, `update`, `delete` | no | see below |
| `root` | absolute XPath | no | the element below which the rows are written, as element names separated by slashes: `/project/connections` |
| `columns/column/@xpath` with `input` | XPath | no | where a source column's value goes, relative to the root |
| `column/@name`, `@attribute` | text | no | the element's name; with `@attribute`, the value is written as this attribute instead of as element content |
| `column/@type` | text | no | the element's type, a type name of the XML schema |
| `defaultNamespace` | URI | no | the namespace of the written document |
| `skipNull` | boolean | no | leave out empty values too; missing ones (null) are always left out |
| `alwaysGenerate` | boolean | no | write elements of its own below the root for every row. Without it, a value equal to one already written goes into that element: rows with the same `item/@id` share one `item` |

| `mode` | Effect on an existing document |
|---|---|
| `create` | the file is replaced by a new one |
| `add` | the source's elements are appended below the matching root elements |
| `insert` | the source's elements are added below the matching root elements; an existing one with the same name and attributes is replaced |
| `update` | below the matching root elements, the existing children are removed and replaced by the source's |
| `delete` | below the matching root elements, the children that match the source's are removed |

**Example**

```xml
<load name="CatalogOut" type="Xml">
  <connection nameref="Catalog_out" />
  <source nameref="Products" />
  <mode>create</mode>
  <root>/catalog</root>
  <columns>
    <column name="item" xpath="item" attribute="id">
      <input nameref="ProductID" />
    </column>
  </columns>
</load>
```

**Notes**

- If the connection has an XSD, it guides how the document is built.
- `add`, `insert` and `update` create the file if there is none. If its location can't be reached, or if it is there
  but isn't valid XML, the load fails and the file stays as it is.

<!-- component: loads/XmlTree -->
### XmlTree

**Purpose.** Writes a tree to an XML file: the hierarchy becomes the nesting of elements. The counterpart of
the `XmlTree` extract.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `mode` | `create`, `add`, `insert`, `update`, `delete` | no | how an existing document is treated, as in the `Xml` load; default `update`, which without a `root` replaces the file |
| `root` | path | no | the element of the existing document that is changed, `/organisation/units`; the tree has to have the same path. Not with `create` |
| `denormalizer/xmlelement`, `xmlcontent`, `etlelement` | text | no | the reverse of the `XmlTree` extract's normalizer: which tree attributes hold the tag names and the text content, and where the element names came from |

**Example**

```xml
<load name="OrganisationXml" type="XmlTree">
  <connection nameref="Organisation_out" />
  <source nameref="Organisation" />
  <mode>create</mode>
</load>
```

**Notes**

- A tree with several roots is written under one new root element with the tree's name. A tree without elements fails.
- Only files with the location `FileSystem` can be written.

<!-- component: loads/Json -->
### Json

**Purpose.** Writes rows to a JSON file through a `JsonFile` connection: an array of objects, one per row.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `mode` | `create`, `add` | no | | a new file, or append to an existing one |
| `root` | text | no | `data` | the name of the array |

**Example**

```xml
<load name="RatesOut" type="Json">
  <connection nameref="Rates_out" />
  <source nameref="Rates" />
  <mode>create</mode>
  <root>rates</root>
</load>
```

**Notes**

- `add` creates the file if there is none. If its location can't be reached, the load fails and the file stays as it is.

<!-- component: loads/Qvx -->
### Qvx

**Purpose.** Writes rows to a QVX file (QlikView data exchange) through a `QvxFile` connection.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `table` | text | yes | `Table` | the table's name inside the file |

Numeric columns are written as 8-byte numbers, all others as text.

**Example**

```xml
<load name="SalesQvx" type="Qvx">
  <connection nameref="Export_qvx" />
  <source nameref="SalesByMonth" />
  <table>Sales</table>
</load>
```

<!-- component: loads/Excel -->
### Excel

**Purpose.** Writes rows into a sheet of an Excel workbook through an `ExcelFile` connection. A missing
workbook is created; `.xls` in the old format, everything else as `.xlsx`.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `sheet` | text | yes | the sheet |
| `source/@alias` | text | no | a name for the source, used instead of its own |
| `area` | text | no | the cell range written to, in the form of the `Excel` extract's range: `$A$1:$H$10000` |
| `mode` | `create`, `insert`, `update` | no (`update`) | `create` writes a new workbook with only this sheet; `update` and `insert` keep the other sheets of a workbook that is there: `update` clears the sheet before the rows are written, `insert` writes into the sheet as it is |
| `header` | boolean | no | write the column names as first row |
| `autoSizeCells` | boolean | no | fit the column widths to the content |

**Example**

```xml
<load name="BudgetSheet" type="Excel">
  <connection nameref="Budget_out" />
  <source nameref="SalesByMonth" />
  <mode>update</mode>
  <sheet>Sales</sheet>
  <header>true</header>
  <autoSizeCells>true</autoSizeCells>
</load>
```

**Notes**

- Dates become Excel dates. Texts that are numbers become numbers, except codes: with leading zeros (`0123`), or
  whole numbers of more than 15 digits, which Excel would shorten.
- With `update` and `insert`, a workbook that is there but can't be opened makes the load fail; it isn't replaced.

<!-- component: loads/ExcelMulti -->
### ExcelMulti

**Purpose.** Writes several sources into one new Excel workbook, one sheet per source.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `sources/source/@nameref`, `@alias` | | yes | the sources; the sheet's name is the alias, or the source's name |
| `header` | boolean | no | write the column names as first row |
| `autoSizeCells` | boolean | no | fit the column widths to the content |

**Example**

```xml
<load name="MonthlyWorkbook" type="ExcelMulti">
  <connection nameref="Report_out" />
  <sources>
    <source nameref="SalesByMonth" alias="Sales" />
    <source nameref="OpenOrders" alias="Open orders" />
  </sources>
  <header>true</header>
</load>
```

**Notes**

- Excel's sheet names have at most 31 characters. Longer ones are cut; names that are then the same get a number,
  such as `Sales (2)`, and the log shows a warning.
- Values are written as in the `Excel` load.

## Reports

<!-- component: loads/Jasper (proclos) -->
### Jasper

**Purpose.** Produces a formatted document (PDF) from a JasperReports template filled with the sources' rows,
and writes it to a `BinaryFile` connection. Use it for invoices, statements and other printed reports.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `connection/@nameref` | reference | yes | | a `BinaryFile` connection: where the document is written |
| `sources/source/@nameref`, `@alias` | | yes | | the data; a source is available in the report under its alias, or its name |
| `firstSourceIsMain` | boolean | yes | `true` | the first source is the report's main data set, the others are available for sub-reports and tables |
| `report` | JRXML | yes | | the report template |
| `cacheReport` | boolean | no | `false` | keep the compiled template for later runs |
| `language`, `country` | text | no | `de`, `DE` | the locale for numbers and dates |

**Example**

```xml
<load name="InvoicePdf" type="Jasper">
  <connection nameref="Invoice_out" />
  <sources>
    <source nameref="InvoiceLines" />
  </sources>
  <firstSourceIsMain>true</firstSourceIsMain>
  <report>invoice.jrxml</report>
  <language>en</language>
  <country>GB</country>
</load>
```

**Notes**

- The template has the format of JasperReports 7 (Jaspersoft Studio 7). A template of version 6 or before isn't read: open
  it in Jaspersoft Studio 7 and save it in the current format.
- An image's expression is the file's path, for SVG files too, e.g. `"/opt/colibri/Ressourcen/Logos/logo.svg"`.
- `file` is hidden in the designer.

## Streams

<!-- component: loads/Stream -->
### Stream

**Purpose.** Sends rows to a connection that takes a stream: an `MQ` queue (one message per row) or a
`Syslog` connection.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `start`, `end` | number | no | the first and last row sent |

**Example**

```xml
<load name="PublishBookings" type="Stream">
  <connection nameref="Bookings" />
  <source nameref="NewBookings" />
</load>
```
