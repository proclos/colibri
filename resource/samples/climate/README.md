# Climate: a colibri sample with real data

Where CO₂ comes from, and what it does to the atmosphere. Two cubes:

- **Emissions**: CO₂ emitted per country, year (1850 on) and source (coal, oil, gas, cement, flaring, other industry),
  in million tonnes. Countries add up to continents and the World; sources add up to all sources. Every total is a
  plain sum.
- **Atmosphere**: the monthly CO₂ concentration at Mauna Loa (ppm) and the global surface temperature anomaly
  (°C, against 1951–1980). These values do not add up: the month dimension's "Annual mean" averages the twelve
  months (each month with weight 1/12), and a sum over years means nothing.

`files/` holds the data as CSV files, `climate.xml` the ETL project that loads them (a project backup, with its
Views and guide). The quick start loads both on its first start.

## Sources and licences

The files are a snapshot made with the fetch script of the fluxolap examples
(`native/fluxolap/examples/sources/climate/fetch.py`, [fluxolap](https://github.com/vherolf/fluxolap)), of 2026-10-26.

| Data | By | Licence |
|---|---|---|
| CO₂ emissions by country and fuel: Global Carbon Budget, via the [Our World in Data CO₂ dataset](https://github.com/owid/co2-data) | Global Carbon Project; Our World in Data | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [Continents according to Our World in Data](https://ourworldindata.org/grapher/continents-according-to-our-world-in-data) | Our World in Data | CC BY 4.0 |
| [Monthly mean CO₂ at Mauna Loa](https://gml.noaa.gov/ccgg/trends/) | NOAA Global Monitoring Laboratory (Lan, Tans, Thoning) | free public use, citation requested |
| [GISS Surface Temperature Analysis (GISTEMP) v4](https://data.giss.nasa.gov/gistemp/) | GISTEMP Team, NASA Goddard Institute for Space Studies | free use, citation requested |

Whoever shows figures from this sample credits the sources above (CC BY 4.0). The files were reshaped into cube cells
and dimension hierarchies; the values are unchanged.
