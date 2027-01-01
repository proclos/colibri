# Glossary and questions

## Glossary {#glossary}

| Term | Meaning |
|---|---|
| **ABC analysis** | Elements sorted by a figure and split into classes by their share of the total: A the largest, making up the first 80 %, then B and C. See [Ranking](dynamic-elements.md#type-ranking). |
| **Attribute** | A further property of an element next to its name, for example a city or a date. See [Attributes](attributes.md). |
| **Cell** | One number of a cube, for one element of every dimension. |
| **Composite attribute** | A label built from several attributes. Older material calls it a synthetic attribute. See [Attributes](attributes.md). |
| **Consolidated element** | An element whose value is calculated from its children. |
| **Cube** | The data of one subject area. |
| **Dashboard** | A page that combines several Views as charts, tables and key figures. Listed as "Analytics". |
| **Dimension** | One aspect by which the data can be broken down. |
| **Drilling down, drilling up** | Opening a consolidated element to see its children, and closing it again. |
| **Drillthrough** | Showing the source records behind one number. See [Drillthrough](view.md#drillthrough). |
| **Dynamic element** | An element that is calculated when a View is opened, not stored. See [Dynamic elements](dynamic-elements.md). |
| **Element** | One value of a dimension. |
| **Favourite** | An item marked with the star; shown on the home page. |
| **Filter** | A dimension that restricts a View to one element without appearing in the table. |
| **Forecast** | The expected final total of a running period, calculated from how similar periods developed. See [Time Comparison](dynamic-elements.md#type-timecompare). |
| **Leaf element** | An element without children. |
| **Project** | Groups Views and dashboards and decides who may see them. |
| **Ranking** | A dynamic element whose members are chosen by a figure of the cube: ABC classes, the top N, a top share, a condition. See [Ranking](dynamic-elements.md#type-ranking). |
| **View** | A saved way of looking at a cube. See [View editor](view.md). |

## Frequent questions {#faq}

**Two of us see different numbers in the same View.**
Compare the elements selected in the FILTER dimensions first, in the
[Dimensions](view.md#view-dimensions) table. If they are the same, you probably have different access
rights to the data: an administrator can restrict which elements a group may see.

**An element I expect is missing.**
Either it is not among the selected elements of its dimension (open the
[dimension editor](view.md#view-dimension-editor)), or zero suppression hides it because it has no data for
the current filters ([View settings](view.md#view-settings)), or you may not see it.

**I opened an element and got thousands of rows.**
Close it again. Use a filter, or a dynamic element that groups the many elements, see
[Dynamic elements](dynamic-elements.md).

**The View shows "Query stopped".**
Reading its numbers took longer than the time limit. Narrow the selection, see the pitfalls of the
[View table](view.md#view-table). If the View is needed as it is, ask its owner or your administrator.

**An element shows a code instead of a name.**
It has no name in the data. This is common for intermediate levels of a hierarchy.

**I want only the ten largest.**
Create a dynamic element of the type [Ranking](dynamic-elements.md#type-ranking) with the method Top N and
the number 10; with a Rest it also shows all the others as one element. The same type makes ABC classes.

**My changes are gone.**
A View is saved only with its save icon. Changes made without saving, or without the right to save, last
until you leave the View. If you could have saved them, the browser asks before you leave.

**I cannot find a button the help describes.**
Parts marked **(manage)** are for View managers and administrators, see
[What you may do](README.md#what-you-may-do). Ask your administrator.
