# ETL components: transforms

A transform reads one or more sources (extracts or other transforms) and delivers rows or a tree. Shared
options and concepts: [`common.md`](common.md). Index of all components: [`README.md`](README.md).

Contents: [working on rows](#working-on-rows) · [combining sources](#combining-sources) ·
[building trees](#building-trees) · [working on trees](#working-on-trees) · [scripts and special purposes](#scripts-and-special-purposes)

Options that most transforms have, not repeated in the tables: `sources/source/@nameref`, `sources/source/@format`
for tree sources ([`common.md` §4](common.md#4-tree-formats-format-treeformat)) and `cache` (§6).

**The `target` of a table transform.** Several transforms describe their output columns in the same way:

| Option | Meaning |
|---|---|
| `target/coordinates/coordinate` with `input/@nameref` or `@constant`, `@name` | an output column that identifies the row (a key, a dimension element) |
| `coordinate/@order` | `NONE`, `ASC`, `DESC`: sort the result by this column |
| `target/coordinates/@include`, `@exclude` | regular expressions on the source's column names: take or leave out matching columns as coordinates |
| `target/measures/measure` with `input`, `@name` | an output column that holds a value |
| `measure/@aggregate` | how values are combined when rows fall together: `sum`, `min`, `max`, `avg`, `count`, `first`, `last`, `group_concat`, `var_samp`, `stddev_samp` and others; `none` to not combine |
| `measure/@type` | `numeric` (default) or `text` |
| `target/measures/@include`, `@exclude` | as for coordinates |

## Working on rows

<!-- component: transforms/FieldTransform -->
### FieldTransform

The default transform type.

**Purpose.** Works row by row on one or more sources: adds computed columns through functions, filters rows,
and selects, renames or reorders the output columns. Use it for everything that concerns single rows:
formatting, concatenating, looking up, calculating. For work across rows there are `TableAggregation`,
`TableJoin` and the normalization transforms.

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source/@nameref` | reference | yes | | the input; several sources are read one after the other, as a union |
| `sources/source/@format` | tree format | no | | layout in which a tree source is read ([`common.md` §4](common.md#4-tree-formats-format-treeformat)) |
| `functions/function` | function | no | | computed columns ([`functions.md`](functions.md)); a function can use another function's result |
| `filter` | row filter | no | | [`common.md` §7](common.md#7-row-filter-filter); conditions can test source columns and function results |
| `target/coordinates/coordinate` | | no | | the output columns, in this order; without `target`, all source columns and all functions are output |
| `coordinate/@name` | text | no | the input's name | the output column's name |
| `coordinate/input/@nameref`, `@constant` | | yes | | the column, function or fixed value shown in the output column |
| `target/coordinates/@include`, `@exclude` | regular expression | no | | adds or removes source columns whose name matches |
| `cache` | `none`, `memory`, `disk` | no | `none` | [`common.md` §6](common.md#6-cache) |

**Output.** Rows: one per input row that passes the filter.

**Example**

```xml
<transform name="T_Customers" type="FieldTransform">
  <sources>
    <source nameref="E_Customers" />
  </sources>
  <functions>
    <function name="FullName" type="Concatenation">
      <inputs>
        <input nameref="FirstName" />
        <input nameref="LastName" />
      </inputs>
      <parameters>
        <delimiter>#space</delimiter>
      </parameters>
    </function>
  </functions>
</transform>
```

<!-- component: transforms/TableView -->
### TableView

**Purpose.** Filters and sorts the rows of a source, and optionally takes only a range of them. Use it when
rows are to be selected and the columns stay as they are.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `filter` | row filter | no | | [`common.md` §7](common.md#7-row-filter-filter) |
| `sorter/input/@nameref`, `@order` | `asc`, `desc`, `none` | no | `asc` | sort by these columns, in this order |
| `start`, `end` | number | no | | the first and last row delivered, after filtering and sorting |

**Example**

```xml
<transform name="LargeOrders" type="TableView">
  <sources>
    <source nameref="Orders" />
  </sources>
  <filter type="and">
    <input nameref="Amount">
      <condition type="accept" operator="inRange" value="[1000,]" />
    </input>
  </filter>
  <sorter>
    <input nameref="Amount" order="desc" />
  </sorter>
  <end>100</end>
</transform>
```

**Notes**

- Sorting needs the rows in colibri's working database; a sorted TableView is therefore cached.
- `start` and `end` count the rows after filtering and sorting.
- Sorting compares as text where the source delivers text: `10` comes before `2`.
- A preview reads on until enough rows match the filter, which takes long when few do in a large source. It sorts only
  the rows it has read, so they need not be the first ones of the whole result.

<!-- component: transforms/TableAggregation -->
### TableAggregation

**Purpose.** Groups rows: rows with the same coordinate values become one row, and their measures are
combined (summed, counted, concatenated). The equivalent of `GROUP BY`. Use it to bring data to the
granularity of a cube, or to remove duplicates (coordinates only, no measures).

| Option | Type | Required | Meaning |
|---|---|---|---|
| `target/coordinates`, `target/measures` | see above | no | the grouping columns and the aggregated values |
| `functions/function`, `filter` | | no | as in `FieldTransform`: computed columns and a row filter, applied before grouping |
| `target/measures/@valuename` | text | no | the name of the value column when the measures are written as rows |

**Example**

```xml
<transform name="SalesByMonth" type="TableAggregation">
  <sources>
    <source nameref="Orders" />
  </sources>
  <target>
    <coordinates>
      <coordinate name="Customer">
        <input nameref="CustomerID" />
      </coordinate>
      <coordinate name="Month">
        <input nameref="OrderMonth" />
      </coordinate>
    </coordinates>
    <measures>
      <measure name="Amount" aggregate="sum">
        <input nameref="Amount" />
      </measure>
      <measure name="Orders" aggregate="count">
        <input nameref="OrderID" />
      </measure>
    </measures>
  </target>
</transform>
```

**Notes**

- A measure that names no aggregation is summed.
- In a numeric measure an empty text counts as 0, also for `min`, `avg` and `count`; a value that is missing altogether
  (`null` from a database) is left out.
- `first` and `last` are the values of the group's first and last row in the source's order.
- The grouping is done in colibri's working database.
- A preview groups only the first rows of the source, or the first that match the filter: its sums are not those of the whole result.

<!-- component: transforms/TableNormalization -->
### TableNormalization

**Purpose.** Turns columns into rows (unpivot): a source with one column per measure, for example `Jan`,
`Feb`, `Mar`, becomes rows with a column that names the measure and one value column. Use it to load wide
tables, such as spreadsheets, into a cube.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `target/coordinates` | see above | no | | the columns that stay as they are |
| `target/measures/measure` | see above | yes | | the columns that become rows; `@name` is the value written into the new column |
| `target/measures/@normalize` | text | yes | | the name of the new column that holds the measures' names |
| `target/measures/@valuename` | text | no | `#Value` | the name of the new value column |
| `target/measures/@aggregate` | as `measure/@aggregate` | no | | default for all measures |
| `measure/@delimiter` | text | no | | split a measure's value at this text into several rows; an empty part gives a row with an empty value, empty parts at the end none |
| `ignoreEmpty` | boolean | no | `false` | leave out rows whose value, or part of a split value, is empty or 0; this is faster and, with an aggregation, needs less memory |
| `functions/function`, `filter` | | no | | as in `FieldTransform` |

A measure that names no aggregation is not aggregated; the transform is fastest that way.

**Empty values.** A measure is a number unless it says `type="text"`, and the empty value of a number becomes `0`. To keep
it empty, give the measure `type="text"`; to leave its row out, set `ignoreEmpty` (which also leaves out rows with a real 0).

**Example**

```xml
<transform name="SalesData" type="TableNormalization">
  <sources>
    <source nameref="Orders" />
  </sources>
  <target>
    <coordinates>
      <coordinate name="Region">
        <input nameref="Town" />
      </coordinate>
      <coordinate name="Version">
        <input constant="Actual" />
      </coordinate>
    </coordinates>
    <measures normalize="Measures" valuename="Value">
      <measure name="Units">
        <input nameref="Quantity" />
      </measure>
      <measure name="Sales">
        <input nameref="Amount" />
      </measure>
      <measure name="Orders">
        <input constant="1" />
      </measure>
    </measures>
  </target>
  <ignoreEmpty>true</ignoreEmpty>
</transform>
```

<!-- component: transforms/TableDenormalization -->
### TableDenormalization

**Purpose.** Turns rows into columns (pivot), the reverse of `TableNormalization`: the values of one column
become column names, and the rows with the same coordinates become one row.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `target/coordinates` | see above | no | | the columns that identify an output row |
| `target/measures/@denormalize` | column name | yes | | the column whose values become the new columns |
| `target/measures/measure/@name` with `input` | | yes | | one per new column: `@name` is the value looked for in the denormalize column, `input` the column the value is taken from |
| `functions/function`, `filter` | | no | | as in `FieldTransform` |

A measure that names no aggregation is summed. With `aggregate="none"` on all measures, rows are not combined: each source row gives
one row, with its value in one of the new columns. Where there is no row for a measure, it is `0`, or empty if its `type` is `text`.

**Example**

```xml
<transform name="SalesWide" type="TableDenormalization">
  <sources>
    <source nameref="SalesData" />
  </sources>
  <target>
    <coordinates>
      <coordinate name="Customers">
        <input nameref="Customers" />
      </coordinate>
    </coordinates>
    <measures denormalize="Measures">
      <measure name="Units">
        <input nameref="Value" />
      </measure>
      <measure name="Sales">
        <input nameref="Value" />
      </measure>
    </measures>
  </target>
</transform>
```

<!-- component: transforms/FieldList -->
### FieldList

**Purpose.** Delivers the column names of a source as rows, one row per column. Use it to drive something by
the structure of a source.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `alias` | text | no | `Column` | the name of the output column |

**Example**

```xml
<transform name="OrderColumns" type="FieldList">
  <sources>
    <source nameref="Orders" />
  </sources>
  <alias>Column</alias>
</transform>
```

## Combining sources

<!-- component: transforms/TableJoin -->
### TableJoin

**Purpose.** Joins two sources by key columns (for a third one, join the result again), as an SQL join: the output has the columns of all
sources.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source` | | yes | | the sources to join |
| `joins/join/left/@nameref`, `right/@nameref` | source names | yes | | the two sources of a join |
| `join/left/key`, `join/right/key` with `@nameref` or `@constant` | | no | | the key columns, pairwise in the same order |
| `join/@type` | `inner`, `left outer`, `right outer`, `full` | no | `inner` | |
| `join/conditions/condition/@type` | `eq`, `ne`, `le`, `lt`, `ge`, `gt` | no | `eq` | the comparison of a key pair, if not equality; values are compared as numbers only if the columns are numeric, otherwise as text |
| `joins/@persist` | boolean | no | `false` | `false`: the right source is held in memory during the join, which is faster; for an inner join make the smaller source the right one. `true`: both sources are stored in colibri's working database first; only for very large data that does not fit into memory. A join with a condition other than `eq` is always done this way |
| `join/@unique` | boolean | no | `false` | for a join in memory: state that every key occurs only once in the right source, which makes the join faster |

**Example**

```xml
<transform name="OrdersWithCustomers" type="TableJoin">
  <sources>
    <source nameref="Orders" />
    <source nameref="Customers" />
  </sources>
  <joins>
    <join type="left outer" unique="true">
      <left nameref="Orders">
        <key nameref="CustomerID" />
      </left>
      <right nameref="Customers">
        <key nameref="ID" />
      </right>
    </join>
  </joins>
</transform>
```

**Notes**

- `inner` delivers the rows that have a partner in both sources; `left outer` delivers all rows of the left
  source, with empty values where the right source has no partner; `full` delivers all rows of both.

<!-- component: transforms/TableUnion -->
### TableUnion

**Purpose.** Appends the rows of several sources to one result. The sources must have matching columns.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source` | | yes | | the sources, in the order their rows are delivered |
| `target/coordinates/coordinate` | | no | the first source's columns | the output columns |
| `warnings` | boolean | no | `true` | warn when the sources' column types differ |

**Example**

```xml
<transform name="AllOrders" type="TableUnion">
  <sources>
    <source nameref="OrdersShop" />
    <source nameref="OrdersStore" />
  </sources>
</transform>
```

<!-- component: transforms/TableLoop -->
### TableLoop

**Purpose.** Runs a source repeatedly with different variable values and appends the results. The loop source
delivers one row per run; its columns are set as variables of the same names, and the base source, which uses
those variables (for example in its query), is evaluated again for each row. Use it to read the same data for
many parameters: a query per company, a file per day, a web address per id.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source` | | yes | | the base source that is run for each loop row |
| `loops/loop/@nameref`, `@format` | | yes | | the source of the loop rows; each column must be defined as a variable of the project |
| `target/coordinates/coordinate` | | no | | the output columns |
| `parallel` | number | no | `1` | how many runs execute at the same time |
| `streaming` | boolean | no | `false` | only useful with `parallel` above 1. `false`: every run is first stored completely, and the result keeps the order of the runs and of the rows within them. `true`: rows are passed on as they arrive from any run, without being stored; the result's order is the order of arrival. |
| `enableCCC` | boolean | no | `false` | let the runs reuse cached sources that do not depend on the loop variables, instead of reading them again for every run |

**Example**

```xml
<transform name="OrdersPerCompany" type="TableLoop">
  <sources>
    <source nameref="OrdersOfCompany" />
  </sources>
  <loops>
    <loop nameref="Companies" />
  </loops>
  <parallel>4</parallel>
</transform>
```

**Notes**

- The names of the loop source's columns must be exactly the names of the variables the base source uses.
- The runs' results are appended to each other. Columns are matched by name. If a run has as many columns as the first one but
  another name for one of them, that column is taken by its position; an expression without a name, such as `'${city}'`, is
  named differently in each run by some databases. With a `target`, columns are found by name only: give expressions a name (`as`).
- Each run logs the variable values it was started with.
- With `streaming`, a run that fails fails the transform: the runs still going are stopped, and the job that
  reads the transform fails, rather than going on without the rows of the failed run. A run that never ends,
  such as one reading a message queue, holds the transform open until it fails or is stopped.

<!-- component: transforms/SQLTransform -->
### SQLTransform

**Purpose.** Runs an SQL statement on other sources: the sources are loaded into colibri's working database
as tables, named after the sources, and the statement's result is delivered. Use it for joins, groupings or
conditions that are easier to write in SQL than to build from transforms.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source` | | yes | | the sources available as tables |
| `query` | SQL | yes | | the statement; write the sources' names in double quotes, exactly as they are called, and the columns too |
| `query/@persist` | boolean | no | `false` | keep the tables on disk instead of in memory |

**Example**

```xml
<transform name="TopCustomers" type="SQLTransform">
  <sources>
    <source nameref="Orders" />
    <source nameref="Customers" />
  </sources>
  <query>select c."Name", sum(cast(o."Amount" as numeric)) as "Amount"
from "Orders" o join "Customers" c on c."ID" = o."CustomerID"
group by c."Name"
having sum(cast(o."Amount" as numeric)) &gt; 10000</query>
</transform>
```

## Building trees

These transforms build a hierarchy from rows, as source of a `Dimension` load. They share:

| Option | Values | Meaning |
|---|---|---|
| `sources/@format` | tree format | how a tree source is read as rows ([`common.md` §4](common.md#4-tree-formats-format-treeformat)) |
| `target/<part>/@default` | text | for each part of a row (parent, child, level, element, type, weight): the value used when its column is empty |
| `consolidationMode` | `multiple` (default), `first`, `last` | what happens when an element is delivered below more than one parent: keep it below all of them, below the first, or below the last |
| `target/attributes/attribute/@name`, `@type` | `string`, `numeric` | the attributes the elements can have |
| `target/@default` | element name | an additional element that is not in the source, usually the one a `Cube` load maps unknown elements to (its `default`) |
| `target/@parent` | element name | an additional top element under which the whole tree is placed |
| `sorter/input/@name`, `@order` | `asc`, `desc`, `none` | sort the children of each element by name (`:element`) or by an attribute; of several inputs, the next one decides where the values are equal |
| `sorter/@sortPositions` | boolean, default `false` | also sort the elements' positions in the dimension as a whole, which decides the order of the top elements; without it only the top elements among themselves and the children of each element are sorted |

<!-- component: transforms/TreeFH -->
### TreeFH

**Purpose.** Builds a hierarchy from rows that have one column per level ("full hierarchy"), for example
`Country`, `Region`, `City`. Each row is a path from the top to a base element.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `target/levels/level/input` | column or constant | yes | | one `level` per hierarchy level, from top to bottom |
| `level/weight` | column or constant | no | `1` | the weight with which the element adds up into its parent |
| `level/attributes/attribute/@name` with `input` | | no | | attribute values of this level's elements |
| `target/@skipEmpty` | boolean | no | `true` | what happens when a level's value is empty: `true` leaves the level out, and the next level's element is put below the one before; `false` ends the row's path there, with a warning if a lower level has a value |
| `target/@default` | text | no | | an element that is added to the tree, for example for values without assignment |
| `target/@parent` | text | no | | the element below which the `default` element is placed, if it exists; without it, at the top |
| `target/@type` | `numeric`, `string` | no | `numeric` | the type of the base elements |

**Example**

```xml
<transform name="Organisation" type="TreeFH">
  <sources>
    <source nameref="Employees" />
  </sources>
  <target skipEmpty="false" type="numeric">
    <attributes>
      <attribute name="Name" />
    </attributes>
    <levels>
      <level>
        <input constant="All Departments" />
      </level>
      <level>
        <input nameref="DepartmentCode" />
        <attributes>
          <attribute name="Name">
            <input nameref="DepartmentName" />
          </attribute>
        </attributes>
      </level>
      <level>
        <input nameref="Division" />
      </level>
    </levels>
  </target>
</transform>
```

**Notes**

- `level/weight` names its value directly: `<weight nameref="Share" />` or `<weight constant="-1" />`, without `input`.
- An element name exists once per dimension: the same value on two levels is one element, not two. Codes that
  repeat across levels (a group `10` and a channel `10` below it) need a prefix on one level, for example `G10`
  for the group, with the readable text in an attribute.

<!-- component: transforms/TreePC -->
### TreePC

**Purpose.** Builds a hierarchy from rows that each name a parent and a child ("parent-child"). Use it for
hierarchies of any depth, as they come from organisation or account structures.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `target/parent/input`, `target/child/input` | column or constant | yes | the parent and the child of a row; `@default` gives the value used when the column is empty |
| `target/weight/input` | | no | the child's weight |
| `target/type/input` | | no | the child's element type |
| `target/attributes/attribute/@name` with `input` | | no | attribute values of the child |

**Example**

```xml
<transform name="Accounts" type="TreePC">
  <sources>
    <source nameref="AccountTable" />
  </sources>
  <target parent="All Accounts">
    <parent>
      <input nameref="ParentAccount" />
    </parent>
    <child>
      <input nameref="Account" />
    </child>
    <weight>
      <input nameref="Sign" />
    </weight>
    <attributes>
      <attribute name="Name" type="string">
        <input nameref="AccountName" />
      </attribute>
    </attributes>
  </target>
</transform>
```

<!-- component: transforms/TreeLE -->
### TreeLE

**Purpose.** Builds a hierarchy from rows in level order: each row has a level number and an element, and an
element belongs below the last element before it that has a smaller level. This is the tree format `lewta`. The first row's level is that of
the top elements; a smaller one later fails the run. A row whose level is not a number is left out with a warning.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `target/level/input`, `target/element/input` | column or constant | yes | the level number and the element |
| `target/weight/input`, `target/type/input` | | no | weight and element type |
| `target/attributes/attribute/@name` with `input` | | no | attribute values |

**Example**

```xml
<transform name="Products" type="TreeLE">
  <sources>
    <source nameref="ProductLevels" />
  </sources>
  <target>
    <level>
      <input nameref="Level" />
    </level>
    <element>
      <input nameref="Product" />
    </element>
  </target>
</transform>
```

<!-- component: transforms/TreeNC -->
### TreeNC

**Purpose.** Builds a hierarchy from rows in the OLAP server's node/consolidation format (`ncw`): a row is
either a node or one of the node's children, told apart by a type column.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `target/type/input`, `target/element/input` | column or constant | yes | the row's type and the element |
| `target/weight/input` | | no | the weight |
| `target/attributes/attribute/@name` with `input` | | no | attribute values |

**Example**

```xml
<transform name="Regions" type="TreeNC">
  <sources>
    <source nameref="RegionRows" />
  </sources>
  <target>
    <type>
      <input nameref="RowType" />
    </type>
    <element>
      <input nameref="Region" />
    </element>
    <weight>
      <input constant="1" />
    </weight>
  </target>
</transform>
```

## Working on trees

`TreeView` and `TreeNodes` select elements with the conditions of a dimension filter, as the OLAP extracts do
([`extracts.md`](extracts.md#olap)); `TreeJoin` and `TreeView` sort as the transforms that build trees do (above).

| Option | Values | Meaning |
|---|---|---|
| `query/conditions/condition/@type` | `accept` (default), `deny`, `restrict` | add what matches, remove it, or keep only it |
| `condition/@operator`, `@value` | `equal`, `contains`, `like` (default), `inRange`, `isEmpty` | how the element (or the attribute) is compared with the value |
| `condition/@attribute` | attribute name | compare this attribute's value instead of the element's name |
| `condition/@mode` | `rootToNodes` (default), `onlyNodes`, `onlyBases`, `onlyRoots`, `nodesToBases`, `rootToBases`, `rootToConsolidates` | which elements, relative to the matching ones, are taken |
| `condition/@ignoreCase` | `true` (default), `false` | compare without regard to upper and lower case |
| `sorter/input/@name`, `@order` | `asc`, `desc`, `none` | sort the children of each element by name (`:element`) or by an attribute |
| `sorter/@sortPositions` | boolean, default `false` | also sort the elements' positions in the dimension as a whole |

<!-- component: transforms/TreeJoin -->
### TreeJoin

**Purpose.** Puts several trees together into one: each source tree is hung below an element of the result,
or at the top. Use it to combine hierarchies, for example several parallel hierarchies of one dimension.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `sources/source/@nameref` | | yes | | the trees, in order |
| `sources/source/@root` | element name | no | the top | the element below which this source's tree is placed; created at the top if it doesn't exist. A link that would put an element below itself is left out with a warning |
| `sources/source/@weight` | number | no | `1` | the weight of this tree's top elements below that element |
| `sorter` | | no | | as above |

**Example**

```xml
<transform name="CustomersAll" type="TreeJoin">
  <sources>
    <source nameref="CustomersByRegion" />
    <source nameref="CustomersBySalesPerson" />
  </sources>
</transform>
```

<!-- component: transforms/TreeView -->
### TreeView

**Purpose.** Selects part of a tree with a dimension filter ([`extracts.md`](extracts.md), OLAP section) and optionally sorts
it: for example only one branch, or only the base elements.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `query/conditions/condition` | dimension filter condition | no | mode `rootToNodes` | which elements are kept: the conditions of a `conditions` block are applied in order, several blocks are an "or" ([`extracts.md`](extracts.md#how-conditions-combine)) |
| `sorter` | | no | | as above |

**Example**

```xml
<transform name="EuropeOnly" type="TreeView">
  <sources>
    <source nameref="Customers" />
  </sources>
  <query>
    <conditions>
      <condition type="accept" operator="equal" value="Europe" mode="nodesToBases" />
    </conditions>
  </query>
  <sorter>
    <input name=":element" order="asc" />
  </sorter>
</transform>
```

<!-- component: transforms/TreeNodes -->
### TreeNodes

**Purpose.** Works on the elements of a tree like `FieldTransform` works on rows: computes
attributes with functions, for all elements or for those a dimension filter selects. The hierarchy stays as it is.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `query/conditions/condition` | dimension filter condition | no | which elements the functions work on, the others stay as they are: the conditions of a `conditions` block are applied in order, several blocks are an "or" ([`extracts.md`](extracts.md#how-conditions-combine)) |
| `functions/function` | | no | computed values; the element's name and attributes are their inputs |
| `target/attributes/attribute/@name`, `@type` with `input` | | no | the attributes of the result; with a `target`, only these remain |

**Example**

```xml
<transform name="CustomersUpper" type="TreeNodes">
  <sources>
    <source nameref="Customers" />
  </sources>
  <functions>
    <function name="NameUpper" type="UpperLower">
      <inputs>
        <input nameref="Name" />
      </inputs>
      <parameters>
        <case>upper</case>
      </parameters>
    </function>
  </functions>
  <target>
    <attributes>
      <attribute name="Name">
        <input nameref="NameUpper" />
      </attribute>
    </attributes>
  </target>
</transform>
```

<!-- component: transforms/TreeXSLT -->
### TreeXSLT

**Purpose.** Restructures a tree with an XSLT stylesheet: the tree is written as XML, the stylesheet is
applied, and the result is read as a tree again.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `xslt` | XSLT | yes | the stylesheet itself (not a file name), best in a `CDATA` section |
| `normalizer/xmlelement` | attribute name | yes | the attribute whose value is each element's XML name; `:element` takes the element's name. A tree read by `XmlTree` or `JsonTree` has it in `_OrigName` |
| `normalizer/xmlcontent` | attribute name | no | the attribute written as each XML element's text, and read back into it |
| `normalizer/etlelement` | text | no | where the tree elements' names come from when the result is read back, as in the `XmlTree` extract |

**Example**

```xml
<transform name="Restructured" type="TreeXSLT">
  <sources>
    <source nameref="Customers" />
  </sources>
  <normalizer>
    <xmlelement>:element</xmlelement>
    <xmlcontent>Name</xmlcontent>
  </normalizer>
  <xslt><![CDATA[
    <xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
      <xsl:template match="@*|node()"><xsl:copy><xsl:apply-templates select="@*|node()"/></xsl:copy></xsl:template>
      <xsl:template match="Inactive"/>
    </xsl:stylesheet>
  ]]></xslt>
</transform>
```

**Notes**

- A tree with several roots is written under one new root `Normalizer`, which the stylesheet sees and which
  stays in the result.
- An element whose XML name is empty or not a valid XML name (a number, for example: the entries of a JSON
  array) is left out with its subelements, with a warning. When that happens to the only root, the transform
  fails with "Document root invalid".

## Scripts and special purposes

<!-- component: transforms/RScript -->
### RScript

**Purpose.** Runs an R script on the sources and delivers one of its data sets as rows. Each source is
available in the script as a data frame of the source's name. **Not supported at present**: it needs an R
installation on the server, and whether it will be supported again is undecided.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `script` | R | yes | the script |
| `script/@dataset` | text | yes | the name of the data frame that is delivered |
| `packages/package/@name` | text | no | R packages to load before the script runs |

**Example**

```xml
<transform name="Forecast" type="RScript">
  <sources>
    <source nameref="SalesByMonth" />
  </sources>
  <script dataset="forecast">forecast &lt;- SalesByMonth
forecast$Amount &lt;- forecast$Amount * 1.05</script>
</transform>
```
