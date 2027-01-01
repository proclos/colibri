package com.proclos.colibriweb.rest.etl.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The JSON bodies of the ETL REST API ({@code /api/etl}). Empty fields are left out. */
public final class EtlPayloads {

    private EtlPayloads() {
    }

    @Schema(name = "EtlStatusDetails", description = "The server's state, for callers with the role etladmin.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class StatusDetails extends com.proclos.colibriweb.rest.ApiStatus {
        public Integer runningExecutions;
        public Boolean autosaving;
        public Boolean validating;
        public String logLevel;
        @Schema(description = "Scheduled jobs and services run (colibri.etl.cron.enabled); false on a copy of another installation")
        public Boolean scheduledJobs;
        public Long freeMemory;
        public Long totalMemory;
        public Long maxMemory;
        public Integer processors;
        public List<String> datastores;
        @Schema(description = "What the System page of ETL → Admin shows: versions, uptime, memory, CPU, executions, the OLAP engine")
        public SystemInfo system;
        @Schema(description = "Users with an open web session, the latest login first")
        public List<ActiveUser> activeUsers;
        @Schema(description = "The start-up data migrations (colibri.system.migration) on this database")
        public Migrations migrations;
    }

    @Schema(name = "EtlSystemInfo", description = "One reading of the System page; a value that can't be read is left out.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SystemInfo {
        @Schema(description = "Application version, as in the public status")
        public String version;
        @Schema(description = "The build (git commit) and its time")
        public String build;
        public String buildTime;
        public Instant started;
        public Long uptimeSeconds;
        public String javaVersion;
        public Integer processors;
        public Long heapUsed;
        public Long heapMax;
        @Schema(description = "The process's resident memory (heap, native memory of the embedded OLAP engine and the rest)")
        public Long processRss;
        public Integer threads;
        @Schema(description = "The process's CPU load in percent")
        public Integer cpuPercent;
        public Integer runningExecutions;
        public Integer queuedExecutions;
        public Integer cpuPoolActive;
        public Integer cpuPoolSize;
        @Schema(description = "The default OLAP connection's engine: \"fluxolap (embedded)\", \"fluxolap server\" or \"Palo server\"")
        public String olapEngine;
        public Integer olapDatabases;
        public Integer olapLoaded;
        /** The embedded engine's licence (licence.state, licence.holder, licence.subscriptionEnd, licence.leaseEnd, licence.features, ...); empty without the embedded driver. */
        public java.util.Map<String, String> olapLicence;
        /** Drop-in OLAP drivers not loaded, each "<file>: <reason>". */
        public java.util.List<String> olapDriversRejected;
    }

    @Schema(name = "EtlActiveUser", description = "A user with open web sessions.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ActiveUser {
        public String name;
        public Integer sessions;
        public java.util.Date latestLogin;
    }

    @Schema(name = "EtlMigrations", description = "The listed migrations: recorded, not run yet (or stopped by a failure before them), "
            + "and listed but not part of this build (the private part's, in a public build).")
    public static class Migrations {
        public List<String> listed;
        public List<String> applied;
        public List<String> pending;
        public List<String> notInBuild;
    }

    @Schema(name = "EtlComponentType", description = "A type of component of a scope, with its XML schema and parameters.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ComponentType {
        public String scope;
        public String type;
        public String caption;
        public String className;
        @Schema(description = "Whether the component delivers a tree (hierarchical data).")
        public Boolean tree;
        public List<String> allowedConnectionTypes;
        public Map<String, String> parameters;
        @Schema(description = "The XML schema of the component's configuration.")
        public String schema;
        @Schema(description = "One type by name only: its XML as an outline, every option with its meaning")
        public String outline;
    }

    @Schema(name = "EtlExecutionStatus", description = "A status an execution can have.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ExecutionStatus {
        public int code;
        public String name;

        public ExecutionStatus() {
        }

        public ExecutionStatus(int code, String name) {
            this.code = code;
            this.name = name;
        }
    }

