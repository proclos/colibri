# AI assistants

## AI assistants {#ai-assistants}

An AI assistant such as Claude can answer questions about your data in Colibri: "How did sales develop last month?",
"Which ten customers bought the most this year?", "What does this measure count?". It doesn't guess the figures: it
reads them from Colibri while it answers, through Colibri's **MCP server** (MCP, the Model Context Protocol, is the
standard way AI assistants connect to other programs).

This page describes how to connect four assistants: **Claude Desktop**, **Claude Code**, **Open WebUI** and **Strata**,
which runs a model on your own computer. Other assistants that support MCP servers with a login work the same way. ETL
designers connect the same way to a second server for ETL projects ([For ETL designers](#ai-etl)).

### What the assistant can do {#ai-what}

The assistant works in your name and sees exactly what you see in KJUB: the same projects and connections, the same
restrictions of your groups, your saved Views. It can:

- list the cubes you may read, and describe a cube: its dimensions, measures, totals, units, how current the data are;
- find elements by name and read values of a cube, including rankings (the top or bottom elements below an element);
- read the [attributes](attributes.md) of elements, also composite attributes as a View shows them;
- list and run your saved Views as KJUB shows them, show a View's layout, and try out a View before it is saved;
- read the notes the designers of a project wrote for it (what elements mean, which measures to use), and this help;
- with the role viewmanager or viewadmin: **create and change Views**, **dynamic elements** (for one View or for
  every View of a dimension) and **composite attributes**, and **undo** what it changed: each save
  names a change id, by which the assistant takes the change back. You can do it yourself too, under
  [Recent changes](navigation.md#recent-changes), where its changes are marked AI;
- with the role planner or viewadmin, where the installation has planning: **plan** like in a View's
  [planning](view.md#view-planning): write numbers of an open plan version (also totals, spread onto their parts, or
  like last year's figures), copy a version (for example this year's actual figures plus 5 % as next year's plan), and
  show a number's history. Its writes are not saved until you tell it to save them, and it takes them all back when you
  ask it to undo; meanwhile nobody else can write that version. A copy is saved at once. It writes only numbers you
  may see, and a total only when you may see all of its parts.
- **build and change dashboards**: create one, add Views and widgets, change a widget (title, chart type, a selection
  table, texts when there is no data), arrange them, set the filter bar, remove a widget or a View, copy a dashboard,
  and check what every widget shows. Each change raises the dashboard's version: a dashboard you have open in the
  editor then is not saved over it; reload it first. Who sees a dashboard, and its portal page, you set in KJUB. It
  doesn't delete dashboards (except one it created itself and you ask it to undo).

It saves only when you ask for it, and shows you a preview first. A View it creates is visible as the project's
settings say; who else may see it you set in KJUB. It doesn't delete Views, dynamic elements or composite attributes
(except one it created itself and you ask it to undo), and it can't change data other than plan versions.

The assistant answers better the more the designers have described: a project's description and guide, element
meanings, Views with formats. Where something isn't described, it reads the names and may guess; it is asked to say
when an explanation is its own guess and not in the data.

**Check important figures.** An assistant can choose the wrong total, the wrong period or the wrong measure. Ask it
which elements it used, and compare important figures with a View.

**Your data goes to the assistant's provider.** What the assistant reads from Colibri is sent to the AI model it
uses: to the provider of a cloud model (for Claude, Anthropic), or to the model your organisation runs itself. Follow
your organisation's rules on which data may be used with which assistant.

### For ETL designers {#ai-etl}

If you build ETL projects, your assistant can also work on them, through a second server at the address of your
Colibri followed by `/mcp/etl`. Connect it the same way as below, with that address (and another name, e.g.
`colibri-etl`). There the assistant can:

- list your projects, describe one (its jobs, variables and components) and show a component's settings;
- look up component types and the [component reference](../etl-components/README.md);
- check a component before it is saved and show the first rows an extract or transform delivers, without writing
  anything;
- show executions with their log;
- with the role etlmanager or etladmin: **save components**, set the project's **variables** (for example the one
  per column a Loop job needs), **undo** a change and **run** components.

**Designing a cube.** The assistant can start from the data: it reads which tables, columns and keys a
connection offers, profiles the data (types, ranges, how many different values, which columns form levels of
a hierarchy) and proposes the cubes, dimensions and measures before it builds anything. Your assistant may
offer this as the prompt "Design a cube from a project's data". The profile sends the assistant summaries, not
rows: the values themselves only for columns with few values (up to 50, or the 10 most frequent of up to
1,000), since those become the elements of dimensions; of other columns only their length and pattern. Once
you agree with a proposal, the assistant can store it as the project's guide, which the assistant in KJUB
then reads with the project's cubes. Averages and ratios are not stored in a cube: the assistant proposes their
parts as measures (for example a count of employees) and names the [dynamic elements](dynamic-elements.md#dynamic-elements)
with a formula that compute them; you create those in KJUB.

**Loading a cube.** Once the dimensions are built, the assistant can write the steps that fill the cube (your
prompt "Build the load of a cube"). Before anything is saved, it checks the load without writing: which values aren't
elements of a dimension yet, whether a date has the wrong format, whether the cube would be recreated. After a run it
compares the totals of the source with the cube's, per measure and, if you like, per year.

**Running and watching.** The assistant starts a job when you ask and follows it: how long it has been running,
how many infos, warnings and errors so far, which step runs now, and whether that is usual compared with earlier
runs without errors. It can stop executions you started yourself; executions of others and scheduled runs are
stopped in the ETL web interface. After a run it analyses the log: messages of the same kind are counted together
(a thousand "element not found" are one finding with examples), the slowest steps, what came before an error, and
what is new compared with the last good run.

**The job.** The assistant builds the project's `default` job, which runs the project: a sub-job for the dimensions,
one per cube, one step after the other. Before you save it, it checks the order (dimensions before the cubes that use
them, dimensions of other projects called first) and lists loads that no job runs. On your request it schedules
the job, for example every night; it never makes a job a service.

A save replaces the component at once; there is no draft. The component's previous version stays in its history (the
last ten versions are kept), from which the ETL editor restores them. Within the same conversation you can ask the
assistant to undo its changes: it restores the version before its last change and shows you what changed, removes a
component or variable it created, and goes further back each time you ask. Without being told which, it
undoes only what you changed through an AI assistant, and not after someone else changed the component. Each save names a change id (a number),
by which the assistant takes exactly that change back, newest first, also in another conversation or another assistant.
You find the same changes under **Recent changes** (the clock in the page header of the ETL), marked AI, and can compare and undo them there.
They are kept for 30 days. The assistant is told to
save only what you asked for and to run components only when you ask; your assistant also asks you before it uses a
tool that changes something, unless you allowed it for good. Passwords and other secrets in a component's settings are never shown to the assistant: it sees `(hidden)`, and
the stored value is kept when it saves; secret (hidden) variables are set in the ETL editor only. The assistant deletes
only a component it created for you (one that turned out not to be needed); deleting other components, renaming
components and variables and changing projects stay in the ETL editor.

**Start from a project with its connections.** The connections to databases, files and services, with their
addresses and passwords, are set up in the ETL editor; the assistant then builds extracts, transforms, loads and jobs
on them. The only connections it may create or change are OLAP connections of your Colibri (you name the database:
the assistant asks for it and warns you when other connections already use it) and the drill-through connection. It
also can't enter passwords or other secrets, nor change remote and sync jobs.

### What you need {#ai-needs}

Ask your administrator for:

- whether the MCP server is switched on for your Colibri (it is off unless the administrator turns it on);
- the server's address: the address of your Colibri followed by `/mcp/kjub`, e.g. `https://colibri.example.com/mcp/kjub`
  (for ETL projects `/mcp/etl`);
- the **client id** to log in with (often `colibri-mcp`);
- for Claude Code: whether your account is allowed to stay logged in (see [Claude Code](#ai-claude-code)).

You log in with the same account as for Colibri's APIs. On most installations that is your normal Colibri login.

### Claude Desktop {#ai-claude-desktop}

Claude Desktop starts a small bridge program on your computer, `mcp-remote`, which logs you in to Colibri and passes
the assistant's requests on. It needs **Node.js** (version 18 or newer, from nodejs.org) installed.

**1. Log in once in a terminal.** Replace the address and the client id with yours:

```sh
npx -y mcp-remote https://colibri.example.com/mcp/kjub 3334 --static-oauth-client-info '{"client_id":"colibri-mcp"}'
```

A browser window opens with Colibri's login page. Log in; when the terminal says it is connected, stop it with
Ctrl+C. The login is kept in the folder `.mcp-auth` in your home folder, so Claude Desktop doesn't need to ask again.
(Claude Desktop also logs in by itself, but it gives the bridge only a minute: a slow first login can start over and
over.)

On Windows, use the same command in PowerShell with the JSON written as `'{\"client_id\":\"colibri-mcp\"}'`.

**2. Add the server to Claude Desktop.** Quit Claude Desktop completely (it keeps running in the system tray or the
menu bar; quit it from there). Open its configuration file through **Settings → Developer → Edit Config**, or
directly:

| System | File |
|---|---|
| Windows | `%APPDATA%\Claude\claude_desktop_config.json` |
| macOS | `~/Library/Application Support/Claude/claude_desktop_config.json` |
| Linux | `~/.config/Claude/claude_desktop_config.json` |

Add an entry under `mcpServers`, with the same address, port and client id as in step 1:

```json
{
  "mcpServers": {
    "colibri": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "https://colibri.example.com/mcp/kjub", "3334",
               "--static-oauth-client-info", "{\"client_id\":\"colibri-mcp\"}"]
    }
  }
}
```

The file may already hold other settings of the app. Add `mcpServers` next to them, inside the outer braces; if an
`mcpServers` entry exists already, add `colibri` inside it. The file must stay valid JSON.

On **macOS**, an app started from the Dock doesn't find `npx`. Give its full path as `command` (with Homebrew:
`/opt/homebrew/bin/npx`, or what `which npx` prints in a terminal) and add, next to `args`:

```json
      "env": { "PATH": "/opt/homebrew/bin:/usr/bin:/bin" }
```

**3. Start Claude Desktop** and open a new chat. The tools of `colibri` appear in the chat's tool menu. Ask a
question about your data; Claude asks before it uses a tool for the first time, and you can allow it once or always.

The server entry works in Claude Desktop's **Chat**. Its Code sessions read the configuration of Claude Code instead
(next section); don't set up the same bridge in both, or they compete for the port.

### Claude Code {#ai-claude-code}

Claude Code, in the terminal or in an editor such as VS Code, connects to Colibri directly and logs you in itself. It
doesn't need Node.js or a bridge.

Claude Code asks to stay logged in, so your account needs the right to do that (in Keycloak, the role
`offline_access`). Without it the login seems to succeed in the browser, but Claude Code stays unauthenticated. Ask
your administrator to give you the role first.

**1. Add the server**, with your address and client id:

```sh
claude mcp add --transport http --client-id colibri-mcp --callback-port 33418 colibri https://colibri.example.com/mcp/kjub
```

This adds it for the project folder you are in; add `-s user` to have it in every project. The callback port
(here 33418) is where the browser returns after the login; any free port works.

**2. Log in.** In a Claude Code session, type `/mcp`, choose `colibri` and then **Authenticate**. A browser window
opens with Colibri's login page; log in and confirm what the page asks you to allow. `/mcp` then shows the server
as connected. Log in through `/mcp` inside a session; the terminal command `claude mcp login` doesn't work with
Colibri yet.

**Claude Code on another computer.** If Claude Code runs on a remote machine (for example through VS Code's Remote
SSH) and your browser on your own computer, forward the callback port from your computer to the remote machine, with
the same number on both sides (in VS Code: the **Ports** panel), before you log in.

### Open WebUI {#ai-open-webui}

Open WebUI is a chat application in the browser that your organisation runs itself, often with its own AI models.
There, the administrator of Open WebUI adds Colibri as a tool once for everybody; you don't configure anything
yourself.

1. In a chat, turn on the Colibri tool (in the tool menu of the message field), or choose a model your
   administrator has prepared with it.
2. The first time, Open WebUI asks you to connect the tool: you log in on Colibri's login page with **your own**
   Colibri account. From then on the assistant reads Colibri as you, with your rights, not as the person who set up
   the tool.

Small models do better with clear questions: name the subject, the period and the measure ("Revenue by country in
2025"). If the assistant asks you where the data is instead of looking, tell it to look in Colibri.

### Strata {#ai-strata}

[Strata](https://github.com/Niko1221/Strata) runs an AI model on your own computer. With a local model, what the
assistant reads from Colibri isn't sent to a cloud provider. Tested with the Strata app on a Mac; the names of the
screens can differ between versions. Strata uses the same bridge as Claude Desktop, `mcp-remote`, and needs
**Node.js** too.

**1. Log in once in a terminal**, with your address and client id:

```sh
npx -y mcp-remote https://colibri.example.com/mcp/kjub 3336 --static-oauth-client-info '{"client_id":"colibri-mcp"}'
```

Log in in the browser window; when the terminal says it is connected, stop it with Ctrl+C.

**2. Add the server to your model.** In Strata, open **Models**, turn on **Expert mode**, open the settings of your
model and choose **Engine settings**, then the tab **MCP tools**. Expand **Advanced JSON** and enter:

```json
{
  "colibri": {
    "command": "/opt/homebrew/bin/npx",
    "args": ["-y", "mcp-remote", "https://colibri.example.com/mcp/kjub", "3336",
             "--static-oauth-client-info", "{\"client_id\":\"colibri-mcp\"}"],
    "env": { "PATH": "/opt/homebrew/bin:/usr/bin:/bin" }
  }
}
```

The paths are those of a Mac with Homebrew; `which npx` in a terminal prints yours. If the field already holds other
servers, add `colibri` next to them.

**3. Save the settings and load the model again.** In a new chat, turn on **Tools** near the message field.

For ETL projects, do the same with the address `…/mcp/etl`, another name (`colibri-etl`) and another port (3337).

- **Let it ask first.** In Strata's mode **Ask first**, you confirm each use of a Colibri tool. In its mode **Auto**
  the assistant also saves and runs without asking.
- **If the first answer takes long:** a local model reads the descriptions of all its tools first. Switch off the
  tools you don't need under **Settings → Tools**, and connect only the Colibri server you use.

### Asking good questions {#ai-questions}

- Start broad if you don't know the data: "Which cubes can I read?", "What does the cube Sales contain?".
- Say the period and the measure you mean; ask which total the assistant used ("all customers or only one region?").
- Ask for the elements behind a figure, so that you can open the same numbers in a View.
- "How current is this data?" is answered from the cube itself.

### When it doesn't work {#ai-problems}

| What you see | What to do |
|---|---|
| "The MCP servers are switched off on this installation" | The administrator has not turned the server on. |
| "User … may not use KJUB" | Your account has no KJUB role; ask your administrator. |
| "… has no ETL role", or saving and running "needs the role etlmanager or etladmin" | Your account lacks that ETL role; ask your administrator. |
| The assistant lists no cubes, or fewer than KJUB shows | Your account in the login has fewer groups than in KJUB; ask your administrator. |
| Claude Code: the browser shows the login as successful, but the server stays unauthenticated | Your account lacks the role `offline_access`. |
| Claude Desktop: the browser login opens again and again | Log in once in a terminal (step 1 above), then start Claude Desktop again. |
| Claude Desktop: "Another instance is running the sign-in" | A bridge from an earlier start is still running. Quit Claude Desktop, end the `mcp-remote` processes (or restart the computer), delete the folder `.mcp-auth` in your home folder and log in again. |
| Claude Desktop shows no Colibri tools at all | The configuration file is not valid JSON, or `npx` wasn't found (macOS: step 2). Claude Desktop's logs show the reason: Settings → Developer, or the files `mcp*.log` in its log folder. |
| The login page says "Invalid parameter: redirect_uri" or "invalid_scope" | The client id or the server's Keycloak setup doesn't match; tell your administrator the message. |
