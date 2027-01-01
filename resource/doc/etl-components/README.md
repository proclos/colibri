# ETL component reference

For people who build ETL projects: what each component is for and what its options mean.

| Document | Content |
|---|---|
| [`common.md`](common.md) | concepts and options shared by many components: references, variables, tree formats, alias maps, cache, row filters, load modes |
| [`connections.md`](connections.md) | where data comes from and goes to |
| [`extracts.md`](extracts.md) | reading and generating data |
| [`transforms.md`](transforms.md) | reshaping data |
| [`functions.md`](functions.md) | computing columns inside a transform |
| [`loads.md`](loads.md) | writing data |
| [`jobs.md`](jobs.md) | running loads and jobs, the project type, the script APIs |

A component without a mark has been run with this version of colibri. Components not run with it yet are marked
**untested**, and their section says what is missing; options and components that are about to go are marked
**outdated**; **default** is the type a component of the group has when it names none
([`common.md` §10](common.md#10-marks-used-in-this-reference)).

## All components

### connections

| Type | Marks |
|---|---|
| [`BinaryFile`](connections.md#binaryfile) |  |
| [`ColibriDrill`](connections.md#colibridrill) |  |
| [`ColibriModel`](connections.md#colibrimodel) |  |
| [`Db2`](connections.md#db2) | untested |
| [`Directory`](connections.md#directory) |  |
| [`ExcelFile`](connections.md#excelfile) |  |
| [`File`](connections.md#file) | default |
| [`GenericDB`](connections.md#genericdb) |  |
| [`GoogleAnalytics`](connections.md#googleanalytics) |  |
| [`H2`](connections.md#h2) |  |
| [`H2Memory`](connections.md#h2memory) |  |
| [`Hsqldb`](connections.md#hsqldb) |  |
| [`Ingres`](connections.md#ingres) | untested |
| [`Jedox`](connections.md#jedox) | deprecated |
| [`JsonFile`](connections.md#jsonfile) |  |
| [`Ldap`](connections.md#ldap) |  |
| [`Lucanet`](connections.md#lucanet) |  |
| [`MariaDB`](connections.md#mariadb) |  |
| [`Maxdb`](connections.md#maxdb) | untested |
| [`MQ`](connections.md#mq) |  |
| [`Mysql`](connections.md#mysql) |  |
| [`OData`](connections.md#odata) |  |
| [`Olap`](connections.md#olap) |  |
| [`OlapXmla`](connections.md#olapxmla) |  |
| [`Oracle`](connections.md#oracle) | untested |
| [`Palo`](connections.md#palo) |  |
| [`Postgresql`](connections.md#postgresql) |  |
| [`QvxFile`](connections.md#qvxfile) |  |
| [`SAPED`](connections.md#saped) | inactive |
| [`Soap`](connections.md#soap) |  |
| [`Sqlite`](connections.md#sqlite) |  |
| [`Sqlserver`](connections.md#sqlserver) |  |
| [`Syslog`](connections.md#syslog) |  |
| [`XmlFile`](connections.md#xmlfile) |  |

### extracts

| Type | Marks |
|---|---|
| [`Calendar`](extracts.md#calendar) |  |
| [`ConstantTable`](extracts.md#constanttable) |  |
| [`ConstantTree`](extracts.md#constanttree) | deprecated |
| [`Count`](extracts.md#count) |  |
| [`Cube`](extracts.md#cube) |  |
| [`CubeSlice`](extracts.md#cubeslice) |  |
| [`CubeView`](extracts.md#cubeview) |  |
| [`Dimension`](extracts.md#dimension) |  |
| [`Excel`](extracts.md#excel) |  |
| [`File`](extracts.md#file) | default |
| [`GoogleAnalytics`](extracts.md#googleanalytics) |  |
| [`Json`](extracts.md#json) |  |
| [`JsonTree`](extracts.md#jsontree) |  |
| [`Ldap`](extracts.md#ldap) |  |
| [`Metadata`](extracts.md#metadata) |  |
| [`Relational`](extracts.md#relational) |  |
| [`RelationalTable`](extracts.md#relationaltable) |  |
| [`Stream`](extracts.md#stream) |  |
| [`Tree`](extracts.md#tree) |  |
| [`Xml`](extracts.md#xml) |  |
| [`XmlTree`](extracts.md#xmltree) |  |

### transforms

| Type | Marks |
|---|---|
| [`FieldList`](transforms.md#fieldlist) |  |
| [`FieldTransform`](transforms.md#fieldtransform) | default |
| [`RScript`](transforms.md#rscript) |  |
| [`SQLTransform`](transforms.md#sqltransform) |  |
| [`TableAggregation`](transforms.md#tableaggregation) |  |
| [`TableDenormalization`](transforms.md#tabledenormalization) |  |
| [`TableJoin`](transforms.md#tablejoin) |  |
| [`TableLoop`](transforms.md#tableloop) |  |
| [`TableNormalization`](transforms.md#tablenormalization) |  |
| [`TableUnion`](transforms.md#tableunion) |  |
| [`TableView`](transforms.md#tableview) |  |
| [`TreeFH`](transforms.md#treefh) |  |
| [`TreeJoin`](transforms.md#treejoin) |  |
| [`TreeLE`](transforms.md#treele) |  |
| [`TreeNC`](transforms.md#treenc) |  |
| [`TreeNodes`](transforms.md#treenodes) |  |
| [`TreePC`](transforms.md#treepc) |  |
| [`TreeView`](transforms.md#treeview) |  |
| [`TreeXSLT`](transforms.md#treexslt) |  |

### loads

| Type | Marks |
|---|---|
| [`Cube`](loads.md#cube) |  |
| [`Dimension`](loads.md#dimension) | default |
| [`Excel`](loads.md#excel) |  |
| [`ExcelMulti`](loads.md#excelmulti) |  |
| [`File`](loads.md#file) |  |
| [`Jasper`](loads.md#jasper) |  |
| [`Json`](loads.md#json) |  |
| [`Qvx`](loads.md#qvx) |  |
| [`Relational`](loads.md#relational) |  |
| [`RelationalSQL`](loads.md#relationalsql) |  |
| [`Stream`](loads.md#stream) |  |
| [`Xml`](loads.md#xml) |  |
| [`XmlTree`](loads.md#xmltree) |  |

### jobs

| Type | Marks |
|---|---|
| [`ExternalJob`](jobs.md#externaljob) |  |
| [`Groovy`](jobs.md#groovy) |  |
| [`Loop`](jobs.md#loop) |  |
| [`LoopParallel`](jobs.md#loopparallel) |  |
| [`Parallel`](jobs.md#parallel) |  |
| [`RemoteJob`](jobs.md#remotejob) |  |
| [`Standard`](jobs.md#standard) | default |
| [`SyncJob`](jobs.md#syncjob) |  |

### script APIs

| Type | Marks |
|---|---|
| [`DrillthroughAPI`](jobs.md#drillthroughapi-drill) |  |
| [`FilterAPI`](jobs.md#filterapi-api-in-filter-scripts) |  |
| [`FunctionAPI`](jobs.md#functionapi-api-in-function-scripts) |  |
| [`JobAPI`](jobs.md#jobapi-api-in-job-scripts) |  |
| [`OlapAPI`](jobs.md#olapapi-olap) |  |

### project

| Type | Marks |
|---|---|
| [`default`](jobs.md#default) | default |

### functions

| Type | Marks |
|---|---|
| [`Aggregation`](functions.md#aggregation) |  |
| [`Concatenation`](functions.md#concatenation) |  |
| [`DateDuration`](functions.md#dateduration) |  |
| [`DateFormat`](functions.md#dateformat) |  |
| [`Groovy`](functions.md#groovy) | default |
| [`Hash`](functions.md#hash) |  |
| [`Java`](functions.md#java) |  |
| [`LastNonEmpty`](functions.md#lastnonempty) |  |
| [`Lookup`](functions.md#lookup) |  |
| [`Map`](functions.md#map) |  |
| [`NumberFormat`](functions.md#numberformat) |  |
| [`OlapData`](functions.md#olapdata) |  |
| [`Previous`](functions.md#previous) |  |
| [`Random`](functions.md#random) |  |
| [`Replace`](functions.md#replace) |  |
| [`RowNumber`](functions.md#rownumber) |  |
| [`Selector`](functions.md#selector) |  |
| [`Split`](functions.md#split) |  |
| [`SubString`](functions.md#substring) |  |
| [`UpperLower`](functions.md#upperlower) |  |

## Numbers in texts

Where a text is read as a number (loads into numeric columns or cubes, numeric measures, functions), a single comma is the decimal separator: `1234,56` and
`1.234,56` are 1234.56, and `1,234` is 1.234. A text with a comma before a point, such as `1,234.56`, or with several commas is not a number, as nothing in
the data says in which language it is written: a load leaves the value or the row out with a warning. Convert such texts before, for example with a `Replace`
function that removes the commas. A number too large for a whole-number column is treated the same way.

## AI assistants

An AI assistant such as Claude can read this reference and work on your projects: describe them, check and preview
components, and, with the role etlmanager or etladmin, save and run them. How to connect it: the help page
[AI assistants](../kjub-help/ai-assistants.md#ai-etl).
