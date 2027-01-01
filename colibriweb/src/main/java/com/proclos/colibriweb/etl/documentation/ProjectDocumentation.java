package com.proclos.colibriweb.etl.documentation;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * What the documentation of an ETL project shows, collected by {@link DocumentationBuilder} and rendered by
 * {@link DocumentationHtml} (and from that HTML by {@link DocumentationPdf}). Only names, descriptions and structure:
 * no credentials, no script or SQL text. See {@code resource/doc-internal/plans/etl-project-documentation.md}.
 */
public record ProjectDocumentation(String name, String description, List<String> tags, boolean active, String owner, String responsible,
        String mail, ZonedDateTime generatedAt, String generatedBy, String installation, List<Variable> variables,
        List<EntryPoint> entryPoints, List<ExternalConnection> externalConnections, List<Section> sections, String graph,
        List<ExternalTarget> externalTargets, List<String> invalidComponents) {

    /** The component kinds in the order of the document, with their headings and locator scopes. */
    public enum Kind {
        connection("Connections", "connections"), extract("Extracts", "extracts"), transform("Transforms", "transforms"), load("Loads",
                "loads"), job("Jobs", "jobs");

        public final String heading;
        public final String scope;

        Kind(String heading, String scope) {
            this.heading = heading;
            this.scope = scope;
        }
    }

    /** A project variable; a hidden one (encrypted, or named like a password) is shown without its value. */
    public record Variable(String name, String defaultValue, String comment, boolean hidden) {
    }

    /** How a job starts by itself, or that it only runs when started. */
    public enum Start {
        service, scheduled, manual
    }

    /**
     * A job of the project and how it starts: a service, on a schedule (cron and its label), or only when started; and
     * the external jobs of other projects (or of this one) that run it.
     */
    public record EntryPoint(String job, Start start, String schedule, List<Caller> calledFrom) {
    }

    /** An external job that runs a job of this project: its project and name. */
    public record Caller(String project, String job) {
    }

    /** A connection of the project that is another project's connection. */
    public record ExternalConnection(String connection, String project, String target) {
    }

    /** The components of one kind, alphabetical, active only. */
    public record Section(Kind kind, List<Item> items) {
    }

    /**
     * One component: its locator (also the anchor its graph nodes link to), implementation type, description, tags and
     * a line of detail (a job's start, an external job's or connection's target).
     */
    public record Item(String locator, String name, String type, String description, List<String> tags, String detail) {
    }

    /** Whether the target of an external job could be shown. */
    public enum TargetState {
        shown, notFound, noAccess
    }

    /**
     * A distinct target of the project's external jobs (one level deep): the target project and job as the run resolves
     * them (unresolved: the name as written, when the project's variables don't resolve it), their descriptions and the
     * target job's flow graph, and the calling jobs of this project.
     */
    public record ExternalTarget(String project, String job, String unresolved, TargetState state, String projectDescription,
            String jobDescription, String graph, List<String> callers) {

        public String key() {
            return project + "." + job;
        }
    }
}
