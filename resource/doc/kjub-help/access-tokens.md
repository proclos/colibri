# Access tokens

## Access tokens {#access-tokens}

An access token is a personal key with which a program reads OLAP data from Colibri in your name, for example the
Colibri connector of a spreadsheet. The program needs only the server's address and the key; you don't give it your
password.

You find your tokens in your account panel: click the user icon at the top right of any page. The section
**Access tokens** appears if you work with KJUB and your installation offers access tokens (they are switched off
unless the administrator turns them on).

**Creating a token.** Enter a name that tells you later where the key is used ("Calc laptop"), choose how long it
stays valid (30, 90 or 365 days) and click **create**. The key appears once, starting with `colibri_pat_`. Copy it
into the program now: Colibri doesn't keep it and can't show it again. If you lose it, revoke the token and create
a new one.

**What a token may do.** A program using your key sees exactly the data you see in KJUB: the same projects and
connections, the same restrictions of your groups, the same calculated elements, and your saved Views, which it can
show as they are. It can only read; it can't change
data, Views or settings. If your rights change, the key follows at your next sign-in to Colibri.

**The list** shows your tokens with their name, until when they are valid and when they were last used. Hover over
the name to see the beginning of the key, to tell keys apart.

**Revoking a token** (the **×** in its row) stops the key at once; programs using it get an error. Revoke a token
when you no longer use it, when a computer with the key is lost, or when you suspect someone else has it. An
administrator can revoke your tokens too.

**For administrators.** The administration page lists every user's tokens below the tags: user, name, when it was
created, until when it is valid, and when and from which address it was last used. The **×** revokes a token. A
deactivated user's tokens stop working by themselves, as do the tokens of a user who no longer works with KJUB.

**The LibreOffice connector.** Where your installation offers it, **LibreOffice (fluxolap.oxt)** below the token
form downloads the Colibri connector for LibreOffice Calc. Install it in LibreOffice with **Tools → Extension Manager → Add…**, pick the file and
restart LibreOffice. Calc then has a **fluxolap** menu. In **fluxolap → Connections…** click **New**, choose the
type **colibri**, enter a name and the address of your Colibri (the one in your browser, without the path), paste your
key (into the field or with **Paste**), click **Test** and **Save**. After that, **Insert saved View…** brings one of
your saved Views into the sheet, **Paste view…** builds a table from a cube, and formulas read single values; the
dialogs offer your saved connections in a list. The same file works on Windows, macOS and Linux. When a new version of Colibri comes out, download
and install the connector again.

**Treat a key like a password.** Don't put it into a document you share, an e-mail or a chat. Keys only work over an
encrypted connection (`https://`).
