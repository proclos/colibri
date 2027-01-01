# ETL components: shared concepts and options

What applies to many components is described here once. The component sections refer to it.

## 1. A project

An ETL project is one XML document with these parts:

| Part | Contains | Reference |
|---|---|---|
| `connections` | where data comes from or goes to: databases, files, OLAP servers | [`connections.md`](connections.md) |
| `extracts` | read data through a connection | [`extracts.md`](extracts.md) |
| `transforms` | reshape the output of extracts or other transforms | [`transforms.md`](transforms.md) |
| `functions` | compute one column from others; they live inside a transform | [`functions.md`](functions.md) |
| `loads` | write a source's data to a connection | [`loads.md`](loads.md) |
| `jobs` | run loads and other jobs | [`jobs.md`](jobs.md) |
| `variables` | named values of the project, usable in component options | |

**Variables** are written as `${name}` in option values and are replaced when the project runs. A job can
give them other values than their defaults; loops set them per run.

**Built-in variables.** `currentYear`, `currentMonth` (two digits) and `currentDay` (two digits) hold today's date,
for every run and when a component is checked, without being declared in the project. A value the caller passes, or a
non-empty default the project gives them, takes precedence.

Extracts and transforms are both called **sources**: a load or a transform refers to its input by the source's
name and does not care which of the two it is. A source produces either rows (a table) or a tree (a
hierarchy, for dimensions).

**The project's documentation** is generated on request: in the project editor, the button **Docs** next to **Editor-View**
opens it in a new tab, and the page offers it as PDF. It shows the project's description, how each job starts (service, schedule,
or when started) and which external jobs of other projects run it, the variables (hidden ones without their value), every active component with its description, the
flow graph (its boxes link to the components), and for each external job the project and job it runs, with their
descriptions and that job's flow graph. Inactive components are left out. The descriptions are the `comment` of the
project, its components and variables, so they are what a reader of the documentation learns about the project.

## 2. On every component

| Option | Meaning |
|---|---|
| `@name` | the component's name, unique within its part of the project; other components refer to it |
| `@type` | the component type, as listed in this reference |
| `comment` | free text; shown in the project's documentation (§1) |
| `@modified`, `@modifiedBy` | written by the designer |

In text options, `#space` stands for a space character, since leading and trailing spaces of a value are cut
off.

## 3. References

| Option | Meaning |
|---|---|
| `connection/@nameref` | the connection a source or load works on |
| `source/@nameref` (one), `sources/source/@nameref` (several) | the source a load, transform or function reads |
| `source/@format`, `loop/@format` | how a tree source is read as rows (§4) |
| `input/@nameref` | a column of the source (or a function's result) |
| `input/@constant` | a fixed value instead of a column |
| `password/@encrypted`, `clientSecret/@encrypted` | whether the stored secret is encrypted. Saving encrypts every password and client secret, however the XML was entered (designer, XML view, REST API, import), and sets this to `true`; only a variable (`${DB_PASSWORD}`) stays as it is. The designer never shows a stored secret: enter a new value to replace it, or clear it |

This reference describes the current form of each component. Projects
written in older forms (for example lists without their wrapper element, `<execution/>` directly below the
job) are converted when they are read.

## 4. Tree formats (`@format`, `treeformat`)

A tree source can be read as rows in one of these layouts. An option of this kind chooses the layout.

| Value | Layout |
|---|---|
| `fh` | full hierarchy: one column per level |
| `fhw` | full hierarchy with weights |
| `fhwa` | full hierarchy with weights and attributes on the level nodes |
| `pc` | parent, child |
| `pcw` | parent, child, weight |
| `pcwa` | parent, child, weight, attributes |
| `pcwat` | parent, child, weight, attributes, element type |
| `ncw` | node/consolidation format: a row is marked `N` for a base element or `C` for a consolidated one, with weights |
| `ncwa` | the same with attributes |
| `ea` | element with its attributes, one row per element |
| `lew` | level, element, weight |
| `lewta` | level, element, weight, type, attributes |

Which values a component accepts differs; each section lists them. Without a format, a tree source is read
in its own format: `fh` for most, `ncwa` for `TreeNC`, `pcwa` for `TreePC`, `lewta` for `TreeLE`.

## 5. `alias_map`

Names the columns of a source by position: `<alias name="customer">1</alias>` calls the first column
`customer`.

| Option | Meaning |
|---|---|
| `alias` (text) | the column's position, starting at 1 |
| `alias/@name` | the name the column gets |
| `alias/@default` | value used when the column's value is empty or missing |

`alias/@origin` is outdated and will be removed; do not use it.

## 6. `cache`

Whether a source keeps its result for the duration of an execution, so that it is read once and shared by
everything that uses it.

| Option | Meaning |
|---|---|
| `cache` | `none`, `disk` or `memory`, see below |

| Value | Meaning |
|---|---|
| `none` (default) | not kept: the source is read again by every consumer |
| `disk` | the result is kept in colibri's internal working database |
| `memory` | the result is kept in memory; **will be removed**, use `disk` |

A cache is only used when it holds the whole result: if the source fails or the run is stopped before its last row, the cache is dropped, and a
step that still runs (see [`failStatus`](jobs.md#failstatus)) reads the source again.

The exact rules for when a cached result is reused are still to be described.

## 7. Row filter (`filter`)

Keeps or drops rows by conditions on columns.

| Option | Values | Meaning |
|---|---|---|
| `filter/@type` | `and` (default), `or` | how the inputs' conditions combine |
| `filter/input/@nameref` | | the column tested |
| `condition/@type` | `accept` (default), `deny` | keep or drop matching rows |
| `condition/@operator` | see below | the comparison |
| `condition/@value` | | the value compared with |
| `condition/@ignoreCase` | `true` (default), `false` | compare without regard to upper and lower case |

| Operator | `@value` | Matches when |
|---|---|---|
| `equal` | a text | the column's value is this text |
| `contains` | a text | the column's value contains this text |
| `like` (default) | a regular expression | the column's value matches it |
| `inRange` | a numeric range | the column's value lies in it. `[10,20]` includes both ends, `(10,20)` excludes them, and they can be mixed: `[10,20)`. An end can be left out: `[100,]` is everything from 100, `[,100]` everything up to 100, negative values included |
| `isEmpty` | none | the column has no value |

A condition on a column that the source doesn't have fails the run.

## 8. Load modes (`mode`)

| Value | Meaning |
|---|---|
| `create` | the target structure is removed and built again from the source |
| `update` | the target is brought in line with the source: afterwards only the source's data is present |
| `add` | the source's data is added to what exists; numeric values are summed; anything else in the target stays |
| `insert` | the source's data is written into what exists; existing values are replaced |
| `delete` | what the source delivers is removed from the target |

Not every load supports every mode; each section lists what it does with them.

## 9. Installation settings of a type

Some values are set once for the installation by its administrator, for example how many rows a load writes
per batch. They apply to every component of a type and **cannot be set in a project**. Where an option's
default is such a value, its table says "installation setting" and gives the usual value.

## 10. Marks used in this reference

| Mark | Meaning |
|---|---|
| **outdated** | still accepted, without effect or about to be removed; do not use it in new projects |
| **default** | the type a component of the group has when it names none |
| **untested** | the component has not been run with this version of colibri; its section says what is missing. Test it before relying on it |
| **deprecated** | replaced by another component and about to be removed |
| **experimental** | not finished; its behaviour can change |
| **inactive** | not offered for new components; existing ones keep working. Your administrator can switch it on |
