# Hummingsun: questions for an assistant

Questions to ask an AI assistant connected to colibri's KJUB MCP server (`/mcp/kjub`) about the Hummingsun sample.
They need more than one figure: a ranking with a rate, a month-by-month look, Actual against Budget, an average that is
not a sum. A good answer names the figures it found and says where an explanation is a guess.

| # | Question | What it checks |
|---|---|---|
| 1 | Which adviser brought the most orders in 2025, and how good is their margin? | Orders per adviser, `*Margin %` and `*Discount %` |
| 2 | What happened to heat-pump orders in 2024? | orders per month of one product family |
| 3 | Which federal state has grown fastest since 2022, and through which channel? | Region × Time × Channel |
| 4 | Which installation team takes the longest, and where is rework a problem? | `*Average lead time`, `*Rework rate %` per team |
| 5 | In which region do heat pumps bring in more than solar, and since when? | Product family × Region × Time |
| 6 | Why was revenue in 2024 so far below budget? | Actual against Budget, by product and month |
| 7 | How long did an installation take on average in 2025? | an average from Lead time days / Installations, never a sum of days |
| 8 | In which months are most solar systems installed, and when are most ordered? | Installations by month against Orders by month |