    @Schema(name = "EtlExecution", description = "An execution of a component: a job, load, extract, transform or connection test, or a data read.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Execution {
        public Long id;
        public String project;
        @Schema(description = "connections, extracts, transforms, loads or jobs")
        public String scope;
        public String name;
        @Schema(description = "STANDARD (a run), DATA, METADATA, TEST, OUTPUTS ...")
        public String executionType;
        public String status;
        public Integer statusCode;
        @Schema(description = "Whether the execution has ended (successfully or not).")
        public boolean finished;
        public Integer errors;
        public Integer warnings;
        public Instant started;
        public Instant stopped;
        public String user;
        public String firstError;
        @Schema(description = "The data of a data read, metadata or outputs execution (CSV or XML), when requested.")
        public String data;
        public List<Column> columns;
    }

    @Schema(name = "EtlColumn", description = "An output column of a component.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Column {
        public String name;
        public int position;
        public String type;
        public String originalName;
    }

    @Schema(name = "EtlNewExecution", description = "Body of POST /executions: the component (locator, or project, scope and name), variables, and whether to start and wait.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class NewExecution {
        @Schema(description = "project.scope.name; instead of project, scope and name")
        public String locator;
        public String project;
        public String scope;
        public String name;
        public Map<String, String> variables;
        @Schema(description = "Start it at once (default true); false only creates it, to be started by POST /executions/{id}/run.")
        public Boolean start;
        @Schema(description = "Wait until it has ended (default false); 202 if it has not ended within timeout.")
        public Boolean wait;
        @Schema(description = "Seconds to wait at most (default 60, at most 3600).")
        public Integer timeout;
    }

    @Schema(name = "EtlLogEntry", description = "A message of an execution's log.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LogEntry {
        public Long id;
        public Instant time;
        public String level;
        public String locator;
        public String message;
    }

    @Schema(name = "EtlExecutionDetail", description = "What one component did in an execution: rows, calls, runtime.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ExecutionDetail {
        public String locator;
        public String scope;
        public String type;
        @Schema(description = "Runtime in milliseconds.")
        public Double runtime;
        public Long inputRows;
        public Long outputRows;
        public Integer inputCalls;
        public Integer outputCalls;
    }

    @Schema(name = "EtlComponent", description = "A component of a project: connection, extract, transform, load or job. xml only when a single one is read.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Component {
        @Schema(description = "The component's id in this installation; the same as the id of the editor page")
        public Long id;
        @Schema(description = "The address of the component's editor in the web UI, relative to the application, e.g. /ETL/extract/edit.xhtml?id=31303")
        public String editor;
        public String project;
        public String scope;
        public String name;
        @Schema(description = "The component type, e.g. File, Olap, Standard.")
        public String type;
        public String description;
        public String tags;
        public Boolean active;
        public Instant created;
        public Instant modified;
        public String modifiedBy;
        @Schema(description = "The version (changes with every save): give it back on PUT/PATCH (field version or If-Match) to be refused with 409 when the component was changed meanwhile")
        public Integer version;
        public String xml;
    }

    @Schema(name = "EtlComponentChange", description = "Body of PATCH: description, tags, active; a field left out keeps its value.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ComponentChange {
        @Schema(description = "The version read; 409 when the component has another one now")
        public Integer version;
        public String description;
        public String tags;
        public Boolean active;
    }

    @Schema(name = "EtlXml", description = "A component's XML in a JSON body (or send it as application/xml).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Xml {
        @Schema(description = "The version read; 409 when the component has another one now")
        public Integer version;
        public String xml;
    }

    @Schema(name = "EtlRename", description = "The new name; updateReferences also changes the references of the direct dependents.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Rename {
        public String newName;
        public boolean updateReferences;
    }

    @Schema(name = "EtlCopy", description = "The name of the copy; project: another project to copy into (default: the same).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Copy {
        public String newName;
        public String project;
    }

