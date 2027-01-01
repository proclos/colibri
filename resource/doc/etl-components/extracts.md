# ETL components: extracts

An extract reads data through a connection, or generates it, and delivers rows or a tree. Shared options and
concepts: [`common.md`](common.md). Index of all components: [`README.md`](README.md).

Contents: [databases and files](#databases-and-files) · [OLAP](#olap) · [generated data](#generated-data) ·
[services](#services)

Options that most row extracts have, not repeated in the tables: `connection/@nameref`, `alias_map`
([`common.md` §5](common.md#5-alias_map)) and `cache` (§6).

## Databases and files

<!-- component: extracts/Relational -->
### Relational

**Purpose.** Runs an SQL query on a relational connection and delivers the result as rows. Use it whenever
the data is in a database and you want to state the query yourself. For a single table without writing SQL
there is `RelationalTable`; for files there is `File`.

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `connection/@nameref` | reference | yes | | a relational connection; a file connection is rejected |
| `query` | SQL | yes | | the statement; project variables can be used in it |
| `alias_map` | | no | | names the result's columns by position ([`common.md` §5](common.md#5-alias_map)) |
| `cache` | `none`, `memory`, `disk` | no | `none` | [`common.md` §6](common.md#6-cache) |

**Output.** One row per result row; the columns are the query's columns, renamed by the alias map if there is
one.

**Example**

```xml
<extract name="Orders" type="Relational">
  <connection nameref="shop" />
  <query>select order_id, customer_id, amount from orders</query>
</extract>
```

**Notes**

- If the alias map names every column with an origin, the column layout is taken from it and the database is
  not asked for it.
- An SQL error is reported with the extract's name and the database's message.

<!-- component: extracts/Relational (proclos) -->

<!-- component: extracts/RelationalTable -->
### RelationalTable

**Purpose.** Reads one table of a relational database without writing SQL: the columns, aggregations, filters
and sort order are chosen as options and the statement is built from them. Use it for simple selections; for
anything else write the query in a `Relational` extract.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `table/@name` | text | yes | | the table |
| `table/@schema` | text | no | | its schema |
| `table/@distinct` | boolean | no | `false` | `SELECT DISTINCT` |
| `columns/column/@name` | text | no | all columns | the columns to read as they are; with measures, the result is grouped by them |
| `measures/measure/@name`, `@aggregate` | `sum`, `min`, `max`, `avg`, `count`, `sum_distinct`, `avg_distinct`, `count_distinct` | no | | aggregated columns |
| `filters/filter/@name` with `condition/@operator`, `@value` | | no | | conditions on columns (`WHERE`); operators such as `Equals`, `Not equals`, `Less than`, `Greater or equal`, `Like`; `Equals` and `Not equals` with the value `null` find the empty and the filled ones |
| `filterslogic` | expression | no | all combined with AND | how the filters combine: the filters are referred to by their position, counted from 1, with `AND`, `OR`, `NOT` and parentheses, for example `1 AND (2 OR 3)` |
| `havingFilters/filter` with `@aggregate`, `filterslogic` as `havingFilterslogic` | | no | | the same on aggregated values (`HAVING`) |
| `sorters/sorter/@name`, `@order` | `asc`, `desc`, `none` | no | `asc` | sort order |
| `query` | SQL | no | | text appended to the generated statement |
| `quote` | text | no | the database's | the character that quotes names |

**Example**

```xml
<extract name="OpenOrders" type="RelationalTable">
  <connection nameref="erp" />
  <table name="orders" schema="sales" />
  <columns>
    <column name="customer_id" />
    <column name="order_month" />
  </columns>
  <measures>
    <measure name="amount" aggregate="sum" />
  </measures>
  <filters>
    <filter name="status">
      <condition operator="Equals" value="open" />
    </filter>
  </filters>
  <sorters>
    <sorter name="customer_id" order="asc" />
  </sorters>
</extract>
```

<!-- component: extracts/File -->
### File

The default extract type.

**Purpose.** Reads a delimited text file through a `File` connection and delivers its lines as rows. With a
`query`, the file is first loaded into colibri's working database and the SQL statement is run on it, which
allows filtering, grouping and joining file content.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query` | SQL | no | | a statement on the file; the table's name is the connection's name, in double quotes (`"Orders_file"`); so are column names with capitals, as the header writes them |
| `end` | number | no | the connection's | the last line to read |
| `skip`, `start`, `columns` | number | no | | hidden in the designer; as the `File` connection's options of the same names |

**Example**

```xml
<extract name="Orders" type="File">
  <connection nameref="Orders_file" />
</extract>
<!-- with SQL on the file: the table's name is the connection's name, in double quotes -->
<extract name="OrdersByCustomer" type="File">
  <connection nameref="Orders_file" />
  <query>select "CustomerID", sum("Amount") as "Amount" from "Orders_file" group by "CustomerID"</query>
</extract>
```

<!-- component: extracts/Excel -->
### Excel

**Purpose.** Reads a sheet, or a cell range, of an Excel workbook through an `ExcelFile` connection.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query` | text | no | first sheet | the sheet, optionally with a cell range: `Sheet3`, `Sheet2!$A$1:$H$10000`, `Sheet1!$A:$H`. Without it, the first sheet is read from its first non-empty row to the next empty row |
| `header` | boolean | no | | whether the first row holds the column names; without it the columns are called `column1`, `column2`, …. A header must not contain empty or duplicate names, and merged header cells are not supported |
| `firstRowType` | boolean | no | | take the columns' types from the cell formats of the first data row; without it all columns are text. In a number column, customer or article numbers are numbers too (4711 can become `4711.0` when it is written as text again), and a text further down, such as `n/a`, is read as empty, with a warning in the log |
| `dateTargetFormat` | date pattern | no | | the text format in which date cells are delivered (patterns as in the `DateFormat` function) |
| `rangeColumnSubset` | text | no | | the columns to read, as comma-separated positions within the range, counted from 1 |

**Example**

```xml
<extract name="Budget" type="Excel">
  <connection nameref="Budget_xlsx" />
  <query>Budget!$A$1:$F$500</query>
  <header>true</header>
  <dateTargetFormat>yyyy-MM-dd</dateTargetFormat>
</extract>
```

<!-- component: extracts/Xml -->
### Xml

**Purpose.** Turns an XML document into rows: an XPath expression selects the repeating element, further
XPath expressions relative to it give the columns. The document comes from an `XmlFile`, `Soap` or `OData`
connection.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `query/level` | XPath 2.0 | yes | selects the nodes that become rows |
| `query/fields/field` | XPath 2.0 | yes | one per column, evaluated relative to the row's node; if it finds several nodes, the first is taken |
| `namespaces/namespace/@name` with the URI as text | | no | namespace prefixes usable in the expressions; without any, namespaces are stripped from the document |

**Example**

```xml
<extract name="CatalogItems" type="Xml">
  <connection nameref="Catalog_xml" />
  <query>
    <level>/catalog/item</level>
    <fields>
      <field>@id</field>
      <field>name</field>
      <field>price</field>
    </fields>
  </query>
</extract>
```

<!-- component: extracts/XmlTree -->
### XmlTree

**Purpose.** Reads an XML document as a tree: every XML element becomes a tree element, the nesting becomes
the hierarchy, and the XML attributes become attributes of the tree elements. Use it when the XML's structure
itself is the hierarchy wanted; to get rows, use `Xml`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `normalizer/xmlelement` | attribute name | no | `_OrigName` | the tree attribute that receives each element's original tag name |
| `normalizer/xmlcontent` | attribute name | no | `_OrigContent` | the tree attribute that receives each element's text content (tree elements have no content of their own) |
| `normalizer/etlelement` | text | no | generated | where the tree elements' names come from. Element names must be unique, tag names are not, so by default unique names are generated (`CustomerL2N5`). `:element` uses the tag name, `:content` the text content, any other value names the attribute whose value is used |

**Example**

```xml
<extract name="CatalogTree" type="XmlTree">
  <connection nameref="Catalog_xml" />
  <normalizer>
    <etlelement>name</etlelement>
  </normalizer>
</extract>
```

**Notes**

- Texts are delivered as they read, without the escapes of XML: `Tür & Tor`, not `Tür &amp; Tor`. White space around an
  element's text is left out.
- A tag name keeps its namespace prefix.

<!-- component: extracts/Json -->
### Json

**Purpose.** Turns a JSON document into rows, from a `JsonFile` connection (a file or a web address).

| Option | Type | Required | Meaning |
|---|---|---|---|
| `query/level` | JSONPath | yes | the array whose entries become rows |
| `query/fields/properties/field` | JSONPath | yes | one per column, relative to the entry; empty where the entry doesn't have it. If it is the only field and finds an array, each of its values becomes a row |
| `query/fields/subquery` | a nested `query` | no | for an array inside the entry: one row per inner entry, with the outer fields repeated. Its `level` is a JSONPath relative to the entry (`$.items[*]`) or the names of the nested objects (`order.items`). An entry without the array gives one row with empty inner fields; an entry whose array is empty gives none |

**Example**

```xml
<extract name="Rates" type="Json">
  <connection nameref="Rates_json" />
  <query>
    <level>$.rates[*]</level>
    <fields>
      <properties>
        <field>$.currency</field>
        <field>$.rate</field>
      </properties>
    </fields>
  </query>
</extract>
```

<!-- component: extracts/JsonTree -->
### JsonTree

**Purpose.** Reads a JSON document as a tree, as `XmlTree` does for XML. Options as `XmlTree`; the names keep
their `xml` prefix. Each member becomes an element whose `_OrigName` is the member's name and whose
`_OrigContent` is its value on one line (empty for objects, arrays, empty texts and `null`); the members of the
top-level object are the roots.
The entries of an array are named by their position, `1`, `2`, and so on.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `normalizer/xmlelement` | attribute name | no | `_OrigName` | the tree attribute that receives each JSON member's name |
| `normalizer/xmlcontent` | attribute name | no | `_OrigContent` | the tree attribute that receives each value |
| `normalizer/etlelement` | text | no | generated | where the tree elements' names come from, as in `XmlTree` |

**Example**

```xml
<extract name="RatesTree" type="JsonTree">
  <connection nameref="Rates_json" />
</extract>
```

<!-- component: extracts/Stream -->
### Stream

**Purpose.** Reads rows from a connection that delivers a continuous stream: an `MQ` queue or a `Syslog`
connection. Unlike other extracts it does not end by itself: it ends when the connection receives its
termination code, when the script API stops it (`stopServices`), or after `end` rows.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `columns` | number | yes | | the number of columns in a message (`column1`, `column2`, …); a `Syslog` connection puts its own four before them |
| `timeout` | seconds | no | `0` (none) | the connection's timeout |
| `end` | number | no | `0` (none) | stop after this many rows |

**Example**

```xml
<extract name="BookingEvents" type="Stream">
  <connection nameref="Bookings" />
  <columns>4</columns>
</extract>
```

<!-- component: extracts/Ldap -->
### Ldap

**Purpose.** Searches a directory server through an `Ldap` connection and delivers the entries found as rows.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query` | LDAP filter | yes | | the search filter |
| `base` | DN | no | the root | where the search starts |
| `scope` | `base`, `one`, `subtree` | no | `subtree` | only the base entry, its direct children, or everything below |
| `classes` | text | no | | object classes to restrict the search to, separated by spaces; an entry must have all of them |
| `attributes` | text | no | all | the attributes to deliver as columns, separated by spaces or commas |

**Example**

```xml
<extract name="Staff" type="Ldap">
  <connection nameref="Directory" />
  <base>ou=people,dc=example,dc=com</base>
  <scope>subtree</scope>
  <attributes>uid cn mail department</attributes>
  <query>(objectClass=person)</query>
</extract>
```

**Notes**

- The column `dn`, the entry's full name, is always there: last, unless `attributes` names it.
- Without `attributes`, the columns are those the server's schema has for the `classes` and the classes they are derived
  from; without `classes` too, those of the entries found, so they can change with the data. Name the attributes where
  the columns must stay the same.
- Of an attribute with several values the first is delivered. Binary values are delivered in Base64.

## OLAP

The OLAP extracts read from an `Olap` connection. They select elements with a **dimension filter**:

| Option | Values | Meaning |
|---|---|---|
| `dimension/@name` | | the dimension |
| `dimension/conditions` | | a block of conditions; a dimension can have several, see [Blocks](#blocks) |
| `condition/@type` | `accept` (default), `deny`, `restrict` | add what matches, remove it, or keep only it; see [How conditions combine](#how-conditions-combine) |
| `condition/@operator` | `equal`, `contains`, `like` (default), `inRange`, `inLevelRange`, `isEmpty` | how `@value` is compared, as in the row filter ([`common.md` §7](common.md#7-row-filter-filter)). `inLevelRange` selects the elements on certain levels of the hierarchy, given as a range: `[0,1]` are the top elements and their children |
| `condition/@value` | | |
| `condition/@attribute` | attribute name | compare an attribute's value instead of the element name |
| `condition/@ignoreCase` | `true` (default), `false` | compare without regard to upper and lower case |
| `condition/@mode` | see below | which elements, relative to the matching ones, are taken. Without it: `rootToBases` in a `Dimension` extract, `onlyBases` in a `Cube` extract, `onlyNodes` in a `CubeSlice` extract, `rootToNodes` in a tree transform |

| `@mode` | Elements taken |
|---|---|
| `onlyNodes` | exactly the matching elements |
| `onlyBases` | the base elements below the matching ones |
| `onlyRoots` | the top elements above the matching ones |
| `nodesToBases` | the matching elements and everything below them |
| `rootToNodes` | the matching elements and everything above them |
| `rootToBases` | everything above and below the matching elements |
| `rootToConsolidates` | as `rootToBases`, without the base elements |

### How conditions combine

The conditions stand in a `conditions` block. The conditions of a block are applied **in order, from top to
bottom**, to a set of elements:

| `@type` | What the condition does with the set so far |
|---|---|
| `accept` | adds the elements it selects |
| `deny` | removes the elements it selects |
| `restrict` | keeps only the elements it selects and removes all others |

If the first condition is `accept`, the set starts empty. If it is `deny` or `restrict`, it starts with all
elements of the dimension. A dimension without conditions is not filtered. What a condition selects are the
elements that match, extended by its `@mode`. Whether a condition compares the element name or an attribute
makes no difference to how it combines.

Example: a dimension `Location` with the attributes `Typ` and `Stadt`.

| Element | Typ | Stadt |
|---|---|---|
| Staatsoper | Oper | Wien |
| Volksoper | Oper | Wien |
| Burgtheater | Theater | Wien |
| Oper Graz | Oper | Graz |
| Schauspielhaus | Theater | Graz |

All conditions below use `operator="equal"` and `mode="onlyNodes"`.

| Conditions, in this order | Result |
|---|---|
| accept `Typ` = Oper | Staatsoper, Volksoper, Oper Graz |
| accept `Typ` = Oper, deny `Stadt` = Graz | Staatsoper, Volksoper |
| deny `Stadt` = Graz, accept `Typ` = Oper | Staatsoper, Volksoper, Burgtheater, Oper Graz |
| accept `Typ` = Oper, accept `Stadt` = Graz | Staatsoper, Volksoper, Oper Graz, Schauspielhaus |
| accept `Typ` = Oper, restrict `Stadt` = Graz | Oper Graz |
| restrict `Stadt` = Wien, deny `Typ` = Theater | Staatsoper, Volksoper |

What to take from it:

- **The order matters.** The second and third line have the same conditions. In the third the dimension starts
  with all elements, Graz is removed, and the operas are added again, the one in Graz included.
- **Two `accept` conditions are an "or"**: operas or Graz (fourth line).
- **For an "and", follow `accept` with `restrict`**: operas, of which only those in Graz are kept (fifth line).
- **To leave something out, use `deny`** after the conditions that select.

The operas in Graz as configuration:

```xml
<dimension name="Location">
  <conditions>
    <condition type="accept" attribute="Typ" operator="equal" value="Oper" mode="onlyNodes"/>
    <condition type="restrict" attribute="Stadt" operator="equal" value="Graz" mode="onlyNodes"/>
  </conditions>
</dimension>
```

#### Blocks

A dimension can have several `conditions` blocks. Each block is evaluated on its own, as described above and
with its own starting point, and the dimension gets the elements of **any** block: blocks are an "or".

Use blocks when two selections each need their own `deny` or `restrict`. In one block a `deny` or `restrict`
acts on everything selected above it; in separate blocks it only acts within its block.

| Blocks | Result |
|---|---|
| block 1: accept `Typ` = Oper, deny `Stadt` = Graz<br>block 2: accept `Typ` = Theater, deny `Stadt` = Wien | Staatsoper, Volksoper, Schauspielhaus |
| block 1: accept `Typ` = Oper, restrict `Stadt` = Graz<br>block 2: accept `Stadt` = Wien, restrict `Typ` = Theater | Oper Graz, Burgtheater |

The second line as configuration:

```xml
<dimension name="Location">
  <conditions>
    <condition type="accept" attribute="Typ" operator="equal" value="Oper" mode="onlyNodes"/>
    <condition type="restrict" attribute="Stadt" operator="equal" value="Graz" mode="onlyNodes"/>
  </conditions>
  <conditions>
    <condition type="accept" attribute="Stadt" operator="equal" value="Wien" mode="onlyNodes"/>
    <condition type="restrict" attribute="Typ" operator="equal" value="Theater" mode="onlyNodes"/>
  </conditions>
</dimension>
```

With one block, `accept`, `restrict` and `deny` cover "or", "and" and "without". With several blocks every
combination of them can be written.

Components saved before blocks existed had their conditions directly under `dimension`. They are converted to
one block when they are opened or run, with the same result.

The tree transforms `TreeView` and `TreeNodes` ([`transforms.md`](transforms.md)) take the same conditions and
combine them in the same way.

<!-- component: extracts/Cube -->
### Cube

**Purpose.** Reads the cells of a cube as rows: one column per dimension with the element name, and the value
as last column. Use it to move data from one cube to another, to export it, or to compute on it.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query/cube/@name` | text | yes | | the cube |
| `query/cube/@valuename` | text | no | | the name of the value column |
| `query/dimensions/dimension` | dimension filter | no | | restricts a dimension's elements; unfiltered dimensions follow `@defaultMode` |
| `query/@defaultMode` | `onlyBases`, `onlyRoots`, `rootToBases` | no | `onlyBases` | which elements of an unfiltered dimension are read |
| `query/@celltype` | `both`, `only_numeric`, `only_string` | no | `both` | which cells are read |
| `query/@ignoreEmptyCells` | boolean | no | `true` | leave out cells without a value. `false` has no effect with colibri's own OLAP engine: empty cells are always left out |
| `query/@useRules` | boolean | no | `false` | **outdated**: concerns the legacy server's rules |
| `query/@drillthrough` | boolean | no | | read from the cube's drill-through data (the relational rows stored by the `Cube` load) instead of the cube: not aggregated, at the finest granularity; a filter that selects no elements gives an empty result |
| `query/@mapDrillthroughIds` | boolean | no | | with drill-through data stored by element ids: deliver element names |
| `query/blocksize` | number | no | installation setting (10000) | cells fetched per request |

**Example**

```xml
<extract name="SalesActual2026" type="Cube">
  <connection nameref="olap" />
  <query defaultMode="onlyBases" ignoreEmptyCells="true">
    <cube name="Sales" valuename="Value" />
    <dimensions>
      <dimension name="Time">
        <conditions>
          <condition type="accept" operator="equal" value="2026" mode="onlyNodes" />
        </conditions>
      </dimension>
      <dimension name="Version">
        <conditions>
          <condition type="accept" operator="equal" value="Actual" mode="onlyNodes" />
        </conditions>
      </dimension>
    </dimensions>
  </query>
</extract>
```

**Notes**

- `query/@onlyBasisAsDefault` is hidden in the designer and replaced by `@defaultMode`.

<!-- component: extracts/CubeSlice -->
### CubeSlice

**Purpose.** Generates coordinates of a cube without reading its cells: every combination of the selected
elements of each dimension becomes a row, with a fixed value as last column. Use it to address an area of a
cube, for example to clear it with a `Cube` load in mode `delete` or to initialize it with a value.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query/cube/@name` | text | yes | | the cube |
| `query/cube/@fixValue` | text | no | | the value put into every row |
| `query/cube/@valuename` | text | no | | the name of the value column |
| `query/dimensions/dimension` | dimension filter | no | | the elements of a dimension (default mode `onlyNodes`) |
| `query/@mode` | `exclude`, `generateRoots`, `generateBases`, `emptySource` | no | `exclude` | what happens with dimensions that have no filter: left out of the rows, all their root elements, all their base elements, or no rows at all |
| `query/@randomPaths` | boolean | no | `false` | deliver random combinations instead of all, for test data |

**Example**

```xml
<extract name="Budget2027Area" type="CubeSlice">
  <connection nameref="olap" />
  <query mode="generateBases">
    <cube name="Sales" fixValue="0" />
    <dimensions>
      <dimension name="Time">
        <conditions>
          <condition type="accept" operator="equal" value="2027" mode="onlyNodes" />
        </conditions>
      </dimension>
      <dimension name="Version">
        <conditions>
          <condition type="accept" operator="equal" value="Budget" mode="onlyNodes" />
        </conditions>
      </dimension>
    </dimensions>
  </query>
</extract>
```

**Notes**

- The number of rows is the product of the selected elements per dimension; it is logged when the extract
  starts. `generateBases` on large dimensions produces very many rows.
- `emptySource` cannot be combined with filters.

<!-- component: extracts/CubeView (proclos) -->
### CubeView

**Purpose.** Delivers the table of an OLAP view as it is defined in the designer (rows, columns, filters,
formats), with the rights of the view's creator. Use it to export or send what a view shows, for example with
the `Excel` or `Jasper` load.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `view` | text | yes | | the view's name, in the same project |
| `filter/dimension/@name`, `@element` | | no | | replaces the view's filter element of that dimension, which must be one of the view's filters. `*[A\|B]` takes several elements together, in a time dimension `*[01.01.2026-31.03.2026]` a period |
| `numberFormat` | pattern | no | the view's | format of the values |
| `language` | `de`, `en` | no | the view's, else the installation's | language of numbers and dates |
| `ommitColumnHeader` | boolean | no | `false` (the editor sets `true`) | leave out the view's column header rows |
| `ommitRowHeader` | boolean | no | | leave out the row header columns |

**Example**

```xml
<extract name="MonthlyReport" type="CubeView">
  <view>Regions</view>
  <filter>
    <dimension name="Time" element="2026" />
  </filter>
  <language>de</language>
</extract>
```

<!-- component: extracts/Dimension -->
### Dimension

**Purpose.** Reads a dimension's elements with their hierarchy and attributes as a tree. Use it to copy or
restructure a dimension, or as lookup source for element attributes (read in the tree format `ea`).

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query/dimension` | dimension filter | yes | | the dimension, and optionally conditions that restrict its elements (default mode `rootToBases`) |
| `withAttributes` | `true`, `false` | no | `true` | also read the elements' attributes |

**Example**

```xml
<extract name="RegionDim" type="Dimension">
  <connection nameref="olap" />
  <query>
    <dimension name="Region">
      <conditions>
        <condition type="accept" operator="equal" value="Lower Austria" mode="nodesToBases" />
      </conditions>
    </dimension>
  </query>
  <withAttributes>true</withAttributes>
</extract>
```

## Generated data

<!-- component: extracts/Tree -->
### Tree

**Purpose.** A hierarchy written into the project: elements, their children, weights and attributes. Use it
for small fixed dimensions (measures, versions, scenarios) that have no source system.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `constants/constant/@name` | text | yes | | an element; nested `constant` elements are its children |
| `constant/@weight` | number | no | `1.0` | the weight with which it adds up into its parent |
| `constant/@type` | `numeric`, `string` | no | `numeric` | the element's type |
| `constant/attribute/@name` (value as text), `@type` | `numeric`, `string` | no | `string` | an attribute value of the element |
| `constant/constant` | | no | | a child of the element, with the same options |

**Example**

```xml
<extract name="Measures" type="Tree">
  <constants>
    <constant name="Gross Profit">
      <constant name="Sales" />
      <constant name="Cost of Sales" weight="-1" />
    </constant>
    <constant name="Units">
      <attribute name="Unit">pcs</attribute>
    </constant>
  </constants>
</extract>
```

<!-- component: extracts/ConstantTree -->
### ConstantTree

**Deprecated.**

**Purpose.** A hierarchy written into the project as a table of rows (level, element, weight, type, then
attributes), which is the tree format `lewta`. Deprecated; use `Tree`.

| Option | Required | Meaning |
|---|---|---|
| `data/header/value` | yes | the column names |
| `data/row/value` | no | one row per element |

**Example**

```xml
<extract name="Versions" type="ConstantTree">
  <data>
    <header>
      <value>:level</value>
      <value>:element</value>
      <value>:weight</value>
      <value>:nodetype</value>
    </header>
    <row><value>1</value><value>All Versions</value><value>1</value><value /></row>
    <row><value>2</value><value>Actual</value><value>1</value><value /></row>
    <row><value>2</value><value>Budget</value><value>1</value><value /></row>
  </data>
</extract>
```

<!-- component: extracts/ConstantTable -->
### ConstantTable

**Purpose.** A small table written into the project. Use it for fixed mappings and parameter lists, for
example as source of a `Lookup` or a loop.

| Option | Required | Meaning |
|---|---|---|
| `data/header/value` | yes | the column names |
| `data/row/value` | no | the values, one `row` per line |

**Example**

```xml
<extract name="Regions" type="ConstantTable">
  <data>
    <header>
      <value>Code</value>
      <value>Region</value>
    </header>
    <row><value>N</value><value>North</value></row>
    <row><value>S</value><value>South</value></row>
  </data>
</extract>
```

<!-- component: extracts/Count -->
### Count

**Purpose.** Delivers a sequence of whole numbers, one per row. Use it to generate rows, for example as the
driver of a loop or to build number ranges.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `start` | number | yes | | first value |
| `end` | number | yes | | last value |
| `step` | number | no | `1` | the increment; a negative one counts down from `start` to `end`; `0` is not allowed |
| `alias` | text | no | `Numbers` | the column's name |

**Example**

```xml
<extract name="Years" type="Count">
  <start>2020</start>
  <end>2026</end>
  <alias>Year</alias>
</extract>
```

<!-- component: extracts/Calendar -->
### Calendar

**Purpose.** Generates a time hierarchy as a tree: years, half-years, quarters, months, weeks, days, hours,
minutes and seconds, in any selection, with element names and attributes built from date patterns. Use it for
every time dimension.

**General options**

| Option | Type | Meaning |
|---|---|---|
| `options/language` | ISO language code | language of month and day names |
| `options/timezone` | time zone id | the time zone for date calculations, including daylight saving; default UTC |
| `options/firstDayOfWeek` | day name | the first day of a week; default Sunday, whatever the language (the language alone names no country, and without one Java counts weeks the US way). For weeks as in most of Europe (ISO) set `monday` here and 4 in `minDaysInWeek` |
| `options/minDaysInWeek` | number | how many days a week needs to count as week 1 of a year; default 1 (see `firstDayOfWeek`) |
| `options/monthsOffset` | number | shifts the start of the year by this many months, for fiscal years; not together with a `weeks` level |

**Levels.** `levels` contains the levels to generate; they are nested in the fixed order `root`, `years`,
`halfyears`, `quarters`, `months`, `weeks`, `days`, `hours`, `minutes`, `seconds`.

| Option | Type | Meaning |
|---|---|---|
| `<level>/start`, `<level>/end` | value or variable | the range generated. On `years` both are required and set the calendar's bounds: a year, or one relative to the current year (`+1` is the next, `-2` the year before last); on the other levels they are optional and restrict the level to a part, for example months 1 to 6 |
| `<level>/pattern` | date pattern | how the level's element names are built |
| `<level>/@invertOrder` | boolean, default `false` | newest first |
| `levels/root/pattern` | text | the name of the top element, a fixed text |
| `<level>/specialElements/pattern` | patterns | additional elements of the level that are not dates, see Special elements below |
| `<level>/timetodate` | | additional consolidated elements that add up periods, see Time-to-date elements below |
| `<level>/attributes/attribute` | | an attribute of the level's elements, see Attributes below |

**Patterns** use the date symbols below; text in single quotes is taken literally (`yyyy 'Q'Q`).

| Symbol | Meaning | Example |
|---|---|---|
| `y`, `yyyy`, `yy` | year | 2025, 25 |
| `q` | half-year | 1, 2 |
| `Q` | quarter | 1 … 4 |
| `M`, `MM`, `MMM`, `MMMM` | month | 12, Dec, December |
| `v` | week of the year, counted within the calendar year; use with `y` | |
| `w` | week of the year, where a week can belong to the neighbouring year; use with `Y` | |
| `Y` | the year a week belongs to | |
| `W` | week of the month | |
| `d`, `D` | day of the month, day of the year | |
| `E`, `EEEE` | day of the week | Wed, Wednesday |

Do not mix `v` with `Y`, or `w` with `y`.

**Attributes** (`<level>/attributes/attribute`)

| Option | Meaning |
|---|---|
| `attribute/@name` | the attribute |
| `attribute/pattern` | how the attribute's value is built for each element of the level, with the same symbols |
| `attribute/language` | the language for this attribute, for example a month name per language |
| `attribute/ttdPattern` | the pattern for the level's time-to-date elements, if they are to get another value |
| `attribute/specialElementsPattern` | the pattern for the level's special elements |

**Time-to-date elements** (`<level>/timetodate`). Additional consolidated elements that add up periods, such
as "year to date".

| Option | Meaning |
|---|---|
| `timetodate/pattern` | the names of the time-to-date elements; it must differ from the level's own pattern, so that the elements can be told apart |
| `timetodate/referenceLevel` | the level within which periods are added up: `years` for year-to-date, `quarters` for quarter-to-date; default `root`. A level that the calendar doesn't have is an error |
| `timetodate/root` | the element under which the time-to-date elements are placed; needed with the reference level `root` |
| `timetodate/mode` | how the elements are built, see below |

| `mode` | Result |
|---|---|
| `timeToDate` | each element sums all periods from the first of the reference period up to itself. The usual year-to-date |
| `timeFromDate` | each element sums from itself to the last period: "year to go" |
| `timeToDateDeep` | as `timeToDate`, built recursively (each element contains the one before plus one period): fewer consolidations, a deeper hierarchy |
| `timeFromDateDeep` | as `timeFromDate`, built recursively |
| `storedTTDValues` | for data that is delivered already accumulated: the base elements hold the to-date values, and consolidated elements compute the single period by subtracting the previous one (weight −1) |

**Special elements** (`<level>/specialElements/pattern`). Additional elements of a level that are not dates,
for example a closing period. Several patterns are separated by semicolons; a pattern that starts with `^`
puts its element before the regular ones, otherwise it comes after them. On the level `months`, the pattern
`^yyyy '~'; yyyy 13; yyyy 14` generates "2025 ~" before January and "2025 13" and "2025 14" after December.

**Example**

```xml
<extract name="Time" type="Calendar">
  <options>
    <language>de</language>
  </options>
  <levels>
    <root><pattern>'All years'</pattern></root>
    <years><start>2024</start><end>2026</end><pattern>yyyy</pattern></years>
    <quarters><pattern>yyyy 'Q'Q</pattern></quarters>
    <months><pattern>yyyy-MM</pattern></months>
  </levels>
</extract>
```

**Notes**

- A date outside the years' range gives an empty result of a pattern.
- A week below months ends at the month's end; below quarters or half-years without months, at the quarter's or
  half-year's end. A week crossing such a boundary is split: each period gets an element for its part of the week, with that part's days.
- The `Dimension` load of a time dimension keeps this calendar with the dimension, and KJUB's Timespan elements
  count with it: a full year in a dimension with `monthsOffset` is its fiscal year, and full weeks start on
  `firstDayOfWeek` where it is set (else on Monday, whatever the language).

<!-- component: extracts/Metadata -->
### Metadata

**Purpose.** Reads the description of what a connection offers, not its data: for a database the catalogs,
schemas, tables, columns and procedures; for an OLAP connection the databases, cubes, dimensions and
attributes. Use it to drive loops over tables or cubes, or to document a source.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `query/selector` | text | yes | what to list; the selectors depend on the connection type (for relational connections: `catalog`, `schema`, `table`, `column`, `procedure`, `procedureParameter`, `primaryKey`, `foreignKey`) |
| `query/filters/filter/@name`, `@value` | | no | restricts the list; the filter names depend on the selector (for relational connections: `catalogPattern`, `schemaPattern`, `tablePattern`, `tableTypes`, `columnPattern`, `procedurePattern`; for `primaryKey` and `foreignKey` the table's name in `tablePattern`, or none for every table where the database allows it) |

**Example**

```xml
<extract name="SalesTables" type="Metadata">
  <connection nameref="erp" />
  <query>
    <selector>table</selector>
    <filters>
      <filter name="schemaPattern" value="sales" />
      <filter name="tablePattern" value="%" />
    </filters>
  </query>
</extract>
```

## Services

<!-- component: extracts/GoogleAnalytics -->
### GoogleAnalytics

**Purpose.** Reads a report from Google Analytics 4 through a `GoogleAnalytics` connection: the chosen
dimensions and metrics for a date range, one row per combination of the dimensions' values.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `property` | text | no | the connection's | the GA4 property id |
| `startDate`, `endDate` | date or relative expression | yes | `7daysAgo`, `today` | the range: `YYYY-MM-DD`, `today`, `yesterday` or `NdaysAgo` |
| `limit` | number | no | `10000` | the most rows read; `0` reads all |
| `columns/dimensions/dimension/@name` | GA4 dimension name | no | | at most 9, for example `date`, `country`, `sessionDefaultChannelGroup`, `customEvent:…` |
| `columns/metrics/metric/@name` | GA4 metric name | yes | | 1 to 10, for example `sessions`, `activeUsers`, `totalRevenue` |
| `dimensionFilter`, `metricFilter` | filter | no | | which rows: one `filter`, or `and`, `or`, `not` around further ones (below) |
| `orderBys/orderBy/@dimension`, `@metric`, `@desc` | | no | | the order of the rows |
| `keepEmptyRows` | boolean | no | `false` | also rows whose metrics are all 0 |
| `currencyCode` | text | no | the property's | the currency of revenue metrics, for example `EUR` |

A `filter` names its `field` and holds one test: `string` (the text; `match` `exact`, `beginsWith`, `endsWith`,
`contains`, `fullRegexp` or `partialRegexp`; `caseSensitive`), `inList` (`value` elements), `numeric` (the
number; `operation` `equal`, `lessThan`, `lessThanOrEqual`, `greaterThan` or `greaterThanOrEqual`), `between`
(`from`, `to`) or `empty`. A `dimensionFilter` tests dimensions, a `metricFilter` metrics.

**Example**

```xml
<extract name="Visits" type="GoogleAnalytics">
  <connection nameref="GA" />
  <startDate>30daysAgo</startDate>
  <endDate>yesterday</endDate>
  <limit>0</limit>
  <columns>
    <dimensions>
      <dimension name="date" />
      <dimension name="country" />
    </dimensions>
    <metrics>
      <metric name="sessions" />
      <metric name="totalRevenue" />
    </metrics>
  </columns>
  <dimensionFilter>
    <and>
      <filter field="country"><inList><value>Austria</value><value>Germany</value></inList></filter>
      <not><filter field="deviceCategory"><string>tablet</string></filter></not>
    </and>
  </dimensionFilter>
  <orderBys>
    <orderBy dimension="date" />
  </orderBys>
</extract>
```

**Notes**

- The dimensions are text (`date` as `20261216`); the metrics are numbers: whole numbers for counts, decimals
  for the others (revenue, durations, rates).
- Google returns at most 250,000 rows per request; the extract reads request after request up to `limit`.
- Every request costs the property quota tokens, more with many dimensions, long ranges and dimensions with many
  values such as `pagePath`. A warning in the log says when a quota is nearly used up; a used-up quota or a
  passing error of Google's is retried a few times with growing waits.
- A warning also says when Google left rows out for privacy (thresholding, rows with few users) or sampled the
  report (its figures are then estimates).
- Filters in the extract are cheaper than filtering its rows later: Google then sends fewer rows.

