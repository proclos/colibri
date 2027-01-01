package com.proclos.colibriweb.etl.documentation;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import org.jdom2.Element;

import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Variable;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Caller;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.EntryPoint;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.ExternalConnection;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.ExternalTarget;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Item;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Kind;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Section;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Start;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.TargetState;
import com.proclos.colibriweb.tags.Tags;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Collects a {@link ProjectDocumentation} from a project's entities (descriptions, tags, schedules, the active flag) and
 * the flow graphs of {@link Sources}. Inactive components are left out. External jobs are followed one level: each
 * distinct target (project and job, the project name resolved with the calling project's variables as the run resolves
 * it) once, with its project's and job's description and the job's flow graph.
 */
public class DocumentationBuilder {

    /** What the builder needs beyond the project's own entities; {@link EntitySources} in the application. */
    public interface Sources {

        /** The project of that exact name, or null. */
        Project project(String name);

        /** Whether the caller may read the project. */
        boolean readable(Project project);

        /**
         * The flow graph as SVG, nodes linking to {@code #<locator>}: a project's whole graph for a project locator, a
         * component's dependencies otherwise. Null when it cannot be drawn.
         */
        String graph(Project project, String locator);

        /** Locators of the project's components that don't validate. */
        List<String> invalidComponents(Project project);

        /** Every active external job of every active project, with its target as written. */
        List<ExternalCall> externalCalls();
    }

    /**
     * An external job: its project and name, the target project and job as written in its XML, and its project's
     * variable defaults when the target project's name uses a variable (else null).
     */
    public record ExternalCall(String project, String job, String targetProject, String targetJob, Properties variables) {
    }

    /** Variable names whose value is not shown even when they are not encrypted. */
    private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(pass|pwd|secret|token|credential|authorization|(api|access|private)[-_. ]?key).*");
    private static final Pattern TAG = Pattern.compile("<[^>]{0,500}>");

    private final Sources sources;

    /** Whether something of this name (a variable, an option, a parameter) is taken for a secret: its value isn't shown. */
    public static boolean isSecretName(String name) {
        return name != null && SECRET_NAME.matcher(name).matches();
    }

    public DocumentationBuilder(Sources sources) {
        this.sources = sources;
    }

    public ProjectDocumentation build(Project project, String generatedBy, String installation) {
        List<ProjectDocumentation.Variable> variables = variables(project);
        Properties values = new Properties();
        for (Variable v : project.getVariables()) {
            if (v.getName() != null && v.getValue() != null) {
                values.setProperty(v.getName(), v.getValue());
            }
        }

        Map<String, List<Caller>> callers = callers(project.getName());
        List<Section> sections = new ArrayList<>();
        List<EntryPoint> entryPoints = new ArrayList<>();
        List<ExternalConnection> externalConnections = new ArrayList<>();
        Map<String, ExternalTarget> targets = new LinkedHashMap<>();
        for (Kind kind : Kind.values()) {
            List<Item> items = new ArrayList<>();
            for (Component c : active(components(project, kind))) {
                String detail = null;
                Element xml = xml(c);
                if (kind == Kind.connection && xml != null && "true".equals(xml.getAttributeValue("external"))) {
                    Element external = xml.getChild("external");
                    String targetProject = external != null ? resolve(external.getChildTextTrim("project"), values) : null;
                    String target = external != null && external.getChild("connection") != null ? external.getChild("connection").getAttributeValue("nameref") : null;
                    externalConnections.add(new ExternalConnection(c.getName(), targetProject, target));
                    detail = "Connection " + target + " of project " + targetProject;
                }
                if (kind == Kind.job) {
                    Job job = (Job) c;
                    EntryPoint entry = entryPoint(job, callers.getOrDefault(job.getName(), List.of()));
                    entryPoints.add(entry);
                    detail = startText(entry);
                    if ("ExternalJob".equals(c.getType()) && xml != null) {
                        ExternalTarget target = target(xml, values, c.getName(), targets);
                        if (target != null) {
                            detail += "; runs job " + target.job() + " of project " + target.project();
                        }
                    }
                }
                items.add(new Item(c.getLocator().toString(), c.getName(), c.getType(), plain(c.getDescription()), Tags.parse(c.getTags()), detail));
            }
            sections.add(new Section(kind, items));
        }
        entryPoints.sort(Comparator.comparing((EntryPoint e) -> e.start()).thenComparing(EntryPoint::job, String.CASE_INSENSITIVE_ORDER));

        String graph = sources.graph(project, project.getName());
        return new ProjectDocumentation(project.getName(), plain(project.getDescription()), Tags.parse(project.getTags()),
                !Boolean.FALSE.equals(project.getActive()), project.getCreator() != null ? project.getCreator().getDisplayName() : null,
                project.getContactPerson(), project.getContactOnError(), ZonedDateTime.now(),
                generatedBy, installation, variables, entryPoints, externalConnections, sections, graph, new ArrayList<>(targets.values()),
                sources.invalidComponents(project));
    }