    @Schema(name = "EtlRenameResult", description = "The renamed component and how many dependents had their references updated.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RenameResult {
        public Component component;
        public int referencesUpdated;
    }

    @Schema(name = "EtlDependency", description = "A component and the components it depends on directly (or that depend on it, for dependents).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Dependency {
        public String component;
        public List<String> components;

        public Dependency() {
        }

        public Dependency(String component, List<String> components) {
            this.component = component;
            this.components = components;
        }
    }

    @Schema(name = "EtlHistoryEntry", description = "An earlier version of a component (the last ten are kept).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class HistoryEntry {
        public Long id;
        public Instant saved;
        public String savedBy;
        public String xml;
        @Schema(description = "The difference to the current version.")
        public String diff;
    }

    @Schema(name = "EtlAdhocDataRequest", description = "A data read of a component that is not stored: either its XML (an extract or a transform), or "
            + "connection and query (a relational extract); the fields of a data read besides.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AdhocDataRequest extends DataRequest {
        @Schema(description = "The XML of an extract or transform, as stored in a project (its name is replaced). It may refer to the project's connections and sources.")
        public String xml;
        @Schema(description = "With query instead of xml: the name of one of the project's connections (a relational one)")
        public String connection;
        @Schema(description = "With connection: one SQL statement that only reads (select, with, values, show, describe)")
        public String query;
    }

    @Schema(name = "EtlDataRequest", description = "A data read: lines (default 100), offset, filter, count only, view (tree format), format csv, xml or json, variables.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DataRequest {
        public Integer lines;
        public Integer offset;
        public DataFilter filter;
        public Boolean count;
        public String view;
        public String format;
        public Map<String, String> variables;
        @Schema(description = "Seconds to wait at most (default 60); 202 with the execution if it takes longer.")
        public Integer timeout;
    }

