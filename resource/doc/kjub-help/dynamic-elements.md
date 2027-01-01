# Dynamic elements

A dynamic element is an element that is **calculated instead of stored**: "the last 12 months", "all
fee types whose name contains Ref", "these five organizers together", "everything else". It appears in a
dimension like any other element, can be placed in rows and columns or used as a filter, and is worked out
again every time a View is opened. Nothing is written to the cube.

## The dynamic element panel {#dynamic-elements}

The panel opens when you create or open a dynamic element. Where you open it from decides who sees the
element:

| Opened from | The element is available |
|---|---|
| a View, in the Manage area of the [dimension editor](view.md#view-dimension-editor) | in that View only |
| the project editor, in the area Dynamics of a [dimension](project.md#project-dimension) | in every View of the project that uses the dimension |

Create an element in a View first. Create it in the project when several Views need the same one.

**Title bar**

| Icon | What it does |
|---|---|
| Copy | creates a copy under a new name; shown once the element has been saved |
| Save | saves the element and closes the panel; when something is missing, such as the name, a message says so and the panel stays open |
| Close | closes the panel without saving |

**Name, Tag, Description**: the name identifies the element and is required. The tag is one word from the
global tag list, see [Tags](admin.md#tags). To change it, remove the tag with its ×; the field to choose a tag
then appears again.

**Define**

| Field | Meaning |
|---|---|
| **Type** | what kind of element this is, see [the types](#types) below. The lower part of the panel changes with the type. |
| **Operation** | how the values of the collected elements become one value: SUM (the normal case), AVG (average), STD (standard deviation), MIN, MAX, LEAVES (sum over the lowest-level elements only), SCRIPT (a formula; only for Element Selection). |
| **Full Compute** | YES: consolidated elements inside the dynamic element are also calculated again with the chosen operation. NO: their stored values are used. |
| **Expansion** | FLEXIBLE: the reader can open and close the element. FORCED: it is always open. RESTRICTED: it cannot be opened. |
| **Visible** | YES: the element itself is shown, with its children below it. NO: only its children are shown, as a plain list. |
| **Sort by**, **Sort mode** | the order of the children: by which property, ascending or descending. |
| **Open levels** | how many levels are already open when the View is opened. |

**Script**, only with the operation SCRIPT: it takes the place of the description field at the top. A formula that
calculates the element's value from the elements you select below; scripts are short and say what they do, anything
further goes into them as a comment (`// ...`). Each selected element is a variable with the element's name (a space in the name becomes `_`) and holds that
element's value; the formula returns the result, for example `return Verkauft / (Gesamt - Blockiert) * 100` for a
percentage. A formula with a mistake, for example
a name that is not among the selected elements, is not applied, and a message says what is wrong.

| A formula may hold | |
|---|---|
| elements | `Total_Pay`, or the name as it is in square brackets: `[Total Pay]`, `[Margin %]` (needed when a name has other characters than letters, digits and spaces) |
| numbers | `100`, `1.5` (with a point) |
| calculations | `+` `-` `*` `/`, `%` (remainder), `**` (power), brackets `( )` |
| conditions | `condition ? value : other value`; a condition is a comparison (`==` `!=` `<` `<=` `>` `>=`) or a value, which counts as yes when it is not 0; combined with `&&` (and), `\|\|` (or), `!` (not) |
| functions | `abs(x)`, `min(a, b)`, `max(a, b)`, `round(x)`, `round(x, 2)` |

This is the way to an **average** or a **ratio**, which the cube can't store because it adds values up. Select the amount
and the count it is divided by, for example Total Pay and Employees, and write
`return Employees ? Total_Pay / Employees : 0`: the part after `?` divides, the `0` stands where there are no employees.
Each cell is calculated from its own totals, so a department shows its pay divided by its employees. Put a sentence on
what the element means into its **Description**: an [AI assistant](ai-assistants.md) reading the cube sees the
description and the formula of every dynamic element created in the project (not of those of a single View).

A script always works on values that are already summed. Where another dimension of the View shows a dynamic element that
adds or subtracts (a difference such as Actual − Budget, or this year − last year), the script gets the summed values of
that element and calculates once from them: a profit per unit under "Actual − Budget" is the extra profit divided by the
extra units, not the profit per unit of Actual minus that of Budget. A script cannot work per part of such an element.

**Preview**, at the bottom: the elements the dynamic element resolves to right now, with their number. Check
it before saving. An empty preview means the definition matches nothing.

## The types {#types}

### Filter Compilation {#type-filter}

Collects all elements that match one or more rules. Use it when the elements can be described ("name
contains …") and you do not want to pick them by hand, also because new elements that match later are
included automatically.

**create** adds a rule, **new block** starts a new block of rules (see [Blocks](#filter-blocks) below). Each
rule has:

| Column | Meaning |
|---|---|
| **Value** | the text or pattern to look for |
| **Operator** | how the value is compared: equal, contains, like (with wildcards), in a range, in a range of levels, is empty. The icon next to it switches between ignoring and matching upper and lower case. |
| **Attribute** | what is compared: "Element" for the element's own name, or one of the dimension's attributes |
| **Mode** | which part of the hierarchy is searched: from the top down to the leaves, only leaves, only consolidated elements, only top elements, and combinations of these |
| **Logic** | accept: the elements the rule finds are added. deny: they are removed. keep only: only they are kept, all others are removed. See the examples below. |
| Eye | switches a rule off without deleting it |
| Bin | deletes the rule |

Rules are applied from top to bottom; drag a rule to move it. The first rule sets the starting point:

- If the first rule is **accept**, you start with nothing.
- If the first rule is **deny** or **keep only**, you start with all elements.

Every rule then changes what you have so far: accept adds the elements it finds, deny takes its elements
away, keep only throws away everything except the elements it finds. It makes no difference whether a rule
looks at the element's name or at an attribute.

**Example.** A dimension of venues with the attributes Typ and Stadt:

| Venue | Typ | Stadt |
|---|---|---|
| Staatsoper | Oper | Wien |
| Volksoper | Oper | Wien |
| Burgtheater | Theater | Wien |
| Oper Graz | Oper | Graz |
| Schauspielhaus | Theater | Graz |

| Rules, from top to bottom | Result |
|---|---|
| accept Typ = Oper | Staatsoper, Volksoper, Oper Graz |
| accept Typ = Oper, deny Stadt = Graz | Staatsoper, Volksoper |
| deny Stadt = Graz, accept Typ = Oper | Staatsoper, Volksoper, Burgtheater, Oper Graz |
| accept Typ = Oper, accept Stadt = Graz | Staatsoper, Volksoper, Oper Graz, Schauspielhaus |
| accept Typ = Oper, keep only Stadt = Graz | Oper Graz |

Which one do you need?

- **One property or another** (operas or anything in Graz): several accept rules.
- **Two properties at once** (operas in Graz): accept the first, then keep only the second.
- **Everything of a kind, without a few** (operas, but not in Graz): accept, then deny.
- **Everything except something** (all venues outside Graz): a single deny rule.

The order matters: the second and third line of the table have the same two rules. In the third, the
operas are added after Graz was taken away, so the opera in Graz is back. **Search** shows what the selected
rule finds, **Preview** what all rules together give: check the preview after changing the order.

#### Blocks {#filter-blocks}

Usually one list of rules is enough. Use blocks when you need two selections that each have their own deny or
keep only rules, for example "the operas outside Graz, and also the theatres outside Wien". In one list this
cannot be said: a deny or keep only rule acts on everything the rules above it have collected.

**new block** adds a second list of rules below the first, marked **or**. Every block is worked through on its
own, from its own starting point, and the dynamic element takes what **any** block selects.

| Blocks | Result |
|---|---|
| Block 1: accept Typ = Oper, deny Stadt = Graz<br>or Block 2: accept Typ = Theater, deny Stadt = Wien | Staatsoper, Volksoper, Schauspielhaus |
| the same four rules in one block | Schauspielhaus only: the last deny also removes the operas in Wien |

- The **+** next to a block's name adds a rule to that block; **create** adds one to the last block.
- A rule dragged into another block belongs to that block.
- A block disappears when its last rule is deleted.
- While there is only one block, no block names are shown.

A Filter Compilation cannot rank elements by a number, for example "the ten organizers with the highest
revenue". For a hand-picked headline group, use Element Selection together with 'All the Rest'.

### Element Selection {#type-selection}

A hand-picked list of elements, combined into one. **Available** on the left shows the dimension's elements,
**Selected** on the right the ones you picked; move elements between the two. Each selected element has a
weight, normally 1, with which its value enters the result.

Only this type offers the operation SCRIPT, for a formula over the selected elements instead of a simple
sum or average.

### Composition {#type-composition}

Works like Element Selection: you pick elements, each with a weight. Use it to combine elements from
different branches of the dimension into one group. A [Ranking](#type-ranking) cannot be part of it: its members are worked out
each time a View is calculated.

### 'All the Rest' {#type-rest}

Everything of the dimension that the View does not already show through an Element Selection or a
Composition. It needs nothing but a name. Pair it with an Element Selection to get "the important ones, and
everything else as one row". For a [Ranking](#type-ranking), use the Ranking's own **Rest** instead: 'All the
Rest' cannot take a Ranking.

### Timespan {#type-timespan}

A period on a date dimension, with **From** and **To** set separately. Each side has one of four modes:

| Mode | You choose | The boundary |
|---|---|---|
| **Days** | a day in the calendar | is fixed |
| **Months** | a month | is fixed |
| **Years** | a year | is fixed |
| **Dynamic** | a number and a unit (days, weeks, months, years) counted from today | moves: it is calculated again every time the View is opened |

A fixed boundary never changes. A dynamic one keeps a View current: "the last 12 months" stays the last 12
months. The two sides can use different modes, for example a fixed start and "today" as the end.

A new Timespan is named after its settings, for example "D[last 7 Days - today]" or "D[current Year - today]
(today -1 Day)", and the name follows the settings until you give it a name of your own; a name you gave stays when
you change the settings.

The **name** of a Timespan can show the dates it stands for today: `{start}` and `{end}` in the name are
replaced by its first and last day wherever the name is shown (filters, table headings, key-figure cards),
for example "Current year until {end}". The dates are written as 31.12.2026; a pattern after a colon changes
that, for example `{end:dd.MM.}` for 31.12. The name itself, as you typed it, is what you see in the
dimension editor.

In Dynamic mode, **Exact Day** counts literally: -3 months is today's day three months ago. **Full Period**
moves the boundary to the start (From) or end (To) of that period: -3 months is the first day of the month
three months ago. Full periods are the periods of the time dimension: a full week runs from Monday to
Sunday, unless the time dimension starts its weeks on another day; a full year is the dimension's year, so in a
dimension with a fiscal year (for example April to March) it runs from the fiscal year's first to its last day, and
so does a fixed year chosen in **Year** mode. Full days are complete days: From 7 days back with Full
Period and To today is the 7 days up to yesterday, as today is not over yet (without Full Period: 8 days, today
included).

**Advanced** holds two rarely needed settings:

- **Shift 'Today'** moves the day that counts as today.
- **Projection** makes calendar levels available that the dimension does not have itself, by deriving them
  from the levels it has. Its main use is weeks, for a calendar that only knows days, months and years.
  It is offered only where the dimension has days.

If a Timespan's stored settings cannot be read in full (for example after an import from an older version), the
part that cannot be read counts as today. Opening the Timespan shows a warning that names that part; set it again
and save.

For a quick period on one View without a named element, use the
[time selection](view.md#time-selection) in the View's Dimensions table instead.

### Time Comparison {#type-timecompare}

Compares periods of a date dimension in one element, or extends a running period into a forecast. Its
settings are under **Comparison & Prognosis**:

| Field | Meaning |
|---|---|
| **Mode** | what is compared: two dates (DATE2DATE), today with a date (TODAY2DATE), a date with today (DATE2TODAY), or a forecast (PROGNOSIS). Comparisons with today end yesterday, the last day with complete data. |
| **Dimension** | the dimension whose elements carry the dates to compare by, for example the events |
| **Start Date** | (DATE2DATE, DATE2TODAY) the attribute of that dimension that holds each element's start date, with the format in which the dates are written |
| **End Date** | the attribute of that dimension that holds each element's end date, with its format |
| **% Start**, **% End** | (DATE2DATE) the part of the period between start and end that is taken into account |
| **Reference** | (all but DATE2DATE) which period serves as the reference when there are several: the earliest (MIN) or the latest (MAX) |
| **Fixed Today** | (forecast) a date to use as today: the forecast is computed as on that day, to reproduce an earlier state or to check how good it would have been |
| **Upper Bound**, **Lower Bound** | (forecast) the forecast is at most, or at least, this percentage of the largest, or smallest, final of the comparison elements; empty for no bound |

**Setting up a forecast.**

1. Create the Time Comparison element in the date dimension, with Mode PROGNOSIS. As Dimension choose the one whose
   elements have an end date, for example the events, and as End Date the attribute that holds it, with its format.
2. In the View, put that dimension into the rows or the columns and select the elements to compare: the one to
   forecast and at least two that have ended. In a filter it can only be one element, so there is no forecast.
3. Select the forecast element in the date dimension. Its name in the table shows the End Date attribute and the
   days left, for example `P*[To-42days]`.

**How the forecast works.** The element whose end date is the next to come (with Reference MIN; the last to come with
MAX; an end date of today still counts) gets the forecast. Every other selected element whose end date has already
passed is a comparison element: how much did it have at the same number of days before its end, and how much did it
end with? From that the forecast extends the total so far in one of two ways:

- **multiplicative**: the comparison elements grew by a factor from that point on, so this one will too (their median
  factor);
- **additive**: the comparison elements added an amount from that point on, so this one will too (their median amount).
  Steadier while little is sold yet.

Which way fits is checked on the comparison elements themselves: each one is forecast from the others and compared with
how it really ended. The way with the smaller error is used; with nothing sold yet only the additive way is possible.
Elements whose end date is still to come aren't used for comparison, as their final isn't known yet.

**Reading the table.** The forecast cell is gold. Its tooltip tells the method, the total so far, the range of the
single comparison elements' estimates, how many comparison elements there were, the mean error of the check and what
the other method would give. A wide range or a large error means the comparison elements differ a lot: take the
forecast as a rough guide. With fewer than two comparison elements there is no forecast: the cell is grey and shows
the total so far.

- Only the element that gets the forecast is coloured. In the same column the other elements show their plain totals:
  the comparison elements their final.
- If every selected element has ended, there is nothing to forecast and all cells show plain totals.
- Each cell is forecast by itself, from the same cell of the comparison elements. Forecasts therefore don't add up: the
  forecast of a total can differ from the sum of the forecasts below it.
- Measures that are dynamic elements get no forecast.

**How far to trust it.** Compare like with like: runs of the same show, in similar periods. Comparison elements that
sold differently, earlier or later, make the forecast worse, and with only two of them the check rests on one element
each. A revenue forecast carries over the comparison elements' amounts or growth, so a changed price level shows up as
an error that a forecast of the quantity doesn't have. To see how good a forecast would have been, set Fixed Today to
a past date and compare with the real final.

To use the forecasts as plan figures, [take them over into a planning cube](view.md#view-planning).

Older configurations may carry the parameters of a former calculation method (p-arima, d-arima,
q-arima); they are ignored.

This type is for specialists. Ask the person who set up the project before changing an existing one.

### Ranking {#type-ranking}

Ranks elements by a figure of the cube and keeps the ones you want: the **ABC analysis** of your customers,
the ten best-selling events, the producers that make up 80 % of the revenue, the venues with more than 1,000
tickets. The members are worked out from the data each time the View is calculated, so they follow the
filters of the View: select another year, and the A customers are those of that year.

**What is ranked**

| Field | Meaning |
|---|---|
| **Base** | the element whose elements are ranked, for example "Alle Kunden"; it may be a dynamic element. Empty: all lowest-level elements of the dimension. |
| **Ranked** | its leaves (the lowest-level elements below it) or its children, for example the regions below a country instead of their venues. |

**Ranked by**: the figure each element is ranked by. Name at least the measure, for example
dimension Kennzahl, element Umsatz. For any other dimension you can name an element too (Jahr 2025); a
dimension you don't name takes the element the View filters it by, or its total when it is on the rows or
columns.

**Method**

| Method | Result |
|---|---|
| **ABC classes** | one element per class, each with its members. **Thresholds** are cumulative shares in percent (default 80, 95), **Classes** their names, one more than thresholds (default A, B, C). |
| **Top N** | the first **Number** elements. |
| **Top share** | the elements that together make up **Share** percent of the total. |
| **Condition** | the elements whose figure meets the condition: one or two comparisons, for example `>1000` or `>=100 and <1000`. |

With the three methods other than ABC, **Order** turns the ranking round (the smallest first, a "bottom 10"),
and **Rest** names one more element for all the others, so that the total stays complete.

**How the classes are made.** The elements are sorted by their figure, largest first; equal figures by name.
Each element's share of the total starts where the elements before it end: an element belongs to the first
class whose threshold its share starts below. The element that crosses 80 % therefore still belongs to A, and
A is never empty. Elements without a figure (empty or 0) go to the last class and are never in a top. A
negative figure (a credit note) is ranked by its value but doesn't count towards the total, so no share goes
above 100 %.

**Using it.** Put the element on the rows, as a filter, or in a dashboard like any other dynamic element. On
the rows it shows its classes (or its members) with their totals; open a class to see its members, in ranking
order. The members you see after opening a class are always the current ones: when the data or a filter
changes, members come and go. As a filter, a class restricts the View to its members, for example "the A
customers" in a View of events.

- **Open levels** and **Expansion** work as for the other types; with Expansion FORCED and one open level, an
  ABC element always shows its classes. The operation is always SUM; **Full Compute** and the sorting are not
  offered, the members come in ranking order.
- The **Preview** shows the classes only: the members need the figures of a View.
- A Time Comparison in the same dimension cannot be combined with a Ranking.
- Each calculation of a View with a Ranking reads the figures of its elements once more. That is quick, but
  a Ranking over hundreds of thousands of elements makes the View noticeably slower.
