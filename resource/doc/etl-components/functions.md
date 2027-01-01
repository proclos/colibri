# ETL components: functions

Functions live inside a transform (`functions/function`), mostly a `FieldTransform`. Each computes one new
column, named by the function's `@name`, from its inputs. Shared options and concepts: [`common.md`](common.md). Index of
all components: [`README.md`](README.md).

Contents: [text](#text) · [numbers and dates](#numbers-and-dates) · [translating values](#translating-values) ·
[across rows](#across-rows) · [scripts](#scripts) · [other](#other)

Every function has:

| Option | Meaning |
|---|---|
| `inputs/input/@nameref` | a column of the transform's source, or the result of another function; not a name the transform's `target` gives a column (that fails with "Cannot bind to input …") |
| `inputs/input/@constant` | a fixed value instead of a column |
| `parameters/...` | the function's own options, listed per function |

In text options, `#space` stands for a space character, since leading and trailing spaces of a value are cut
off.

A function that fails for a row (a script's exception, a text where a number is needed) leaves the column empty in that row, and
the run goes on with a warning. A wrong configuration, and a lookup source that can't be read, fail the run.

## Text

<!-- component: functions/Concatenation -->
### Concatenation

**Purpose.** Joins the inputs to one text, either one after the other with a delimiter or by a template.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `inputs/input` | | at least one | | the parts, columns or constants |
| `parameters/delimiter` | text | no | empty | put between the parts |
| `parameters/template` | text | no | | the result's pattern with `#{name}` placeholders for the inputs, for example `#{FirstName}_#{LastName}`; replaces the delimiter |
| `parameters/exclusion` | text | no | | if the first input has exactly this value, it is returned alone and nothing is joined |

**Example**

```xml
<function name="ProductKey" type="Concatenation">
  <inputs>
    <input nameref="Category" />
    <input nameref="ProductID" />
  </inputs>
  <parameters>
    <delimiter>-</delimiter>
  </parameters>
</function>
```

<!-- component: functions/SubString -->
### SubString

**Purpose.** Cuts a part out of a text by character positions.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/begin` | number | no | `1` | the first character taken, counted from 1 |
| `parameters/end` | number | no | the text's end | the last character taken |
| `parameters/fromSide` | `left`, `right` | no | `left` | the side from which positions are counted |
| `parameters/negation` | boolean | no | `false` | return the text without the part instead of the part |

**Example**

```xml
<function name="Year" type="SubString">
  <inputs>
    <input nameref="OrderDate" />
  </inputs>
  <parameters>
    <begin>1</begin>
    <end>4</end>
  </parameters>
</function>
```

<!-- component: functions/Split -->
### Split

**Purpose.** Returns one part of a text that is divided by separator characters, for example the second part
of `A-B-C`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/separator` | text | yes | | the separator; every character of it counts as a separator, and empty parts are skipped |
| `parameters/occurence` | number | yes | `1` | which part to return, counted from 1 |
| `parameters/default` | text | no | empty | returned when the text has fewer parts |

**Example**

```xml
<function name="Region" type="Split">
  <inputs>
    <input nameref="Path" />
  </inputs>
  <parameters>
    <separator>/</separator>
    <occurence>2</occurence>
  </parameters>
</function>
```

<!-- component: functions/Replace -->
### Replace

**Purpose.** Replaces every part of a text that matches a regular expression.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/regexp` | regular expression | no | | what to replace |
| `parameters/replacement` | text | no | empty | the replacement, taken literally (no group references) |

**Example**

```xml
<function name="Phone" type="Replace">
  <inputs>
    <input nameref="PhoneRaw" />
  </inputs>
  <parameters>
    <regexp>[^0-9+]</regexp>
    <replacement></replacement>
  </parameters>
</function>
```

<!-- component: functions/UpperLower -->
### UpperLower

**Purpose.** Changes the case of a text.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/case` | `upper`, `lower`, `firstcase` | yes | | upper case, lower case, or `firstcase`: the spelling in which the value occurred first is used for all values that differ only in case |
| `parameters/verifycase` | boolean | no | `false` | warn when values differ only in case |

**Example**

```xml
<function name="CityUpper" type="UpperLower">
  <inputs>
    <input nameref="City" />
  </inputs>
  <parameters>
    <case>upper</case>
  </parameters>
</function>
```

## Numbers and dates

<!-- component: functions/NumberFormat -->
### NumberFormat

**Purpose.** Formats a number as text by a pattern.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/pattern` | Java decimal pattern | no | | for example `#,##0.00`; without it the number is returned unchanged. A value half way between two is rounded to the even one: with `0.00`, `0.125` becomes `0.12` |
| `parameters/decimalSeparator`, `groupingSeparator` | character | no | the server's locale | the characters between the integer and the decimal part, and between groups of thousands |
| `parameters/moveSign` | `left`, `right` | no | | where the minus sign goes; `left` also accepts input with a trailing minus |
| `parameters/exponentialFormat` | `E0`, `E+0` | no | | how an exponent is written |
| `parameters/default` | text | no | | returned when the input is not a number; without it the input is returned unchanged. An empty input stays empty |

**Example**

```xml
<function name="AmountText" type="NumberFormat">
  <inputs>
    <input nameref="Amount" />
  </inputs>
  <parameters>
    <pattern>#,##0.00</pattern>
    <decimalSeparator>,</decimalSeparator>
    <groupingSeparator>.</groupingSeparator>
  </parameters>
</function>
```

<!-- component: functions/DateFormat -->
### DateFormat

**Purpose.** Converts a date from one text format to another, or formats a date value: for example
`2026-03-05` to `2026-Q1` or to `Mar 2026`. Typical use: build the element names of a time dimension from a
date column.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/sourceformat` | date pattern | no | | how the input is to be read, when it is text |
| `parameters/targetformat` | date pattern | no | | how the result is written |
| `parameters/language` | ISO language code | no | the server's | language of month and day names |
| `parameters/firstDayOfWeek` | `Standard`, `sunday` … `saturday` | no | `Standard` | for week numbers |
| `parameters/minimalDaysInWeek` | number | no | | days a week needs to count as the first week of the year |
| `parameters/completeWeek` | boolean | no | | number the weeks continuously across the turn of the year: days in late December that belong to week 1 or 2 of the next year get week 53 or 54, and days in early January that belong to the last week of the previous year get week 0 |
| `parameters/ignoreErrors` | boolean | no | `false` | return an empty value instead of failing on an unreadable date |

A text that holds only a year, or a year and a month (`yyyy`, `yyyy-MM`), stands for its first day. A day after the month's end
(30 February) is taken as the month's last day. A pattern that isn't valid is refused when the run starts.

The patterns are Java date patterns (`yyyy-MM-dd`, `dd.MM.yyyy HH:mm`), with the additional symbols `Q` for
the quarter, `q` for the half-year and `v` for the week counted within the calendar year; see the `Calendar`
extract for the symbols.

**Example**

```xml
<function name="Month" type="DateFormat">
  <inputs>
    <input nameref="OrderDate" />
  </inputs>
  <parameters>
    <sourceformat>yyyy-MM-dd</sourceformat>
    <targetformat>yyyy-MM</targetformat>
  </parameters>
</function>
```

<!-- component: functions/DateDuration -->
### DateDuration

**Purpose.** The time between two dates, as a whole number of a unit. Two inputs: start and end.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/sourceformat` | date pattern | no | | how text inputs are read |
| `parameters/unit` | `seconds`, `minutes`, `hours`, `days`, `weeks`, `months`, `years` | no | `seconds` | |

**Example**

```xml
<function name="DeliveryDays" type="DateDuration">
  <inputs>
    <input nameref="OrderDate" />
    <input nameref="ShipDate" />
  </inputs>
  <parameters>
    <sourceformat>yyyy-MM-dd</sourceformat>
    <unit>days</unit>
  </parameters>
</function>
```

<!-- component: functions/Aggregation -->
### Aggregation

**Purpose.** Computes one number from the inputs of the same row: their sum, minimum, maximum, average or
count. It works across columns, not across rows; for totals over rows use the `TableAggregation` transform.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `inputs/input` | | at least one | the numbers; text such as `1234.56`, `1234,56` or `1.234,56` is accepted, `1,234.56` is not a number ([Numbers in texts](README.md#numbers-in-texts)) |
| `parameters/aggregate` | `sum`, `min`, `max`, `avg`, `count` | yes | the aggregation |

An empty input adds nothing to a `sum`; the sum of empty inputs only is `0`. For `min`, `max` and `avg`, an empty input leaves the result empty,
with a warning: give such inputs a value before, for example with a `Map` or `Groovy` function. An input that is not a number does so for `sum` too.
`count` counts the inputs, empty ones included.

**Example**

```xml
<function name="TotalPay" type="Aggregation">
  <inputs>
    <input nameref="BaseSalary" />
    <input nameref="OvertimePay" />
  </inputs>
  <parameters>
    <aggregate>sum</aggregate>
  </parameters>
</function>
```

<!-- component: functions/Random -->
### Random

**Purpose.** A random number per row, for test data. No inputs.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/minimum`, `maximum` | number | no | `0`, the largest integer | the range; the minimum must be smaller than the maximum |
| `parameters/type` | `int`, `double`, and others | no | `Integer` | the result's type; only integer and double are supported |

**Example**

```xml
<function name="TestValue" type="Random">
  <parameters>
    <minimum>1</minimum>
    <maximum>100</maximum>
    <type>int</type>
  </parameters>
</function>
```

## Translating values

<!-- component: functions/Lookup -->
### Lookup

**Purpose.** Translates a value by looking it up in another source: for each row, the input's value is
searched in the lookup source's key column and the value of another column of that source is returned. Use it
to add a text, a group or an attribute from a reference table, where a join would be more than is needed.

**Options**

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `inputs/input` | column or constant | yes | | the value(s) to look up; as many inputs as key columns in `from` |
| `parameters/source` | source name | yes | | the source that is searched |
| `parameters/from` | column name(s) | yes | | key column of the lookup source; several, separated by commas, form a combined key |
| `parameters/to` | column name | yes | | the column whose value is returned |
| `parameters/default` | text | no | empty | returned when the key is not found; not for a key whose value is empty |
| `parameters/treeformat` | `fh`, `fhw`, `pcwa`, `pcwat`, `ea` | no | `ea` | layout in which a tree source is read ([`common.md` §4](common.md#4-tree-formats-format-treeformat)) |

**Output.** The found value, with the type of the `to` column unless a default is set.

**Example**

```xml
<function name="ProductText" type="Lookup">
  <inputs>
    <input nameref="ProductID" />
  </inputs>
  <parameters>
    <source>Products</source>
    <from>ProductID</from>
    <to>ProductName</to>
  </parameters>
</function>
```

**Notes**

- The lookup source is read completely into memory at the first row.
- If a key occurs several times in the lookup source, the last occurrence wins.
- With a combined key, the inputs' values are joined with a comma before the search; values that contain a
  comma can therefore match wrongly.
- A combined key: one input per key column, in the order of `from`:

  ```xml
  <function name="CategoryCode" type="Lookup">
    <inputs>
      <input nameref="Mandant" />
      <input nameref="Kategorie" />
    </inputs>
    <parameters>
      <source>Categories</source>
      <from>Mandant,Kategorie</from>
      <to>Code</to>
    </parameters>
  </function>
  ```

- On a tree source (a dimension extract or a tree transform), `treeformat` decides the columns: with `pcwa`, `:child`
  as `from` and `:parent` as `to` find an element's parent.

<!-- component: functions/Map -->
### Map

**Purpose.** Translates a value by a list written into the function, for example `1=Open, 2=Closed`. Use it
for short fixed lists; for a list that lives in data, use `Lookup`.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/map` | text | yes | | the pairs `from=to`, separated by the delimiter |
| `parameters/delimiter` | text | yes | `,` | separates the pairs |
| `parameters/default` | text | no | the input | returned when the value is not in the list |

**Example**

```xml
<function name="StatusText" type="Map">
  <inputs>
    <input nameref="Status" />
  </inputs>
  <parameters>
    <map>1=Open,2=Closed,3=Cancelled</map>
    <delimiter>,</delimiter>
    <default>Unknown</default>
  </parameters>
</function>
```

<!-- component: functions/OlapData -->
### OlapData

**Purpose.** Reads the value of one cube cell per row: the inputs name one element for each dimension of the
cube, in the cube's dimension order. Use it to enrich rows with single values from a cube; to read many cells,
use the `Cube` extract.

| Option | Type | Required | Meaning |
|---|---|---|---|
| `inputs/input` | | one per dimension | the elements |
| `parameters/connection` | connection name | yes | an `Olap` connection |
| `parameters/cube` | text | yes | the cube |

**Example**

```xml
<function name="BudgetAmount" type="OlapData">
  <inputs>
    <input nameref="Year" />
    <input nameref="Region" />
    <input constant="Budget" />
    <input constant="Sales" />
  </inputs>
  <parameters>
    <connection>olap</connection>
    <cube>Sales</cube>
  </parameters>
</function>
```

## Across rows

These functions remember earlier rows, so the order of the source's rows matters and the rows are processed
one after the other.

<!-- component: functions/RowNumber -->
### RowNumber

**Purpose.** Numbers the rows. With inputs, the numbering starts again whenever the inputs' values change, so
it numbers the rows within each group of a sorted source.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `inputs/input` | | no | | the columns that form a group |
| `parameters/start` | number | no | `1` | the first number |

**Example**

```xml
<function name="LineNo" type="RowNumber">
  <inputs>
    <input nameref="OrderID" />
  </inputs>
  <parameters>
    <start>1</start>
  </parameters>
</function>
```

<!-- component: functions/Previous -->
### Previous

**Purpose.** Returns the input's value of an earlier row, for example to compute a difference to the row
before.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/offset` | number | no | `1` | how many rows back |
| `parameters/default` | text | no | empty | for the first rows, which have no earlier row |

**Example**

```xml
<function name="PreviousStock" type="Previous">
  <inputs>
    <input nameref="Stock" />
  </inputs>
  <parameters>
    <offset>1</offset>
    <default>0</default>
  </parameters>
</function>
```

<!-- component: functions/LastNonEmpty -->
### LastNonEmpty

**Purpose.** Fills gaps: when the input is empty, the last non-empty value of the rows before is returned.
Typical for sources where a value is given only on the first row of a group.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/emptyValue` | text | no | | the value that counts as empty, if it is not really empty (for example `-`) |
| `parameters/default` | text | no | empty | returned as long as there has been no value |

**Example**

```xml
<function name="CustomerFilled" type="LastNonEmpty">
  <inputs>
    <input nameref="Customer" />
  </inputs>
  <parameters>
    <emptyValue>-</emptyValue>
  </parameters>
</function>
```

## Scripts

<!-- component: functions/Groovy -->
### Groovy

The default function type.

**Purpose.** Computes the column with a Groovy script. Use it for everything the other functions cannot do:
conditions, calculations, string handling. The inputs are available in the script as variables with the
column's name (or its `@alias`) and as `_input1`, `_input2` and so on; the script's result is the column's
value.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `inputs/input/@nameref`, `@constant` | | no | | the values the script uses |
| `inputs/input/@type` | `String`, `Double`, `Integer`, `Long`, `Float`, `Boolean`, `Date`, `Timestamp`, `Object`, and others | no | | the type the value is converted to before the script sees it |
| `inputs/input/@alias` | text | no | the column's name | the variable's name in the script |
| `parameters/script` | Groovy | yes | | the script |
| `parameters/type` | as `@type` | no | | the type of the result |
| `parameters/buffered` | boolean | no | `true` | remember the result for each combination of input values and reuse it; with `false` the script runs for every row. Switch it off when the result depends on more than the inputs, for example on the row number |

**Example**

```xml
<function name="Margin" type="Groovy">
  <inputs>
    <input nameref="Revenue" type="Double" />
    <input nameref="Cost" type="Double" />
  </inputs>
  <parameters>
    <script>Revenue == 0 ? 0 : (Revenue - Cost) / Revenue</script>
    <type>Double</type>
  </parameters>
</function>
```

**Notes**

- The script APIs ([`jobs.md`](jobs.md)) are available in the script.
- An empty value converted to a number type is `0`.
- Scripts run with restrictions on what they may call, and a stop request interrupts a running script.
- `parameters/forceEval` is hidden in the designer and not meant for projects; it is set for the whole
  installation.

<!-- component: functions/Java -->
### Java

**Purpose.** Calls a method of a Java class that is available on the server and returns its result.

| Option | Type | Required | Default | Meaning |
|---|---|---|---|---|
| `parameters/class` | class name | yes | | the class, with its package |
| `parameters/method` | method name | yes | | the method called; its result is the column's value |
| `inputs/input/@type` | Java type | no | `String` | the argument's type |
| `inputs/input/@target` | `method`, `class` | no | `method` | whether the input is an argument of the method or of the class's constructor |

**Example**

```xml
<function name="Encoded" type="Java">
  <inputs>
    <input nameref="Name" type="String" />
  </inputs>
  <parameters>
    <class>java.net.URLEncoder</class>
    <method>encode</method>
  </parameters>
</function>
```

**Notes**

- The method is looked up by the inputs' types in order (`double`, `int`, `String`, and others), for example
  `java.lang.Math` `max` with two `double` inputs. A static method is called on the class; otherwise an object
  is created first, with the inputs whose `target` is `class` as the constructor's arguments.

## Other

<!-- component: functions/Selector -->
### Selector

**Purpose.** Returns one of its inputs unchanged, chosen by position or name.

| Option | Type | Meaning |
|---|---|---|
| `parameters/id` | number | the input's position, counted from 1 |
| `parameters/name` | text | the input's name; wins over `id`. One of the two is needed, and there has to be such an input |

**Example**

```xml
<function name="FirstFilled" type="Selector">
  <inputs>
    <input nameref="Email" />
    <input nameref="Phone" />
  </inputs>
  <parameters>
    <id>1</id>
  </parameters>
</function>
```

<!-- component: functions/Hash -->
### Hash

**Purpose.** An MD5 hash (hexadecimal, upper case) over all inputs, for example as a compact key for
comparing rows. No options beyond the inputs. The hash is taken over the values in input order, each followed
by `|` (`Anna|N|`), so values that contain `|` themselves can give the same hash for different rows.

**Example**

```xml
<function name="RowKey" type="Hash">
  <inputs>
    <input nameref="CustomerID" />
    <input nameref="OrderDate" />
    <input nameref="Amount" />
  </inputs>
</function>
```

