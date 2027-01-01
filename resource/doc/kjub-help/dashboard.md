# Dashboard editor {#dashboard}

A dashboard is a page that shows several **Views** side by side, each as one or more **widgets**: a chart, a
table, key figures or a list. **Filters** at the top apply to all of them at once. A dashboard holds no data
of its own; every widget shows what its View delivers for the current filters.

The dashboard editor opens when you open a dashboard from the list. People who may only read a dashboard
see the same page without the controls for building it. With the role reporter you get the
[dashboard as a report](#dashboard-report).

| Part | What it is for |
|---|---|
| [Left panel](#dashboard-navigation) | the dashboard's name, save, its Views, and which dimensions are offered as filters |
| [Filters](#dashboard-filters) | the selections that apply to all widgets |
| [Widgets](#dashboard-widgets) | the charts, tables and key figures, and how to arrange them |
| [Widget properties](#widget-settings) | type, size and options of one widget |
| [Dashboard settings](#dashboard-settings) | name, number format, publishing to the portal, access |

## Left panel {#dashboard-navigation}

- The dashboard's **name** stands at the top.
- **Gear**, in the row below the name: opens the [dashboard settings](#dashboard-settings).
- **Save (manage)**: stores the dashboard with its Views, widgets and filter selections. Nothing is saved
  automatically; the save icon changes its colour while there are unsaved changes, and the browser then
  asks before you leave the dashboard, reload it or close the tab. Changes to a View opened from the
  dashboard count as soon as you have returned from it. If the dashboard was changed elsewhere since you
  opened it (by an [AI assistant](ai-assistants.md), the API or another editor), the save is refused, so
  that it doesn't undo that change: reload the dashboard and make your changes again.
- **Chart icon (manage)**, next to the gear: shows and hides the list of the dashboard's Views. In this list, **create** adds
  a new View to the dashboard: choose the cube, then **Create View**. Every View of the dashboard appears
  as a block of widgets on the page.
- **Dimensions**: the dimensions of the dashboard's database, grouped as in a View, but with two groups
  only. A dimension in **FILTER** is offered as a filter at the top of the dashboard; a dimension in
  **UNUSED** is not. Drag a dimension from one group to the other, and set the element a filter starts with
  in its Selection field. Date dimensions have the calendar icon with the
  [time selection](view.md#time-selection).

**Hiding the left panel (manage)**: the icon at the top of the dashboard, next to the download button,
hides the left panel and shows it again. Use it to see the dashboard as a reader sees it, and to gain
space. Readers never have this icon, nor the left panel.

## Filters {#dashboard-filters}

The row of boxes at the top holds one filter per dimension in the FILTER group. A selection made here
applies to **every widget** whose View uses that dimension.

- **Choosing an element**: click into a filter and pick from the list, or type to search it.
- **Date filters**: the calendar button opens the time selection with its presets and a start and end date.
- **Long names** are cut off with "…"; hover the filter to read the full name.
- **A date in a name**: a time span can show the dates it stands for today, for example "Current year until
  12.10"; see [Timespan](dynamic-elements.md#type-timespan).
- **Download** (the arrow at the top right): exports the dashboard's data as an Excel file.
  Each table gets a sheet of its own, named after the table's title, with the table starting in the first cell.
  The last sheet, "MetaData", names the dashboard, the export and, at its end, the filters each table was
  calculated with.
- **Star** (at the top right, in front of the help icon): adds the dashboard to your favourites or removes it.

Readers of a published dashboard use these filters too. A manager's selection at the time of saving is
what the dashboard starts with.

**In the portal** a reader's selection is remembered: per person, dashboard and company, each filter comes
back as it was left, also after signing in again or on another device. A time span that moves with the date
("last 30 days") is remembered as such, not as its dates. A remembered element that no longer exists, or that
the reader may no longer see, is ignored. While something is remembered, a **reset** link beside the filters
brings back the dashboard's own selection. In the editor itself nothing is remembered.

## Widgets {#dashboard-widgets}

Each View of the dashboard is a block; a block holds one or more widgets side by side, all showing that
View's data. A widget's title bar carries its title and, for managers, a **gear** that opens these actions:

| Action | What it does |
|---|---|
| Toggle chart properties | shows or hides the [widget properties](#widget-settings) inside the widget |
| Edit chart detail | opens the widget's View in the [View editor](view.md), to change its rows, columns and elements; the return icon in the left panel brings you back |
| Move left, move right | changes the widget's position within its block |
| Add chart setting | adds another widget to the same View, for example a chart next to a table |
| Remove chart setting | removes the widget |

**Arranging**: drag a block by its title bar and drop it on another block to change their order. A widget's
title bar also collapses and expands it.

**What a widget shows** is decided by its View: the View's rows become the categories or lines, its
columns the series or columns. To change *what* is shown, edit the View (Edit chart detail); to change
*how* it is shown, use the widget properties.

## Widget properties {#widget-settings}

Shown inside a widget with "Toggle chart properties". A change takes effect at once; save the dashboard to
keep it.

**General**

| Field | Meaning |
|---|---|
| **Title** | the widget's heading |
| **Type** | how the View's data is shown, see the types below |
| **Description** | a short explanation, shown with the widget; for key figures as an info tooltip |
| **No-Data Title**, **No-Data Text** | what the widget says when it has nothing to show, for example "No tickets sold today yet." and, below it, "The chart fills up with the first sale of the day." Empty: the standard text (see below). Not for key figures, which show their cards with empty values. |
| **Width**, **Height** | the widget's size in pixels. 0 means automatic: the available width, the height the content needs. Widgets side by side on the same View share one height: if the leftmost one has a height, the others take it, and their own Height field is shown greyed with that value. The height is the least height of a chart or table; where one widget needs more (a long list, a second title line), all widgets of the row grow to the same lower edge. If the leftmost widget has no height, every widget keeps its own; their boxes still end on one line, with the content at the top. |

**The types**

| Type | Shows |
|---|---|
| **table** | the View as a table, as in the View editor |
| **bars**, **lines** | a bar or line chart: one group or point per row, one series per column |
| **bars acc**, **lines acc** | the same, accumulated: each value is added to the ones before it, so the chart shows a running total |
| **pie**, **ring**, **polar area** | shares of a whole; with several columns, one chart per column |
| **kpi** | key figures: one card per value, optionally with a trend. A card is named by its row and its column; what all cards share is left out, so with a single row (or a single column) a card shows only the other one, but a measure is always named: a widget with one measure in its row and periods as columns shows "Kartenanzahl gestern". Put anything all cards share in the widget's title. |
| **event list** | a list with one line per row, with its attributes as a subtitle and optionally a progress bar. Not offered for new widgets for now; a widget that already is one keeps it. |
| **ranking** | a numbered list of the rows, with their attributes as a subtitle, one horizontal bar per row and its value at the end of the line. The longest bar is the largest value; empty and negative values have no bar. The order is the View's: sort the View and limit the rows with **Row Count** to get a "top 10". |

**Table**

| Field | Meaning |
|---|---|
| **Min Width Column**, **Max Width Column** | Every column gets the minimum width. The columns with the row labels are then widened to fit their text, measured on the first 100 rows, but never beyond the maximum. Raise the maximum when long names are cut off, lower the minimum to fit more number columns. |
| **Font Size** | the table's font size |
| **Sortable**, **Searchable**, **Drillable** | whether readers can sort, search and open elements in this table. With **Searchable** on, they can also change the column widths by dragging the border of a column header; the widths last while the dashboard is open and are not saved. |

A table widget with more rows than it can usefully show (no row limit of its own, no sum row, nothing sorted) calculates
only its first 10,000 rows, so the dashboard opens faster. Sorting, searching, switching the sum row on and the Excel
download calculate all rows first. A widget that also shows a chart or key figures always uses all rows.

**Chart** (bars, lines, pie, ring, polar area, kpi)

| Field | Meaning |
|---|---|
| **Label** | a heading shown inside the chart |
| **Swap Axes** | exchanges what is category and what is series; for key figures, the reading direction |
| **Swap Data** | exchanges rows and columns of the underlying data, like "swap axes" in the View |
| **Multi Axis** | gives series with very different magnitudes their own axis |
| **Aggregation** | bars and lines: adds the values up. Especially useful when the horizontal axis is a time dimension. |
| **Circular Columns** | pie, ring, polar area: how many charts are placed side by side |
| **Compression** | a threshold in percent: values below it are combined into one category "Others", so that the chart stays readable; 0 switches it off |
| **Fill Area** | accumulated line charts: colours the area the lines cover |
| **Comparison** | kpi: the View's columns come in pairs, a value and the value to compare it with, for example the previous period. The card shows the value and the trend in percent; the comparison value itself is not shown. |
| **Columns** | kpi: the number of cards per line; 0 puts all cards in one line |
| **Hide Negative** | kpi: a card whose value is below zero is not shown, for example on a day with more cancellations than sales |

A card of a key-figure widget explains itself where its row or its column is a dynamic element with a
**description**: the card then has an info sign that shows the descriptions of the two.

**Event list**

| Field | Meaning |
|---|---|
| **Progress Column** | the number of the value column (1 = the first) whose values, 0 to 100, are drawn as a bar; 0 shows no bar |

**Ranking**

| Field | Meaning |
|---|---|
| **Value Column** | the number of the value column (1 = the first) whose values are drawn as bars; 0 takes the first |

**Special**

| Field | Meaning |
|---|---|
| **Widget-Type** | tables only. NORMAL: an ordinary table. SELECTION: a table whose rows the reader can select; the other widgets then show the details of the selected rows. In the editor the selected rows' dimension then appears among the filters; in the portal it does so only if the dashboard offers that dimension as a filter. With multiple selection a click adds or removes a row, Ctrl-click (Cmd on a Mac) selects only that row, and while the selection differs from the widget's default, "3 selected ✕" right of the search field brings the default back. PDF: a table next to a document viewer, which shows the document belonging to the selected row. |
| **Selection**, **Preselect**, **Aggregate** | for SELECTION: whether one or several rows can be selected, how many are selected at the start, and how several selected rows are combined |
| **Report**, **PDF Name Attribute** | for PDF: the attribute that identifies the document, and the attribute that gives its file name |
| **Style** | tables only: one of two ways to draw the table, Colibri or PowerBi |
| **Show Legend** | charts: up to how many series a legend is shown |
| **Column Select** | charts: shows only the column with this number; 0 shows all |
| **Row Count** | limits the number of rows shown; 0 means no limit. A chart that adds its rows up shows the rows left out as one more slice, "Others", so its total stays right (see below). |
| **Top/Bottom Switch** | charts, lists and rankings with a Row Count: the reader can switch between the top rows and the bottom rows, for example "Top 15 / Bottom 15" (see below) |
| **Bottom Title** | with the switch: the title shown while the bottom rows are shown; empty keeps the title |
| **Bottom Description** | with the switch: the description shown while the bottom rows are shown; empty keeps the description |
| **Min Rows** | readers see the widget only if its View has at least this many rows; 0 shows it always. A ranking with 2 here appears from the second row on. Whoever may edit the dashboard always sees the widget. |
| **Column Level**, **Row Level** | shows only the elements of one particular level of the hierarchy, in columns and in rows |
| **Active** | off: readers do not see the widget, and it is left out of the Excel download. In the editor it stays visible, dimmed and marked "(inactive)", so you can switch it on again. |

In a SELECTION table, opening or closing a row (the + and − icons) doesn't change the selection: the other widgets
stay as they are. A click on a row's name selects it; only the icon opens or closes it. The rows below an opened row can be
selected like any other. If you close a row while one of the rows below it is selected, that row stays selected and the
closed row is shaded lightly to show it. Where several rows can be selected, a row and a row below it are never selected
together: selecting one deselects the other, so that nothing is counted twice.

When a filter of the dashboard changes, a selected row stays selected as long as the table still shows it, wherever
it is in the list. A selected row the filter takes out of the list is deselected; when no selected row is left, the
table selects its first rows again, as many as **Preselect** says (none if Preselect is 0), and the other widgets show
those. An empty table selects nothing, and the other widgets then show no data.

A chart, a list or a ranking that has nothing to show shows a "No data for this selection." box at its place instead
of an empty plot: a chart whose values are all empty or 0, or a list or ranking without rows. This happens, for example,
when the row selected in a SELECTION table has no sales in what the widget shows. A bar or line chart keeps its empty
axes and grid, with the text over them; a pie, a list and a ranking show the box. A table without rows says "No records
found." in place of its rows, and a PDF viewer says "No PDF selected." until a row of its table is selected. The
widget's **No-Data Title** and **No-Data Text** replace these texts for the widget (a table too); the portal's look
may word the standard texts differently.

**The rest of a pie.** A pie, ring or polar area chart shows shares of a whole. When its Row Count, or the View's own
"Maximal number of rows to show", leaves rows out, those rows are added up as one more slice, "Others": the slices
still add up to the whole. The same holds for accumulated bars and lines whose rows are the stacked series (Swap
Data). A rest of 0 is not shown. The compression's "Others" and this one are the same slice.

**Top and bottom rows.** With **Top/Bottom Switch** on, the widget's header has two buttons, "Top 15" and "Bottom
15" (the number is the Row Count). "Top" shows the first rows in the View's order, as without the switch: sort the
View by the value, largest first. "Bottom" shows the rows with the lowest values of the column the widget draws
(Column Select or Value Column, otherwise the first), lowest first, taken from all of the View's rows, also those
beyond its row limit. Rows whose value is empty or 0 are left out, so the bottom list doesn't fill up with rows that
have no sales at all; negative values (more cancellations than sales) come first. The reader's choice holds
while the dashboard stays open; it is not saved with the dashboard.

A dashboard can have several SELECTION tables, each on its own dimension; they stand one below the other on the left.
A selection works downwards: it changes the widgets and the SELECTION tables below its table, never a table above it.
So the top table chooses, for example, the customers, and the one below shows and selects the products of those
customers. Two SELECTION tables on the same dimension would take each other's selection; the editor warns about it.
The last SELECTION table can only be deleted when no other widget is left.

## Dashboard settings {#dashboard-settings}

Opened with the gear icon of the left panel. **Check** in the title bar saves the dashboard and closes the
panel, **Close** closes it.

| Field | Meaning |
|---|---|
| **Name** | The dashboard's name in lists. At least two characters; it must be unique. |
| **Description** | Free text, shown in the list. |
| **Project, Connection, Database, Id** | Where the dashboard belongs and what it reads. Shown for information. |
| **Tags** | Words from the global tag list, to find the dashboard again and to group it with others; a word with a dashed grey frame is not in the tag list (a deleted tag or a former label). See [Tags](admin.md#tags). |
| **Default Number-Format** | How numbers are shown where nothing more specific is set. |
| **Default Language** | The country convention for numbers: which characters separate decimals and thousands. |

**Portal**: publishing the dashboard to the customer portal.

| Field | Meaning |
|---|---|
| **Page** | the portal page on which the dashboard appears: NONE (not published), HOME, LIVE, ANALYTICS, BILLINGS or EVENTS |
| **Audience** | the kind of portal user it is meant for: **VA**, the organizer of an event, or **VVK**, the point of sale that sells the event to customers |
| **Restriction** | a pattern (regular expression) for group names: every group it matches is given access to the dashboard in the portal automatically. This is more flexible than listing the groups under Access one by one, since groups created later are included. A group matches when the pattern is found anywhere in its name, ignoring upper and lower case: `HOLDING` also matches a group called "…Holding@Sales". For exactly one group write `^Name$`, for all groups `.`. The tooltip of the **Restriction** label shows how many groups it matches and which. A pattern that is not valid, or that would match every group by accident (a `\|` at the start or the end, `\|\|`, a part that may be empty), turns the label red, its tooltip gives the reason, and the dashboard is not saved until it is corrected. **(manage)**: View managers and administrators can change it. |

**Access**: the groups whose members may see the dashboard, in KJUB and in the portal.

The copy icon in the title bar creates a copy of the dashboard under a new name.

## Dashboard as a report {#dashboard-report}

With the role reporter a dashboard opens as a report: the widgets exactly as the dashboard was saved, and
nothing to change them with.

- The filters at the top are shown as text: the dimension and the element selected in it. They cannot be
  changed.
- The widgets cannot be moved or folded. Tables are shown in their saved state: no opening or closing of
  nodes, no sorting, no searching.
- Two kinds of table still react to a click, because that is how they are read: in a SELECTION table you
  select rows and the other widgets show the details of your selection; in a PDF table you choose the row
  whose document is shown.
- There is no panel on the left. The dashboard's name stands at the top of the page.
- At the top right: the **star** adds the dashboard to your favourites or removes it, the question mark opens
  this help, and the **download** button stores the dashboard's tables as an Excel file.
