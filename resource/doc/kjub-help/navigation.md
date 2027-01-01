# Home and lists

KJUB has a home page and three lists: projects, Views and dashboards (shown as "Analytics"). The lists all
work the same way.

## Home {#home}

The home page shows your favourites in three tables: favourite projects, favourite Views and favourite
dashboards. Click a name to open it. The star in front of a row removes it from the favourites.

An item becomes a favourite when you click its star in a list or in its editor. Use favourites for what you
open often; everything else is found through the lists.

When you sign in for the first time, your favourites are what is tagged **start**: projects,
Views and dashboards to begin with (on a new installation, the samples). Remove the ones you don't need with
their star.

Below the favourites the page shows the **tags** in use on Views and on dashboards, the more often used the
larger. A click on a tag opens the View list or the dashboard list with that tag in its search.

## The lists {#lists}

Every list shows one row per item, with a search field at the top left, filters in the middle and two
buttons at the top right.

**Finding an item**

- **Search**: type a part of what you are looking for. The search covers the text columns of the list:
  the name, the description, the project and, for dashboards, also audience and page. The list shrinks as
  you type.
- **Filters**: the fields above the list restrict it, see the list's own section below.
- **Sorting**: click a column header to sort by that column, click again to reverse.
- **Scrolling**: there are no pages. The list loads further rows as you scroll.

**Opening an item**: click its name.

**Favourites**: the star at the start of a row adds the item to your favourites or removes it.

**Tags**: the column Tags shows the tags of each item. The search also looks at the tags, and a click on a tag
puts it into the search field. Tags are described under [Tags](admin.md#tags).

**The buttons at the top right**

| Button | What it does |
|---|---|
| Columns | chooses which columns the list shows |
| Gear | actions on the rows you have ticked, see below. Which actions are offered depends on your rights. |
| Help | opens this page |

To act on several items, tick their boxes at the end of the rows and choose the action from the gear menu:

| Action | What it does |
|---|---|
| clear | removes all ticks |
| activate, deactivate | see "Active and inactive" below |
| delete | deletes the ticked items |
| export entites | downloads the ticked items complete, with their definition, as a file that can be imported again, for example into another installation |
| export xslx | downloads the ticked rows as an Excel file: the list's data only, not the items themselves |
| import entities | reads a file made with "export entites" and creates its items, or updates those of the same name; a short message names what was imported, or says why the import failed |

**Active and inactive**: an inactive item is kept but hidden from the list while the Status filter is on
"active", which it is at the start. Deactivate what you no longer need but do not want to lose; delete only
what is really obsolete.

## Project list {#project-list}

A project groups Views and dashboards over one or more cubes and decides who may see them. Open a project to
see its Views and dashboards, its dimensions, and to create new ones.

| Filter | Choices |
|---|---|
| **ETL** | whether the project also loads data: all, yes, no |
| **Owner** | all, mine (created by you), others |
| **Status** | all, active, favorite, inactive |

**create**, next to the search field, creates a new project. It is shown to administrators only.

The link at the very top of the page ("Choose Project", or the name of a project) is the **active project**.
With an active project, the View and dashboard lists show that project's items only. Click the X next to
it to see all projects again.

## View list {#view-list}

All Views you may see, with the project and the cube each belongs to.

| Filter | Choices |
|---|---|
| **Owner** | all, mine, others |
| **Status** | all, active, favorite, selected (the rows you ticked), inactive |

There is no create button here: a new View is created inside a project, see
[Creating a View or a dashboard](project.md#creating), because it needs the project's connection and a cube. To start from an existing View, open it and clone it in its
[settings](view.md#view-settings).

## Dashboard list {#dashboard-list}

All dashboards you may see. The list is called "Analytics". Besides name, description and project it shows
for whom and on which portal page a dashboard is published (see
[Dashboard settings](dashboard.md#dashboard-settings)) and the number of its widgets.

| Filter | Choices |
|---|---|
| **Owner** | all, mine, others |
| **Status** | all, active, favorite, inactive |

As with Views, a new dashboard is created inside a project, see
[Creating a View or a dashboard](project.md#creating).

## Undo and recent changes {#recent-changes}

With the role viewmanager or viewadmin you can take back what you saved or deleted: Views, dashboards, dynamic elements,
composite attributes, access restrictions, cell formats and the settings of projects, connections and dimensions.

**Right after a save or delete** a bar at the bottom of the page names it and offers **Undo**. It goes away after a few
seconds; the change can still be undone as described below. After an undo the bar offers **Redo**.

**In an editor** the arrows beside Save undo your last save of this object, and repeat it. Point at an arrow to see which
save it is. When the page has changes you have not saved, KJUB asks first: they are lost, because the page is loaded again.

**Recent changes**, the clock in the page header, lists what you changed, newest first: here, through an AI assistant
(marked AI) and through the API (marked API).

- **Compare** shows what the change did, before and after.
- **Undo** takes it back, **Redo** repeats one you took back.
- Where a change can't be undone at the moment, the reason stands below it.

What to know:

- You undo only your own changes, and those of one object newest first: undo the later one, then the earlier one.
- A change is not undone when somebody changed the object since. Nothing of theirs is overwritten.
- What was deleted comes back as it was, with its groups and favourites. A name that somebody else uses by now has to be
  changed there first.
- An undo takes back the whole save. Steps you made in an editor before saving can't be undone one by one.
- A save that changes more than 500 objects at once, for example a new name for an element that very many Views show, can't
  be undone. The bar says so.
- Changes are kept for 30 days, the last 200 of each user, unless your administrator set other limits.
- Not in the list: creating, deleting, copying and importing whole projects, creating and deleting OLAP connections, and
  numbers written in planning (see [planning](view.md#view-planning)).
