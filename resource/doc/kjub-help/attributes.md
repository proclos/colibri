# Attributes

An element has a name, and often further **attributes**: a city, a start date, a code. Normally a View
labels an element with its name. A **composite attribute** builds another label from several attributes, as
one combined text or as separate columns.

## The composite attribute panel {#attributes}

The panel opens when you create or open an attribute in the Manage area of the
[dimension editor](view.md#view-dimension-editor), or in the area Attributes of a
[dimension](project.md#project-dimension) in the project editor. Wherever you create it, a composite
attribute belongs to the dimension: it is available in every View of the project that uses the dimension.
(This differs from dynamic elements, which can belong to one View.)

**Title bar**

| Icon | What it does |
|---|---|
| Copy | creates a copy under a new name |
| Save | saves the attribute and closes the panel |
| Close | closes the panel without saving |

**Name, Tag, Description**: the name is required. A name is proposed from the pieces you choose; you can
overwrite it. The **tag** is one word from the global tag list, see [Tags](admin.md#tags). To change it,
remove the tag with its ×; the field to choose a tag then appears again.

**Define**: the pieces the label is made of, in their order. **create** adds a piece; drag a piece to move
it; the bin deletes it.

| Column | Meaning |
|---|---|
| **Attribute** | the attribute this piece shows; "Element" is the element's own name |
| **Display** | the column header of this piece when MultiColumn is on |
| **Date Input Format** | for an attribute that holds a date: the format in which it is stored, for example `yyyy-MM-dd` or `yyyyMMdd` |
| **Date Output Format** | the format in which the date is shown, for example `dd.MM.yyyy` |

The date formats are written with pattern letters: `yyyy` the year, `MM` the month, `dd` the day, `HH`,
`mm`, `ss` hours, minutes and seconds; other characters such as `.` or `-` stand for themselves. The fields
suggest common formats while you type. A format with a letter that is not a pattern letter (for example `p`)
is named in an error message, and the attribute is not saved until it is corrected.

**MultiColumn** decides what happens with the pieces:

- **On** (the normal case): every piece becomes a column of its own in the View. Give each piece a Display
  name; otherwise all columns carry the dimension's name and cannot be told apart.
- **Off**: all pieces are joined into one label, separated by the **Delimiter** (up to five characters, for
  example ", " or " | "). The delimiter is the only text between the pieces; a piece that is empty for an
  element is left out together with its delimiter.

**Preview**: the dimension's elements with the label as it will look.

**Example**: a point of sale has the attributes Name and City. With MultiColumn on you get two columns, Name
and City. With MultiColumn off and the delimiter ", " you get one label "Name, City", useful when several
outlets share a name.

To use the attribute, choose it in the Selection column of the View's
[Dimensions](view.md#view-dimensions) table for a dimension in ROW or COLUMN.

Build a composite attribute only where the plain name is not enough.

An AI assistant connected to KJUB can read composite attributes and create or change them for you; see
[AI assistants](ai-assistants.md).