    @Schema(name = "EtlDataFilter", description = "Conditions on columns, combined by type and or or, as in the filter of a view transform.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DataFilter {
        public String type;
        public List<DataFilterCondition> conditions;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DataFilterCondition {
        public String column;
        @Schema(description = "accept or deny")
        public String type;
        @Schema(description = "like (regular expression), equal, between, ...")
        public String operator;
        public String value;
        public Boolean ignoreCase;
    }

    @Schema(name = "EtlData", description = "The result of a data read: the execution, and the data as text (csv, xml) or as rows (json).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Data {
        public Execution execution;
        public String format;
        public String data;
        public List<String> header;
        public List<List<String>> rows;
        @Schema(description = "Rows returned (not for a count-only read)")
        public Integer count;
        @Schema(description = "lines cut the read short: more rows existed")
        public Boolean truncated;
    }

    @Schema(name = "EtlRunRequest", description = "Variables, a view (tree format) and a timeout, for metadata, outputs and test.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RunRequest {
        public Map<String, String> variables;
        public Map<String, String> settings;
        public String view;
        public Integer timeout;
    }

    @Schema(name = "EtlProject", description = "A project: its data and how many components of each scope it has.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Project {
        public Long id;
        @Schema(description = "The version (changes with every save): give it back on PUT (field version or If-Match) to be refused with 409 when the "
                + "project was changed meanwhile; left out, the change is made regardless.")
        public Integer version;
        public String name;
        public String description;
        @Schema(description = "The guide for AI models (Markdown): what the project's data mean beyond names and types; served by the KJUB MCP server with the project's cubes.")
        public String guide;
        public String tags;
        public String contactPerson;
        @Schema(description = "Who is told by mail when an execution of the project fails.")
        public String contactOnError;
        public Boolean active;
        @Schema(description = "Whether it has ETL components (besides OLAP connections); false for a new, empty project.")
        public Boolean etl;
        public Map<String, Integer> components;
        public Instant created;
        public Instant modified;
        public String modifiedBy;
        @Schema(description = "The address of the project's page in the web UI, relative to the application, e.g. /ETL/project/edit.xhtml?id=1201")
        public String editor;
        @Schema(description = "Restore only: who sees what changed (viewer groups added or removed per project, dashboard and view; groups of the file missing here)")
        public List<String> accessChanges;
        @Schema(description = "Restore only, schedules=guarded: the new jobs made manual although the file runs them by itself, each as 'job: how the file runs it'; marked on the job until cleared (PUT …/jobs/{name}/schedule)")
        public List<String> pendingClearances;
    }

    @Schema(name = "EtlProjectRestore", description = "The result of restoring a project file with several projects: one entry per project, in the file's order.")
    public static class ProjectRestore {
        public List<RestoredProject> projects;
        @Schema(description = "How many of them failed; the others are restored")
        public int failed;
    }

    @Schema(name = "EtlRestoredProject", description = "One project of a restore.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RestoredProject {
        public String name;
        @Schema(description = "created, replaced or failed")
        public String status;
        @Schema(description = "Why it failed")
        public String error;
        @Schema(description = "As for the restore of one project")
        public List<String> accessChanges;
        @Schema(description = "As for the restore of one project")
        public List<String> pendingClearances;
    }

    @Schema(name = "EtlNewProject", description = "A new project's name and data; for PUT the data, a field left out keeps its value.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class NewProject {
        @Schema(description = "On PUT: the version read; 409 when the project has another one now")
        public Integer version;
        public String name;
        public String description;
        @Schema(description = "The guide for AI models (Markdown); empty removes it")
        public String guide;
        public String tags;
        public String contactPerson;
        public String contactOnError;
        public Boolean active;
    }

    @Schema(name = "EtlSchedule", description = "A job interval: a cron expression (Quartz syntax, with seconds), e.g. 0 0 3 * * ? for 3 o'clock every day.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Schedule {
        public Long id;
        public String cron;
        public String label;
        public String description;
        public Boolean active;
        @Schema(description = "Read-only: the jobs that use it, as locators.")
        public List<String> jobs;
    }

    @Schema(name = "EtlJobSchedule", description = "When a job runs by itself: its interval (by id, or by cron, created when missing), manual (never started automatically) and service.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class JobSchedule {
        public Long scheduleId;
        public String cron;
        @Schema(description = "With cron: the label of an interval created for it (default: the cron).")
        public String label;
        public Boolean manual;
        public Boolean service;
        @Schema(description = "Read-only: whether the job is scheduled on this server now (a service: whether it runs or waits for its rerun).")
        public Boolean scheduled;
        @Schema(description = "Read-only: an import made the job manual although its file runs it by itself; any PUT clears it.")
        public Boolean pendingClearance;
    }

    @Schema(name = "EtlProjectVariable", description = "A variable of a project: name, value (left out for hidden ones, _#…), comment.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ProjectVariable {
        public String name;
        public String value;
        public String comment;
        @Schema(description = "Named _#…: its value is not shown")
        public Boolean hidden;
    }

    @Schema(name = "EtlGroupFile", description = "A file of a group (portal downloads, views' export templates); group empty = a file without group.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GroupFile {
        public Long id;
        public String group;
        public String fileName;
        public Long size;
        public Instant modified;
        @Schema(description = "Read-only: the views that use the file as export template, as project/view")
        public List<String> templateOf;
    }

    @Schema(name = "EtlUserData", description = "A user's own data: settings and favourites, by username. Ids are written as names (project, "
            + "dashboard, group) so that the data fits another installation.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserData {
        public String username;
        public List<UserSetting> settings;
        public List<UserFavourite> favourites;
    }

    @Schema(name = "EtlUserSetting", description = "key and value; a dashboard filter's key names its dashboard (dashboardProject, dashboard) "
            + "instead of the id, the portal's default group (Producer-Default-Producer) its group by name (valueGroup).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserSetting {
        public String key;
        public String value;
        public String dashboardProject;
        public String dashboard;
        public String valueGroup;
    }

    @Schema(name = "EtlUserFavourite", description = "kind (the list it is marked in: Project, View, Dashboard, Job, …), the object by project and name "
            + "(a project: name only), type and sortOrder as stored.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserFavourite {
        public String kind;
        public String project;
        public String name;
        public Integer componentType;
        public Integer type;
        public Integer sortOrder;
    }

    @Schema(name = "EtlUserDataResult", description = "What an import of user data did; unresolved = settings and favourites whose object this "
            + "installation doesn't have (left out).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserDataResult {
        public int users;
        public int createdUsers;
        public int settings;
        public int favourites;
        public List<String> unresolved;
    }

    @Schema(name = "EtlVariable", description = "A global variable. The value of an encrypted one is never returned.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Variable {
        public Long id;
        public String name;
        public String value;
        public Boolean encrypted;
        public String label;
        public String description;
        public Boolean active;
    }

    @Schema(name = "EtlFile", description = "A file in the server's data directory, by its path relative to it.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class File {
        public String path;
        public long size;
        public Instant modified;
    }

    @Schema(name = "EtlDatastore", description = "A datastore: where a component persists its data (persistence, drillthrough).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Datastore {
        public Long id;
        public String key;
        public String locator;
        public String project;
        public String connector;
        public String schema;
        public String table;
        public Instant created;
        public Instant modified;
    }

    @Schema(name = "EtlDrillthrough", description = "Conditions on the datastore's columns (names with their values and lengths) and how many lines (0: all).")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Drillthrough {
        public List<String> names;
        public List<String> values;
        public List<Integer> lengths;
        public Integer lines;
    }

    @Schema(name = "EtlReconcileRequest", description = "How to compare a cube load's source with its cube; everything optional.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ReconcileRequest {
        @Schema(description = "A dimension of the cube to compare per element, besides the measure")
        public String by;
        @Schema(description = "Variables for the source's read (needs the manage permission)")
        public Map<String, String> variables;
        @Schema(description = "Rows to read from the source and from the cube (default and at most 5,000,000)")
        public Integer maxRows;
        @Schema(description = "Seconds per read (default 300, at most 600)")
        public Integer timeout;
        @Schema(description = "Groups to list (default 1000, at most 10,000; 0: only the counts and totals)")
        public Integer groups;
    }

    @Schema(name = "EtlReconciliation")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Reconciliation {
        public String cube;
        @Schema(description = "The dimensions of the groups: the MEASURE dimension, if the cube has one, and by; empty: one group, the total")
        public List<String> groupedBy;
        @Schema(description = "Every group of the source has the same sum in the cube")
        public boolean agrees;
        @Schema(description = "Both sides were read to their end: else agrees and the sums are of the rows read")
        public boolean complete;
        public ReconciledRead source;
        @Schema(description = "The cube's base cells; total: in the source's groups")
        public ReconciledRead cells;
        @Schema(description = "Number of groups that differ")
        public int differing;
        public int agreeing;
        @Schema(description = "Number of groups the source doesn't have (other loads, older data)")
        public int onlyInCube;
        public java.math.BigDecimal onlyInCubeTotal;
        @Schema(description = "Those that differ (largest difference first), those only in the cube, those that agree")
        public List<ReconciledGroup> groups;
        @Schema(description = "There are more groups than listed")
        public boolean truncated;
    }

    @Schema(name = "EtlReconciledRead")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ReconciledRead {
        public int rows;
        public java.math.BigDecimal total;
        public boolean complete;
        @Schema(description = "Why it is not complete")
        public String stoppedBy;
        public Long execution;
    }

    @Schema(name = "EtlReconciledGroup")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ReconciledGroup {
        @Schema(description = "dimension -> element, as the source and the cube name it")
        public Map<String, String> elements;
        @Schema(description = "Missing: not in the source")
        public java.math.BigDecimal source;
        @Schema(description = "Missing: not in the cube")
        public java.math.BigDecimal cube;
        @Schema(description = "cube - source")
        public java.math.BigDecimal difference;
    }

    @Schema(name = "EtlProfileRequest", description = "What to profile and how much; everything optional for a stored component.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ProfileRequest {
        @Schema(description = "adhoc/profile: an extract or transform")
        public String xml;
        @Schema(description = "adhoc/profile, with query: a relational connection of the project")
        public String connection;
        @Schema(description = "adhoc/profile: one statement that only reads")
        public String query;
        @Schema(description = "Needs the manage permission")
        public Map<String, String> variables;
        @Schema(description = "Default and at most 100,000")
        public Integer maxRows;
        @Schema(description = "Seconds until the read stops (default 60, at most 300): what was read until then counts")
        public Integer timeout;
        @Schema(description = "Every value of columns with up to this many (default and at most 50)")
        public Integer allValuesUpTo;
        @Schema(description = "The most frequent values of columns with up to this many (default and at most 1000)")
        public Integer topValuesUpTo;
    }

    @Schema(name = "EtlProfile")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Profile {
        public long rows;
        @Schema(description = "Every row was read")
        public boolean complete;
        public List<ProfiledColumn> columns;
        public List<ColumnDependency> dependencies;
        public Long execution;
        @Schema(description = "The result as text (Markdown), as the MCP server answers it")
        public String report;
    }

    @Schema(name = "EtlProfiledColumn")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ProfiledColumn {
        public String name;
        @Schema(description = "number, date, date and time, text (with a remark), empty")
        public String type;
        public long empty;
        @Schema(description = "Missing: more than 10,000")
        public Integer distinct;
        @Schema(description = "Numbers and dates")
        public String min;
        public String max;
        public java.math.BigDecimal sum;
        public Integer minLength;
        public Integer maxLength;
        @Schema(description = "Value to rows, the most frequent first; missing for a column with many values")
        public Map<String, Long> values;
        @Schema(description = "values lists every value")
        public Boolean allValues;
    }

    @Schema(name = "EtlColumnDependency", description = "Each value of from has one value of to.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ColumnDependency {
        @Schema(description = "parent (to is a level above from), oneToOne, mostly (with exceptions)")
        public String kind;
        public String from;
        public String to;
        @Schema(description = "Values of from with several values of to")
        public int exceptions;
    }

    @Schema(name = "EtlLoadCheckRequest", description = "Everything optional for a stored load.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LoadCheckRequest {
        @Schema(description = "adhoc/check: the Cube load")
        public String xml;
        @Schema(description = "An extract or transform to read instead of the load's source (needs the manage permission)")
        public String sourceXml;
        @Schema(description = "Needs the manage permission")
        public Map<String, String> variables;
        @Schema(description = "Default and at most 1,000,000")
        public Integer maxRows;
        @Schema(description = "Seconds until the read stops (default 120, at most 600)")
        public Integer timeout;
    }

    @Schema(name = "EtlLoadCheck")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LoadCheck {
        public String cube;
        @Schema(description = "No problems found")
        public boolean ok;
        @Schema(description = "Every row was read")
        public boolean complete;
        public List<String> problems;
        public List<String> notes;
        public long rows;
        @Schema(description = "Distinct coordinates; missing: too many to count")
        public Long cells;
        @Schema(description = "Sum of the value column")
        public java.math.BigDecimal total;
        public List<CheckedColumn> columns;
        public Long execution;
        @Schema(description = "The result as text (Markdown), as the MCP server answers it")
        public String report;
    }

    @Schema(name = "EtlCheckedColumn")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CheckedColumn {
        public String column;
        public String dimension;
        @Schema(description = "The database has the dimension")
        public boolean exists;
        @Schema(description = "Distinct values")
        public Integer values;
        @Schema(description = "No elements of the dimension")
        public CheckedValues unknown;
        @Schema(description = "Consolidated elements")
        public CheckedValues consolidated;
        @Schema(description = "Differ from an element only in upper and lower case")
        public CheckedValues caseOnly;
        @Schema(description = "With unknown: base elements of the dimension")
        public List<String> baseExamples;
    }

    @Schema(name = "EtlCheckedValues")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CheckedValues {
        @Schema(description = "Distinct values")
        public int count;
        public long rows;
        public List<String> examples;
    }

    @Schema(name = "EtlJobCheckResult")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class JobCheckResult {
        public String job;
        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean exists;
        public boolean ok;
        public List<String> problems;
        public List<String> notes;
        public String schedule;
        @Schema(description = "The result as text (Markdown), as the MCP server answers it")
        public String report;
    }

    @Schema(name = "EtlOlapDatabase")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class OlapDatabase {
        @Schema(description = "The project's connections to it")
        public List<String> connections;
        public String type;
        public String database;
        @Schema(description = "false: a dimension load creates it")
        public boolean exists;
        @Schema(description = "Why it could not be read")
        public String error;
        public List<OlapCube> cubes;
        public List<OlapDimension> dimensions;
    }

    @Schema(name = "EtlOlapCube")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class OlapCube {
        public String name;
        @Schema(description = "In the order of a cell's coordinates")
        public List<String> dimensions;
    }

    @Schema(name = "EtlOlapDimension")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class OlapDimension {
        public String name;
        @Schema(description = "MEASURE, TIME, ...; missing for a normal one")
        public String type;
        public int elements;
        public int baseElements;
        public int levels;
        @Schema(description = "Elements without a parent")
        public int topCount;
        @Schema(description = "The first five of them")
        public List<String> tops;
        public List<String> attributes;
    }

    @Schema(name = "EtlConnectionMetadata")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ConnectionMetadata {
        public String type;
        @Schema(description = "Selector to the filters it takes")
        public Map<String, List<String>> selectors;
    }

    @Schema(name = "EtlExecutionProgress")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ExecutionProgress {
        public Execution execution;
        @Schema(description = "Milliseconds")
        public long runtime;
        @Schema(description = "Median of the last 5 runs without errors, milliseconds")
        public Long usualRuntime;
        public Long lastGoodExecution;
        public long errors;
        public long warnings;
        public long infos;
        @Schema(description = "The step that wrote the last message")
        public String runningNow;
        public int loadsDone;
        @Schema(description = "Missing where a script or a loop decides")
        public Integer loadsPlanned;
        @Schema(description = "New warnings and errors, at most 20")
        public List<LogEntry> messages;
        @Schema(description = "How many there are")
        public long newMessages;
        @Schema(description = "Give it back as after in the next call")
        public long after;
        @Schema(description = "The result as text (Markdown), as the MCP server answers it")
        public String report;
    }

    @Schema(name = "EtlLogAnalysisResult")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LogAnalysisResult {
        public Execution execution;
        @Schema(description = "Messages read")
        public int messages;
        @Schema(description = "false: the log is longer than the 200,000 messages read")
        public boolean complete;
        @Schema(description = "The last run without errors")
        public Long comparedWith;
        @Schema(description = "Errors first, then the most frequent")
        public List<LogGroup> groups;
        @Schema(description = "Patterns only the run compared with has")
        public List<LogGroup> gone;
        @Schema(description = "The result as text (Markdown), as the MCP server answers it")
        public String report;
    }

    @Schema(name = "EtlLogGroup", description = "Messages of one pattern.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LogGroup {
        public String level;
        public String pattern;
        public long count;
        public Instant first;
        public Instant last;
        public List<String> components;
        public List<String> examples;
        @Schema(description = "In the run compared with")
        public Long countBefore;
        @Schema(description = "new, more, fewer or same against the run compared with")
        public String change;
    }

    @Schema(name = "EtlStepsChange")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class StepsChange {
        public Integer version;
        @Schema(description = "\"load Sales\", \"job Dimensions\"")
        public List<String> add;
        @Schema(description = "A step of the job, or start; left out: the end")
        public String after;
        public List<String> remove;
    }
}
