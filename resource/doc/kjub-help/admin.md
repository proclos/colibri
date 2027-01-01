# Administration {#admin}

The administration page shows who works with KJUB: the **users**, the **groups** they belong to and the
**roles** they hold. It is for looking up and for a few additions; users, their group membership and their
roles themselves are maintained in the central user management (the login system of your installation), not
here.

What you see depends on your role: **administrators** see all users, groups and roles; **managers** see the
groups they are a member of (none without a group), and the users of these groups. Other groups of such a user are named, but can't be opened.

The page has three lists, one below the other. They work like all [lists](navigation.md#lists): search,
Status filter, column choice, gear menu. Click a name to open its details.

| List | Shows |
|---|---|
| **Users** | each user with name, the number and names of their groups, and the number and names of their roles |
| **Groups** | each group with the number of its users, the number of companies assigned to it, and its type: VA for organizers, VVK for points of sale |
| **Roles** | each role with the number of its users and the area of the application it belongs to. Only administrators see this list. |

The lists cover the whole application, so they also show roles and groups that matter for its other areas.

**Groups and roles are different things:**

- A **role** decides what a user may *do*: read Views, manage them, administer.
- A **group** decides what a user may *see*: projects, Views and dashboards are opened to groups, and the
  access rules of a dimension apply to a group.

## User details {#admin-users}

Opened by clicking a user. Everything here is for information and cannot be changed:

- **User Data**: user name, title, first and last name, e-mail, job title, and whether the user is active.
- **Group Membership**: the user's groups. Click a group to open its details.
- **Role Membership**: the user's roles. Click a role to open its details.

Use it to answer "why can this person not see that View?": compare the user's groups with the Access list
of the View and its project, and with the access rules of the dimensions involved.

## Group details {#admin-groups}

Opened by clicking a group. **Check** in the title bar saves and closes the panel, **Close** closes it.

| Field | Meaning |
|---|---|
| **Name** | The group's name. It cannot be changed here. |
| **Label** | A display title for the group. |
| **Description** | Free text. |

**Group Files**: the group's files. In KJUB these are the Excel export templates: a template uploaded here
can be chosen in the [settings of a View](view.md#view-settings) and is then filled by the View's Excel
export. **upload Files** adds a file, the file's name downloads it, and the X at the end of its row deletes
it after a confirmation.

## Role details {#admin-roles}

Opened by clicking a role. **Check** saves and closes the panel, **Close** closes it.

| Field | Meaning |
|---|---|
| **Name** | The role's name. It cannot be changed here. |
| **Label** | A display title for the role. |
| **Description** | Free text, for example what the role allows. |

The roles of KJUB:

| Role | For |
|---|---|
| reporter | reading Views and dashboards as reports: what was saved, as it was saved; what remains is the download, the favourite star and selecting rows in a dashboard's selection tables ([View](view.md#view-report), [dashboard](dashboard.md#dashboard-report)) |
| viewer | reading Views and dashboards, and rearranging them for oneself |
| viewmanager | building and saving Views and dashboards, dynamic elements and attributes |
| viewadmin | administration: projects, connections, access; also planning |

## Tags {#tags}

Tags are words you put on projects, Views, dashboards, dynamic elements, composite attributes and ETL components
to find them again and to keep things that belong together recognisable: "Monthly report", "Draft", "To be
deleted". There is **one tag list** for the whole installation, so that the same thing is called the same
everywhere.

The block **Tags** at the end of the administration page shows the list. The number behind a tag is the number
of objects that carry it.

- **Adding a tag (manage)**: type the word into "new tag…" and click **add**. A tag has at most 40 characters
  and no comma. Upper and lower case do not make two tags. You can also create a tag where you use it: type a
  new word into the Tags field of an object and choose "… (new tag)".
- **Deleting a tag (manage)**: the × on the tag. The tag is then no longer offered. **Objects that carry it keep
  it**, and it is still found by the search.
- **There is no renaming.** Delete the tag and add the new word. Objects that carry the old word keep the old
  word.

**The tag start**: a user who signs in for the first time gets every project, View, dashboard and ETL
component tagged **start** as a favourite, so their home pages show something to begin with. Tag what new
colleagues should find first; the samples tag their projects, dashboards, a few Views and their job `default`.
Later changes of the tag don't change anybody's favourites.

**On objects, not in the tag list**: below the list, the words that are on objects but not in the list:
deleted tags, tags that came with imported objects, and what stood in the former Label field of Views and
dashboards. For each of them, **+** adds the word to the list
again, and **×** removes it from all objects, after a confirmation.

**Using tags**

- Every settings panel has a field **Tags**: the object's tags, and, for managers, a field that offers the
  tags it does not carry yet. Without the manager role, in KJUB and in ETL, you see the tags but cannot change
  them. Dynamic elements and composite attributes carry **one tag** at most; there the field is called
  **Tag**, and the field to choose one is shown only while there is none: remove the tag to choose another. A word shown with a dashed grey frame is not in the tag list (a deleted tag, or a former label);
  you can remove it, not add it again.
- The lists show the tags in a column **Tags**. The search finds an object by a tag, and a click on a tag puts
  it into the search.
- The home page shows the tags of the list that are in use on Views and dashboards; a click opens the list
  with that tag.
