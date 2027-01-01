# Climate: questions for an assistant

Questions to ask an AI assistant connected to colibri's KJUB MCP server (`/mcp/kjub`), with the answers the data
give (snapshot of October 2026). They check that the assistant finds the right cube, reads totals where they add up
and averages where they don't. Emissions are in million tonnes (Mt) CO₂.

| # | Question | Expected answer | What it checks |
|---|---|---|---|
| 1 | Which five countries emitted the most CO₂ in 2024? | China 12,289 Mt (31.8 %), United States 4,904, India 3,193, Russia 1,781, Japan 962 | a ranking over all countries, not over continents |
| 2 | And in total since 1850? | United States 434.7 Gt (23.6 %), China 285.1 Gt, Russia 122.8, Germany 94.9, United Kingdom 76.5 | Year `All years` as cumulative emissions |
| 3 | How has China's share of the world's emissions changed since 2000? | 14.3 % in 2000 (3,644 of 25,512 Mt), 31.8 % in 2024 (12,289 of 38,599 Mt) | two years, a share of World |
| 4 | Has Europe moved from coal to gas? | Coal fell from 2,998 Mt (1990) to 975 Mt (2024), −67 %; gas stayed level (1,751 → 1,739 Mt) | Source per year for a continent |
| 5 | What share of the world's emissions in 2024 came from coal? | 41 % (15,805 of 38,599 Mt); oil 32 %, gas 21 % | Source shares |
| 6 | What was the average temperature anomaly of the 1990s? | +0.39 °C against 1951–1980 (not 3.9: a sum of ten years) | `*1990s mean` with Month `Annual mean`, never a sum |
| 7 | How much did the CO₂ concentration rise from the 1960s to the 2020s? | from 320.3 ppm to 420.4 ppm (decade means), about +100 ppm | decade means of a level |
| 8 | How warm was 2024 compared with 2025? | 2024 +1.29 °C, 2025 +1.19 °C (annual means) | Month `Annual mean`, not the sum of the months |

Sources: Global Carbon Budget via Our World in Data (CC BY 4.0), NOAA GML Mauna Loa, NASA GISTEMP v4 (see
[README.md](README.md)).