    /** Adds the external job's target to targets (once per target, with every caller) and returns it; null without one. */
    private ExternalTarget target(Element xml, Properties values, String caller, Map<String, ExternalTarget> targets) {
        String written = xml.getChildTextTrim("project");
        String job = targetJob(xml);
        if (written == null || written.isEmpty() || job == null) {
            return null;
        }
        String resolved = resolve(written, values);
        String key = resolved + "." + job;
        ExternalTarget known = targets.get(key);
        if (known != null) {
            known.callers().add(caller);
            return known;
        }
        List<String> callers = new ArrayList<>();
        callers.add(caller);
        String unresolved = resolved.contains("${") ? written : null;
        ExternalTarget target;
        Project other = unresolved == null ? sources.project(resolved) : null;
        if (other == null) {
            target = new ExternalTarget(resolved, job, unresolved, TargetState.notFound, null, null, null, callers);
        } else if (!sources.readable(other)) {
            target = new ExternalTarget(resolved, job, null, TargetState.noAccess, null, null, null, callers);
        } else {
            Component targetJob = other.getJobs().stream().filter(j -> job != null && job.equals(j.getName())).findFirst().orElse(null);
            String graph = targetJob != null ? sources.graph(other, targetJob.getLocator().toString()) : null;
            target = new ExternalTarget(resolved, job, null, targetJob == null ? TargetState.notFound : TargetState.shown, plain(other.getDescription()),
                    targetJob != null ? plain(targetJob.getDescription()) : null, graph, callers);
        }
        targets.put(key, target);
        return target;
    }

    private static List<ProjectDocumentation.Variable> variables(Project project) {
        List<ProjectDocumentation.Variable> result = new ArrayList<>();
        String prefix = NamingUtil.hiddenInternalPrefix();
        for (Variable v : project.getVariables()) {
            if (v.getName() == null || Boolean.FALSE.equals(v.getActive())) {
                continue;
            }
            boolean encrypted = v.getName().startsWith(prefix);
            String name = encrypted ? v.getName().substring(prefix.length()) : v.getName();
            boolean hidden = encrypted || isSecretName(name);
            result.add(new ProjectDocumentation.Variable(name, hidden ? null : v.getValue(), plain(v.getComment()), hidden));
        }
        result.sort(Comparator.comparing(ProjectDocumentation.Variable::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    static EntryPoint entryPoint(Job job, List<Caller> calledFrom) {
        if (Boolean.TRUE.equals(job.getIsService())) {
            return new EntryPoint(job.getName(), Start.service, null, calledFrom);
        }
        if (!Boolean.TRUE.equals(job.getIsManual()) && job.getInterval() != null) {
            String cron = job.getInterval().getName();
            String label = job.getInterval().getDescription();
            return new EntryPoint(job.getName(), Start.scheduled, label != null && !label.isBlank() && !label.equals(cron) ? cron + " (" + label + ")" : cron,
                    calledFrom);
        }
        return new EntryPoint(job.getName(), Start.manual, null, calledFrom);
    }

    /**
     * The external jobs that run a job of this project, per job name: each call's target project resolved with its own
     * project's variable defaults, as its run resolves it when nothing sets them otherwise; a call whose target keeps an
     * unresolved variable is left out. Sorted by project and job.
     */
    private Map<String, List<Caller>> callers(String projectName) {
        Map<String, List<Caller>> result = new HashMap<>();
        for (ExternalCall call : sources.externalCalls()) {
            if (call.targetProject() == null || call.targetJob() == null) {
                continue;
            }
            String target = call.variables() != null ? resolve(call.targetProject(), call.variables()) : call.targetProject();
            if (projectName.equals(target)) {
                result.computeIfAbsent(call.targetJob(), k -> new ArrayList<>()).add(new Caller(call.project(), call.job()));
            }
        }
        Comparator<Caller> order = Comparator.comparing(Caller::project, String.CASE_INSENSITIVE_ORDER).thenComparing(Caller::job, String.CASE_INSENSITIVE_ORDER);
        result.values().forEach(list -> list.sort(order));
        return result;
    }

    /** The job an external job runs: its {@code execution} element, directly or within {@code executions}. */
    static String targetJob(Element xml) {
        Element execution = xml.getChild("execution");
        if (execution == null && xml.getChild("executions") != null) {
            execution = xml.getChild("executions").getChild("execution");
        }
        return execution != null ? execution.getAttributeValue("nameref") : null;
    }

    static String startText(EntryPoint entry) {
        return switch (entry.start()) {
        case service -> "Runs as a service";
        case scheduled -> "Scheduled: " + entry.schedule();
        case manual -> "Runs when started";
        };
    }

    private static List<? extends Component> components(Project project, Kind kind) {
        return switch (kind) {
        case connection -> project.getConnections();
        case extract -> project.getExtracts();
        case transform -> project.getTransforms();
        case load -> project.getLoads();
        case job -> project.getJobs();
        };
    }

    private static List<Component> active(List<? extends Component> components) {
        List<Component> result = new ArrayList<>();
        for (Component c : components) {
            if (c.isExportable()) {
                result.add(c);
            }
        }
        result.sort(Comparator.comparing(Component::getName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static Element xml(Component c) {
        try {
            return c.getComponentXML() != null ? XMLUtil.stringTojdom(c.getComponentXML()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The text with the project's variables replaced; as written where one of them is missing. */
    static String resolve(String text, Properties values) {
        if (text == null) {
            return null;
        }
        try {
            return new ConfigResolver().resolve(text, values);
        } catch (Exception e) {
            return text;
        }
    }

    /** A description as plain text: HTML of the old editor reduced to its text, blank as null. */
    static String plain(String text) {
        if (text == null) {
            return null;
        }
        String result = text;
        if (TAG.matcher(result).find()) {
            result = TAG.matcher(result.replaceAll("(?i)<br\\s*/?>|</p>", "\n")).replaceAll("");
            result = result.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
        }
        result = result.strip();
        return result.isEmpty() ? null : result;
    }
}
