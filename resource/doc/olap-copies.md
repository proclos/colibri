# Copies of OLAP databases

**Living document.** How an administrator takes an OLAP database from another installation and what happens to it
afterwards. The internals are in
[`colibriweb-architecture.md` §3.14](colibriweb-architecture.md#314-olap-database-transfer-olaptransfer), the settings in
[`deployment.md` §3](deployment.md#3-configuration).

An installation can show the numbers of another one without running its loads. The colibri subscription calls this
**Shared Cubes**; here and in the application they are called copies. The installation takes a **copy** of a database from the
**source** installation: same name, same contents, read-only. Views, dashboards and reports that use the name work
unchanged, and they show the source's numbers. A database that isn't a copy is an **own database**.

Copies need the embedded engine (colibri subscription) on **both** installations, the source and the one that takes the
copy. Elsewhere (the public edition's fluxolap server, Palo) the panel of §2 and the private/shareable switch are not
shown, the explorer shows "not shared (copies need the embedded engine)", and the transfer API answers 501.

## 1. Setting up

**On the source** nothing is needed: every normal own database can be copied unless it is private (§7).

**On the installation that takes the copies**, in its runtime configuration:

| Setting | Meaning |
|---|---|
| `colibri.olap.transfer.source.url` | the source's address. Blank: this installation takes no copies, and the panel below is not shown |
| `colibri.olap.transfer.source.name` | the name shown in the panel; blank: the source's host name |
| `colibri.olap.transfer.source.user` | the user that logs in at the source; it needs the role `viewadmin` there |
| `colibri.olap.transfer.source.password` | that user's password, from the environment variable `COLIBRI_OLAP_TRANSFER_PASSWORD` |
| `colibri.olap.transfer.cooldown` | how long after a check the next one may start (§4); default `1h` |

The login goes through this installation's own `quarkus.oidc.api.*` client, so both installations must use the same
Keycloak realm and client, and that client must allow direct access grants. Use a user of its own for this, with only these
two roles, and no personal account.

**The password on a server** belongs in the `.env` next to the compose file (mode 600), and the compose file must pass it on:

```yaml
    environment:
      COLIBRI_OLAP_TRANSFER_PASSWORD: ${COLIBRI_OLAP_TRANSFER_PASSWORD:-}
```

The template in `resource/admin/server-setup/` has this line; a compose file from before it needs it added. Then
`docker compose up -d colibri` recreates the container with it. Restarting isn't enough, as a container keeps the environment
it was created with. If the panel shows "Login for the source failed", check that the variable has arrived:
`docker exec colibri-colibri-1 sh -c 'test -n "$COLIBRI_OLAP_TRANSFER_PASSWORD" && echo set'`. On a development machine it is
in `colibriweb/.env`, which is never deployed.

## 2. Taking a copy

You need the admin permission; without it the buttons are disabled.

1. Open ETL → Admin → Olap, with nothing selected in the tree. The panel **Copies from** *source* is only shown then.
2. Press **show its databases**. The list isn't read by itself, as it is a call to the other installation. **read again**
   reads it anew.
3. Press **transfer** on the row of the database and confirm. Further ones can be pressed right away: they wait and run
   one after the other.
4. Watch the State column: *transferring*, then *current*. The table updates by itself.

The column **Here** tells what this installation has under that name:

| Here | Meaning |
|---|---|
| (empty) | nothing: the transfer creates the database |
| own database | a database of the same name. It is **backed up and then replaced** by the copy (§6). The prompt says so. |
| copy | it is already a copy: the button is **refresh now** |

A database of the same name doesn't prevent a transfer, and it never becomes a copy by itself. Setting up the source
copies nothing either: the first copy of a database always starts with **transfer**.

The source must be **settled**: no load into the database is running, and everything is saved, which happens at the end
of every ETL run. Otherwise the transfer fails with "try again later" and nothing changes here. The source exports one
database at a time, so a transfer can also fail while another installation is taking a copy; press **transfer** again.

## 3. What a copy can do

- **It can't be written.** This holds after a restart too. Do not use "allow writes again" on a copy: use **detach** (§6).
- **Loads skip it.** An ETL load into a copy does nothing and logs a warning, and the execution ends with warnings. The
  same projects can therefore run on every installation.
- **Drill-through asks the source.** The copy has no drill-through data of its own. The records come from the source, as
  they are there now: if the copy is older than the source, they can differ from its numbers. Without a reachable source
  there is no drill-through.
- **It isn't offered on.** Another installation can't take a copy of a copy.

## 4. A newer version at the source

No timer watches the source. A copy is checked when it is **read** (a View, a dashboard, the portal, the APIs) and the
last check is older than the cooldown, one hour by default. The check runs in the background, and the read doesn't wait
for it: it shows the copy as it is.

| The source has | What happens |
|---|---|
| nothing newer | the copy stays; the column **Checked** moves on |
| a newer version, settled | the copy is refreshed in the background. Reads started after it is done show the new data, so the read that caused the check still shows the old data. |
| a newer version, a load running | the copy stays; a read at least 5 minutes later checks again |
| no longer the database, or it is private | the copy stays as it is, state *no longer shared by the source*; no more checks |
| no answer | the copy stays; the error is in the log; the next check follows after the cooldown |

A copy that nobody reads is never checked. **current** therefore means that the last refresh worked, not that nothing
newer exists. Compare **Source time of the copy** with the source to be sure, or press **refresh now**, which takes the
source's version at once, without waiting for the cooldown.

A refresh doesn't make a backup: the copy has nothing that isn't at the source.

## 5. States

| State | Meaning | What to do |
|---|---|---|
| transferring | a transfer or refresh is running or waiting | wait |
| current | the last transfer or refresh worked | nothing |
| failed: *reason* | a refresh failed. The copy is unchanged. The next check after the cooldown tries again. | read the reason; **refresh now** |
| no longer shared by the source | the source answers that it doesn't offer the database: it is private there, or gone. These two can't be told apart. | ask at the source. When it is offered again, **read again** brings **refresh now** back. To keep it for good, **detach**. |

A failed **first** transfer leaves no copy: an own database of that name stays what it was. The row shows
*failed: reason* until the application restarts; the log keeps it.

## 6. Detach, and getting an own database back

**detach** makes a copy an own database. It is writable, loads run into it again, and it is no longer checked. Its contents
stay as they are, and nothing changes at the source. The row then shows *own database*, and **transfer** would back it up
and replace it again.

**The backup.** When a transfer replaces an own database, that database is written to a zip first, in this installation's
shared OLAP directory (the first path of `colibri.olap.shared`), named after the database with a timestamp, for example
`Sales1793374065357.zip`. The log names the file. Nothing removes it: delete it yourself when it is no longer needed.

**Going back to the own database:** press **detach**, select the database in the tree, and upload the zip with the
upload button of the database. Without detaching, the next refresh would overwrite it.

## 7. Keeping a database here

On the source, select the database and press **private**. It disappears from the list of other installations, and copies
that exist stay as they are (§4). **shareable** reverses this. The setting belongs to the installation; it isn't part of
project files.
