# KJUB help

KJUB is the part of Colibri in which you analyse data: you open **Views**, tables over a cube that you can
drill into, rearrange and filter, and **dashboards**, pages that combine several Views as charts, tables and
key figures.

Every panel that opens over a page and can be closed again has a help icon (**?**) at the left of the icons
in its title bar. Lists and the home page have one near their top right corner, a View and a dashboard next to
their export button; the icon opens the description of what you are looking at. This page explains the terms
the descriptions use.

| Page | Describes |
|---|---|
| [Home and lists](navigation.md) | the home page with your favourites; the lists of projects, Views and dashboards |
| [Project editor](project.md) | a project's connections, dimensions, Views and dashboards; creating a View; who may see what |
| [View editor](view.md) | reading a View, arranging its dimensions, its settings, drillthrough |
| [Dashboard editor](dashboard.md) | building a dashboard from Views: filters, widgets and their properties, publishing to the portal |
| [Dynamic elements](dynamic-elements.md) | calculated elements: periods, filters, hand-picked groups |
| [Attributes](attributes.md) | labels composed from an element's attributes |
| [Administration](admin.md) | users, groups and roles: who belongs where |
| [Access tokens](access-tokens.md) | personal keys with which programs such as a spreadsheet read your data |
| [AI assistants](ai-assistants.md) | connecting Claude Desktop, Claude Code, Open WebUI or Strata (local models), which then answer questions about your data |
| [Glossary and questions](glossary.md) | the terms, and answers to frequent questions |

## Core concepts

| Term | Meaning | Example |
|---|---|---|
| **Cube** | The data of one subject area. Every number in it is addressed by one element of each dimension. | ticket sales |
| **Dimension** | One aspect by which the data can be broken down. | event category, invoice date |
| **Element** | One value of a dimension. | "Concert", "2024" |
| **Hierarchy** | Elements that add up to parent elements, which add up further. | day → month → year |
| **Leaf element** | An element without children: the finest level of a dimension. | 15.03.2024 |
| **Consolidated element** | An element whose value is calculated from its children, normally their sum. | 2024, the sum of its months |
| **Cell** | One number of the cube, for one element of every dimension. | gross revenue of concerts in 2024 |
| **View** | A saved way of looking at a cube: which dimensions form the rows and columns, which filter the data. A View holds no data; opening it always reads the current numbers. | |
| **Project** | Groups Views and dashboards and decides who may see them. | |

**Drilling down** means opening a consolidated element to see its children: more detail, the same total.
**Drilling up** closes it again. Neither changes the data, only how much of it is shown.

## What you may do

What you see in a panel depends on your role.

- **Everyone with access to a View** can read it and rearrange it for themselves: move dimensions, select
  elements, drill, sort, export. Such changes last until you leave the View.
- **View managers and administrators** can also save a View, and they have the advanced settings of a
  dimension: the Manage area, in which dynamic elements and attributes are created. The descriptions mark
  these parts with **(manage)**.

If a control described here is missing on your screen, your role is the usual reason.

Menu labels can be configured per installation, so the descriptions name panels by what they do and by the
fixed labels on the panels themselves.
