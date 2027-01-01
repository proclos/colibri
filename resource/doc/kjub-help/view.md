# View editor {#view}

The View editor opens when you open a View from the list. It shows the View's table in the centre and a
panel on the left with which you arrange the View. Further panels open over the table when you need them:
the View's settings, the element selection of a dimension, and the drillthrough.

| Panel | What it is for |
|---|---|
| [Left panel](#view-navigation) | favourite, settings, save, and the Dimensions table |
| [Dimensions](#view-dimensions) | which dimensions form rows and columns and which filter the View |
| [View table](#view-table) | the numbers: drilling, sorting, searching, export |
| [View settings](#view-settings) | name, number format, zero suppression, row sum, access, clone |
| [Dimension editor](#view-dimension-editor) | choosing the elements of one dimension; dynamic elements and attributes |
| [Drillthrough](#drillthrough) | the source records behind one number |
| [Planning](#view-planning) | writing plan figures into a cube |

With the role reporter you do not get the editor but the [View as a report](#view-report).

## Left panel {#view-navigation}

The panel on the left carries the buttons for the View at the top and the [Dimensions](#view-dimensions) table
below them. The View's name stands in the page header, after the project's.

**What you can do**

- **Star**: adds the View to your favourites or removes it. Favourites can be filtered in the View list.
- **Gear**: opens and closes the [View settings](#view-settings).
- **Save (manage)**: stores the View as it is now, with its arrangement of dimensions, the selected
  elements and its settings. Nothing is saved automatically: the save icon changes its colour while there
  are unsaved changes, and the browser then asks before you leave the View, reload it or close the tab.
  Without the manage role there is no save icon and no question: you can still rearrange the View for
  yourself, but the changes are gone when you leave it.
- **Return**, shown instead of Save when the View was opened from a dashboard: goes back to the dashboard.
  The View is then saved together with the dashboard. Going back does not ask; from then on the dashboard
  counts as changed.

## Dimensions {#view-dimensions}

The Dimensions table lists every dimension of the cube, grouped by its role in the View:

| Group | Meaning |
|---|---|
| **ROW** | The dimension's elements form the rows of the table. |
| **COLUMN** | The dimension's elements form the columns. |
| **FILTER** | The dimension does not appear in the table. The whole View is restricted to the one element selected here. |
| **UNUSED** | The dimension is not used. The View shows the total over all its elements. |

Some dimensions have several top-level elements, for example one per producer next to "Alle Producer". Such a
dimension starts under FILTER with its total selected, so a new View shows the total here too; the other
top-level elements can be picked in the Selection field. If a dimension has no element that totals all the
others, its first top-level element is selected.

**What you can do**

- **Move a dimension to another role**: drag its row into another group.
- **Change the order**: drag the row within its group. With two or more dimensions in ROW (or COLUMN) the
  first is the outer one and the next is nested inside each of its elements.
- **Select an element**: for a FILTER dimension, type into the Selection field and pick an element from the
  list. The View then shows the numbers of that element only.
- **Choose what labels a dimension**: for ROW and COLUMN dimensions the Selection column offers the
  dimension's attributes. The chosen attribute is shown instead of the element's name.
- **Open the dimension editor**: click a dimension's row to choose which of its elements the View shows,
  see [Dimension editor](#view-dimension-editor).

**Pitfalls**

- A messy dimension, one with thousands of elements or inconsistent names, is better placed second in ROW,
  below a clean one, than first: its elements then only appear when you open a row of the first.
- Two colleagues who see different numbers in the same View usually have different elements selected in a
  FILTER dimension.

### Time selection {#time-selection}

A date dimension shows a calendar icon instead of its ordinary icon. Clicking it opens a small time
selection below the row, with which you restrict the dimension to a period without creating anything:

- **-1 Day**: yesterday.
- **-7 Days, -30 Days**: the last 7 or 30 complete days, up to yesterday.
- **-1 FM**: the last full month, from its first to its last day. In October this is September.
- All four are calculated again every time the View is opened, so the View stays current.
- **Start** and **End** with **Apply**: a fixed period, exactly as entered, until someone changes it.

For a period that has a name, can be reused in other Views, or needs different rules for its start and end,
create a dynamic element of the type Timespan in the [dimension editor](#view-dimension-editor).

## View table {#view-table}

The table shows the numbers of the View. Rows and columns come from the ROW and COLUMN dimensions, see
[Dimensions](#view-dimensions).

**Reading the table**

- **Opening and closing elements**: a consolidated element carries a plus sign. Click it to show its
  children, click the minus sign to hide them again. An element that is open when you save the View stays
  open: the View then shows the children the data has when it is opened, also those added since. If you
  selected only some of the children in the [dimension editor](#view-dimensions), the View keeps exactly
  those. In the second and further ROW (or COLUMN) dimensions, an element opens and closes only where you
  click it, under that element of the dimensions in front. When you rearrange the dimensions, opened elements
  stay open; one that was open only in some places is open everywhere when a dimension is new in front of it.
- **Sorting**: click the sort arrows in a column header to sort the rows by that column. Clicking again
  reverses the order. Hold Ctrl and click the arrows of a further column to sort by several columns; small
  numbers then show which column counts first.
- **Search**: the search field above the table reduces the rows to those that contain the text. It looks
  at what the rows show, so at the attribute chosen for a dimension, not at a name that is not displayed. It
  only finds rows that are open in the table. Opening an element while searching keeps the search and shows all
  of its elements below, whatever the text; closing it hides them again.
- **Scrolling**: there are no pages. The table loads further rows as you scroll.
- **Large Views**: a View without its own maximal number of rows (see [View settings](#view-settings)) and
  without a sum row shows its first 10,000 rows; the tooltip of the Refresh icon says so. Sorting,
  searching, switching the sum row on and the Excel download calculate every row first, so they take a moment
  longer on such a View and work on all rows.
- **Column width**: drag the border of a column header.
- **Totals**: a row marked with Σ is the sum of the rows shown.

**The icons above the table**

| Icon | What it does |
|---|---|
| Help | opens this page |
| Refresh | reads the numbers again |
| Plus and minus, once per ROW dimension | opens or closes all elements of that dimension at once |
| Swap axes | exchanges rows and columns |
| Row sum | switches the sum row: none, at the top, at the bottom |
| Filter, only where the cube offers it | switches [drillthrough](#drillthrough) on and off |
| Download (the arrow) | downloads the View as an Excel file |

**Pitfalls**

- Opening an element with thousands of children gives thousands of rows. Close it again and use a filter or
  a dynamic element that groups them instead.
- An element that shows a code instead of a name has no name in the data. This is common for intermediate
  levels of a hierarchy and is not an error.
- The Excel file follows the View's export template if one is set in the [View settings](#view-settings);
  otherwise it is the plain table.
- **"Query stopped"** in place of the table: reading the numbers took longer than the time limit (usually two
  minutes) and was stopped, so that one View cannot keep the server busy for everyone. Narrow the selection:
  fewer elements, fewer opened levels, a shorter period. Clicking Refresh or reloading the page doesn't help;
  it only stops the earlier read of the same View and starts it again. The same message in a dashboard widget
  means the same. If an administrator cancelled the read, the message says so.

## View settings {#view-settings}

Opened with the gear icon of the [left panel](#view-navigation). **Check** applies the changes and closes
the panel, **Close** closes it without applying them. Applied changes still have to be saved with the save
icon of the left panel.

**General**

| Field | Meaning |
|---|---|
| **Name** | The View's name in lists. At least two characters; it must be unique. |
| **Tags** | Words from the global tag list, to find the View again and to group it with others; a word with a dashed grey frame is not in the tag list (a deleted tag or a former label). See [Tags](admin.md#tags). |
| **Description** | Free text, shown in the View list. |
| **Project, Connection, Database, Cube, Id** | Where the View belongs and what it reads. Fixed when the View is created; shown for information. |

**Presets**

| Field | Meaning |
|---|---|
| **Default Number-Format** | How numbers are shown where nothing more specific is set: decimals, grouping, currency, percent. |
| **Default Language** | The country convention for numbers: which characters separate decimals and thousands. It does not translate anything. |
| **Select your xlsx-template** | An Excel layout that the export fills. "no template" exports the plain table. The templates are the files of your groups; an administrator uploads them in the [group details](admin.md#admin-groups). |
| **Suppression of zero rows and/or columns** | Hides rows, columns or both that contain only zeros. Useful when a filter leaves many elements without data. |
| **Maximal number of rows to show** | Cuts the table off after this number of rows. In a sorted View these are the first rows of the sorting, so sorting downwards and a limit of 10 give a "top 10". 0 means no limit. |
| **Row sum position** | No sum row, or a sum row at the top or at the bottom. |

**Access**

The groups whose members may see the View. Only people who may manage the View's project can change the
list. This is separate from the access rules of the data itself: someone who may see the View can still see
fewer elements in it than you do.

**Clone (manage)**

The copy icon in the title bar creates a copy of the View under a new name. Use it as the starting point
for a variant instead of building the arrangement again. The icon appears once the View has been saved.

## Dimension editor {#view-dimension-editor}

Opened by clicking a dimension in the [Dimensions](#view-dimensions) table. Its title is the dimension's
name. For View managers and administrators it has two areas, **Select** and **Manage**; for everyone else
only Select.

**Select: which elements the View shows**

- **Available**, on the left: the dimension's elements as a tree, with their number.
- **Selected**, on the right: the elements the View shows for this dimension, in their order.
- Move elements from Available to Selected to show them; remove them from Selected to hide them. A
  consolidated element can be selected as it is, or opened to select its children.
- Dynamic elements stand at the top of Available and cannot be opened there: each is selected as one
  element. To see what one contains, right-click it and choose **Show Content**. Its elements then appear
  as a tree over Selected, as they are calculated right now. The content is only shown: nothing can be
  selected in it, and the icons for moving elements are hidden meanwhile. **Close** returns to Selected.

**Manage (manage): dynamic elements and attributes**

- **Dynamic Elements**: elements that are calculated instead of stored, for example "the last 12 months",
  "all elements whose name contains …" or a hand-picked group. **create** opens the dynamic element panel.
  An element created here belongs to this View only. Once saved, a new element stands at the top of
  Selected; **Sync** or **Save and close** shows it in the table. Changes you made in Select and haven't applied
  yet stay while you work here, including when you save or delete an element. To change an element, click it in this list,
  or right-click it in Available (area Select) and choose **Edit...**.
- **Attributes**: additional labels composed from the dimension's attributes, for example name and city in
  one label or as two columns. **create** opens the attribute panel. Unlike a dynamic element, an attribute
  created here is available in every View of the project that uses the dimension.

The dynamic element and attribute panels open on the right, in place of the table. **On screens narrower
than about 2000 pixels** (laptops and most desktop monitors) the dimension editor then shrinks to a narrow
strip with the dimension's name, help, close and a button that brings it back, over the panel on the
right; the same button hides it again. Opening another dynamic element or attribute from the brought-back
editor shrinks it again. Closing the panel on the right restores the dimension editor and the table. The same applies when you edit a widget's View from a [dashboard](dashboard.md) (Edit chart detail).

**The icons in the title bar**

| Icon | What it does |
|---|---|
| Sync | applies the selection to the table and keeps the panel open |
| Check | applies the selection and closes the panel |
| Close | closes the panel without applying |

## Drillthrough {#drillthrough}

Drillthrough shows the source records that add up to one number of the table. Use it when a number looks
surprising and you want to see what it consists of. It is offered only for cubes whose source records are
kept; otherwise the filter icon above the table is missing.

**How to use it**

1. Switch drillthrough on with the filter icon above the [View table](#view-table).
2. Click a number. The drillthrough panel opens with the records behind it.
3. Search and sort the records in the panel as in any list.
4. Switch drillthrough off again to return to normal clicking.

**The controls in the title bar**

| Control | What it does |
|---|---|
| **Drillthrough Size** | the number of records to fetch |
| Refresh | fetches the records again, after changing the size |
| Close | closes the panel |

The panel shows a sample of the given size, not necessarily all records. A sum over the records shown can
therefore be smaller than the number you clicked.

On an installation that shows a copy of another installation's cube (for example a test installation with
production's numbers), the records come from that other installation and are its current ones. If the copy is
older than the original, a record can already differ from the number you clicked.

## Planning {#view-planning}

Some cubes are planned: besides the real figures they hold plan versions, for example a budget, that you can write
yourself. Planning is offered only in such cubes, or in Views whose forecasts can be taken over into one (see below),
and only with the role planner or viewadmin; then a planning icon appears above the [View table](#view-table).

**How to plan**

1. Choose the plan version you want to write in its dimension (for example in the filter). The real figures, often
   called "Actual", can't be changed; neither can a version that is locked, or a comparison such as "Budget − Actual".
2. Switch planning on with the planning icon. A second line in the table's header shows what you have changed. While
   planning, empty columns are shown even if the View hides them, so an empty plan version or period can be clicked;
   empty rows stay hidden as the View's settings say. Switching planning off brings the View's setting back.
3. Click a number. A dialog shows the cell, its value now and its last changes. Enter a value and write it. **Result**
   shows what the cell will show then.
4. Save your changes in the bar, or undo all of them since the last save.

**The value.** In front of the number you choose what it means:

| Choice | What happens |
|---|---|
| set to | the number is the new value |
| change by % | the value changes by that many percent (5 for +5 %, -10 for −10 %) |
| change by | the value changes by that amount (+ or −) |

The value that changes is the cell's value now; when you plan like a reference (see below), it is the reference's: "like
Actual 2025, change by % 5" makes the cell Actual 2025 + 5 %.

**Writing a total.** A number that is a total (a year, a product group, "All …") is spread onto the numbers it consists
of. You choose how (**Spread**):

| Choice | What happens |
|---|---|
| proportionally (default) | the numbers keep their proportions; if there are none yet, the total is spread evenly |
| like a reference (only its cells) | the total is spread in the proportions of a reference, onto only the numbers the reference has (see below) |
| evenly | the total is divided evenly |

A total that consists of very many numbers can be refused, typically an empty total over all years, products and
customers; write a smaller total then, or plan it like a reference.

**Plan like a reference.** To plan next year like this year, choose "like a reference". **Like** is the version whose
figures give the proportions, the real figures by default. **Period** shifts the time: from the year in the reference to
the year of the cell, for example 2025 → 2026 (filled in for you when the cell's date names a year; leave both empty to
take the same period). The reference cell and its value are shown below. Only the numbers the reference has get a value,
so a product, customer or day without figures in the reference stays empty, and numbers the version already had elsewhere
in this total are cleared, so the total then shows exactly your value. The time is shifted in every date dimension of the
cube (for example a day 01.03.2025 becomes 01.03.2026, the year 2025 becomes 2026); a day without a counterpart, such as
29 February, is left out and the message says how many were.

**Copy a version.** "copy a version" in the bar fills a plan version from the real figures or from another version.
**Value** says how: "change by %" changes every number by that percentage (0: an exact copy); "set to" makes the total
the number you enter, spread in the proportions of what you copy from; "change by" changes that total by the amount.
"set to" and "change by" are for one **measure** (an amount over units and revenue together makes no sense): only that
measure is copied, the version's other measures stay; the dialog suggests the View's measure. Without a period, the whole version is copied and the numbers of the version you
copy onto are replaced. With a **period** (choose a date dimension, then the period to copy from and the one to copy
onto) only that period is copied, onto the other period: for example last year's actual figures as next year's budget
+ 5 %, from 2025 onto 2026. Days and months follow the year (01.03.2025 becomes 01.03.2026, in every date dimension of
the cube); a day without a counterpart, such as 29 February, is left out. Only the numbers of the version in the period
you copy onto are replaced; its other periods stay. The dialog suggests copying the actual figures onto a plan version
and, when the View shows years in a date dimension, the period: onto the latest year shown, from the latest year before
it that has figures in the version you copy from (in a View up to next year: this year onto next year). Choosing the
dimension yourself suggests its latest year, from the latest year before it with figures.

The button "take over forecasts" appears only when the View shows forecasts (see below).

**Within your access.** Where your groups see only part of a dimension, you write only numbers you may see, and a
total only when you may see all of its parts: a total spreads onto all of them. "copy a version" needs access to the
whole cube.

**Together with others.** While you change a version, others can't change the same version in the same cube: when they
click a number, the dialog tells them who is editing it. They do see your changes before you save them, and see them go
again if you undo. Your changes are saved when you save them, when you log out or close the browser (after half an hour),
and after half an hour without a change.

**Take a forecast over.** A View with a forecast (a [Time Comparison](dynamic-elements.md#type-timecompare) element in
mode PROGNOSIS, its forecast cells are gold) can hand its forecasts to a planning cube of the same database, a cube that
holds plan versions per event, for example. Switch planning on in the forecast View, then click a forecast, or "take
over forecasts" in the bar for all forecasts the View shows. Choose the planning cube and the plan version; the dialog
shows for each forecast where it goes and what is there now. The planning cube's cell is found by the names: the same
event, the same measure, the chosen version. If something doesn't match (the planning cube lacks the event, or the View
shows a dynamic element where the planning cube needs a real one), the dialog says so instead. The forecasts are then
changes like any other: save or undo them in the bar.

## View as a report {#view-report}

With the role reporter a View opens as a report: the table exactly as the View was saved, and nothing to
change it with.

- The panel on the left shows the View's name, its description and under **Filters** the element selected in
  each filter dimension. These are the conditions the numbers were calculated with. The **star** next to the
  name adds the View to your favourites or removes it.
- The table shows the rows and columns in their saved state. Nodes cannot be opened or closed, the table
  cannot be sorted or searched, and there is no drillthrough.
- At the top right of the left panel: the question mark opens this help, and the **download** button (the
  arrow) stores the table as an Excel file.

To look at the numbers in another way, ask for the role viewer, or ask a View manager for a View arranged
as you need it.
