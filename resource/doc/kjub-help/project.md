# Project editor {#project}

A project holds one or more **connections**. A connection links the project to one OLAP database and its
cubes, and everything else hangs on it: the dimensions of that database, and the Views and dashboards built
on it.

The project editor opens when you open a project from the list. On the left it lists the project's
connections; clicking one opens the connection panel, from which you reach everything else.

| Panel | What it is for |
|---|---|
| [Left panel](#project-navigation) | favourite, settings, save, and its connections |
| [Project settings](#project-settings) | name, owner, contact, who may see the project |
| [Connection](#project-connection) | the database, its dimensions, its Views and dashboards |
| [Dimension](#project-dimension) | a dimension's display name, its elements, dynamic elements, attributes, access rules |
| [Dimension access](#project-access) | which elements of a dimension a group may see |

What you can change here depends on your role: View managers can create Views and dashboards and
project-wide dynamic elements and attributes; creating projects, and connections, access and the project's
own settings are for administrators. Controls you may not use are missing or greyed out.

## Left panel {#project-navigation}

- **Star**: adds the project to your favourites or removes it.
- **Gear**: opens the [project settings](#project-settings).
- **Save**: stores the project. It is greyed out without the right to manage it.
- **Connections**: the project's connections. Click one to open it. **create** adds a connection; the Status
  filter and the gear menu work as in the [lists](navigation.md#lists).

The left panel has no help icon of its own; the help icons of the panels that open from it lead to this
page.

**On smaller screens** (narrower than about 1700 pixels, such as most laptops) the left panel shrinks to a
narrow strip while the [dimension panel](#project-dimension) is open, so the panel in the middle and the
dimension panel fit side by side. The strip keeps **Save** and a button that brings the connections back,
over the panel in the middle; the same button hides them again. Closing the dimension panel restores the
left panel.

The link at the very top of the page shows the **active project** and, once a connection is open, the
connection after a dot. While a project is active, the View and dashboard lists show its items only.

## Project settings {#project-settings}

Opened with the gear icon of the left panel. **Save** in the title bar saves the project and closes the
panel, **Close** closes it.

| Field | Meaning |
|---|---|
| **Name** | The project's name in lists. At least two characters; it must be unique. |
| **Tags** | Words from the global tag list, to find the project again and to group it with others; a word with a dashed grey frame is not in the tag list (a deleted tag or a former label). See [Tags](admin.md#tags). |
| **Owner** | The user the project belongs to. The owner always has access to the project and to everything in it (Views, dashboards), whatever the Access list says. What the owner may do there depends on their role, as for everyone else. The Owner filter of the project list refers to this field. |
| **Responsible**, **Mail** | The person to contact about the project, and the address that is notified about errors. |
| **Description** | Free text, shown in the project list. |
| **Access** | The groups whose members may see the project, and with it its Views and dashboards. Only administrators can change the list. |

The copy icon in the title bar creates a copy of the project under a new name.

## Connection {#project-connection}

Opened by clicking a connection in the left panel. The panel has four parts.

**The connection itself**

| Field | Meaning |
|---|---|
| **Connection** | The connection's name. No two connections of a project can have the same name; upper and lower case count as the same. |
| **Database** | The OLAP database it reads. It is chosen when the connection is created and cannot be changed afterwards. Choosing it already stores the new connection, under the database's name if you have not given one (with a number if that name is taken): delete the connection in the left panel if you do not want it. |
| **Cubes** | The cubes of that database. |
| **Description** | Free text. |

If the title reads "Database … not available", the database cannot be reached at the moment; its
dimensions, Views and dashboards are then not shown.

**Connections to another OLAP server.** Besides the OLAP database of this installation, a connection can read
from another OLAP server: a Palo or Jedox server, or a server that offers XMLA (for example Mondrian or
LucaNet). Such a connection is set up with its server address and login in the project's ETL part, by
whoever administers the ETL; it then appears in the left panel like the others, and Views and dashboards
are built on it in the same way. Some things depend on the server: planning is offered only where the
server can take it (not on Palo servers or XMLA servers), and an XMLA server is only read. Elements of an
XMLA server are shown with their captions. The connection to
the server is opened when a page first needs it, shared by everyone working with it, and closed a short
while after the last page using it is left.

**Dimensions**: the dimensions of the database. Click one to open the [dimension panel](#project-dimension).

| Column | Meaning |
|---|---|
| **Name** | the name shown to users |
| **Tech. Name** | the dimension's name in the database |
| **#SA** | the number of composite attributes defined for it |
| **#DA** | the number of access rules |
| **#DE** | the number of dynamic elements |

**Views** and **Dashboards**: the Views and dashboards built on this connection. Click one to open it.

### Creating a View or a dashboard {#creating}

1. Open the project and click the connection the View should read.
2. Under **Views**, click **create**. Enter a name and choose the **Cube**, then **Create View**.
3. The new View opens in the [View editor](view.md). Arrange its dimensions and save it.

A dashboard is created the same way under **Dashboards**; it only needs a name.

**create** is greyed out if you may not create Views in this project. To start from an existing View
instead, open it and clone it in its [settings](view.md#view-settings).

**Title bar**: Copy creates a copy of the connection under a new name; Save saves the connection and keeps
the panel open; Close closes the panel.

## Dimension {#project-dimension}

Opened by clicking a dimension in the [connection panel](#project-connection). What is defined here applies
to **every View of the project** that uses the dimension.

| Field | Meaning |
|---|---|
| **Name** | The name under which users see the dimension, in place of its technical name. |
| **Type** | What kind of dimension it is, for example time, customer, measures or plan (a dimension with plan versions, see [Planning](view.md#view-planning)). It is decided when the data is loaded and cannot be changed here. In the connection panel's list of dimensions an icon shows the type: a calendar for time, a sum sign for measures, a note with a pencil for plan. |
| **Description** | Free text. |

**Manage** has four areas:

| Area | Content |
|---|---|
| **Native** | The dimension's elements as they are in the database, as a tree. For looking only. The numbered buttons open the tree down to that level, and the columns show the elements' attributes. |
| **Dynamics** | The project-wide [dynamic elements](dynamic-elements.md) of the dimension. **create** opens the dynamic element panel. |
| **Attributes** | The project-wide [composite attributes](attributes.md). **create** opens the attribute panel. |
| **Access** | The access rules of the dimension. **create** opens the [dimension access panel](#project-access). |

A dynamic element created here is available in every View of the project; one created inside a View belongs
to that View only. Create it here when several Views need the same. Composite attributes always belong to
the dimension, wherever they are created.

**Title bar**: Save saves the dimension's name and description and closes the panel; Close closes it.

The dimension panel opens on the right; the dynamic element, attribute and access panels you open from it
take the middle, next to it. On smaller screens the [left panel](#project-navigation) shrinks to a strip
meanwhile.

## Dimension access {#project-access}

An access rule defines **which elements of a dimension the members of one group are allowed to see**. The
elements the rule selects are the allowed ones: the group's members are shown these and no others. It is how
one View can serve several groups, each seeing only its own organizers, outlets or regions; in practice it
is used to keep the data of different tenants apart.

| Field | Meaning |
|---|---|
| **Name** | The rule's name. |
| **User Group** | The group the rule applies to. |
| **Description** | Free text. |
| **Filters** | The rules that pick the allowed elements, built exactly as in a dynamic element of the type [Filter Compilation](dynamic-elements.md#type-filter): value, operator, attribute, mode, and logic (accept, deny, keep only). |

**Search** shows what the selected filter row finds, **Preview** the allowed elements: what the group will
see.

**Check** in the title bar saves the rule and closes the panel, **Close** closes it.

**How rules combine**

- **No rule:** a user for whose groups no rule exists on a dimension sees all its elements.
- **One rule:** the user sees the elements the rule allows. Everything else in the dimension is never shown
  to them.
- **Several rules:** when more than one rule applies to a user, through one group or through several, the
  user sees everything that any of them allows. Rules add up; a second rule never narrows the first.
- A rule allows only what its filters find. A rule without filters, or whose filters are all switched off or have
  no value, allows nothing. **Check** refuses to save a rule that allows no element. To lift a restriction, delete
  the rule.

**Pitfalls**

- A rule belongs to the dimension, not to a View: it applies in every View and dashboard that uses the
  dimension. Everywhere, the group's members see only their allowed elements, and totals are calculated
  from those elements only.
- When two people see different numbers in the same View with the same filters, an access rule is the
  usual reason.
- This is separate from who may open a View or a project, which is set under Access in their settings.
