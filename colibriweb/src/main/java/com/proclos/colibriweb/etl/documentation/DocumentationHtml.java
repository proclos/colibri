package com.proclos.colibriweb.etl.documentation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jdom2.Attribute;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Caller;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.EntryPoint;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.ExternalConnection;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.ExternalTarget;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Item;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Section;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Variable;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Renders a {@link ProjectDocumentation} as one self-contained XHTML document: styles inline, the flow graphs as inline
 * SVG whose nodes link to the components' sections. For the browser, large graphs sit in a scrollable frame with zoom
 * buttons; for the PDF ({@link DocumentationPdf}, {@code forPdf}) each graph gets a page of its own whose size follows the
 * graph ({@link GraphPage}) and there is no script. The text is English (2026-10-22).
 */
public class DocumentationHtml {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ENGLISH);
    private static final Pattern NUMBER = Pattern.compile("[0-9.]+");
    private static final Namespace XLINK = Namespace.getNamespace("xlink", "http://www.w3.org/1999/xlink");

    private final boolean forPdf;
    private final StringBuilder out = new StringBuilder(64 * 1024);
    private final List<String> pageRules = new ArrayList<>();
    private int graphs;

    private DocumentationHtml(boolean forPdf) {
        this.forPdf = forPdf;
    }

    /** The document for the browser. */
    public static String render(ProjectDocumentation doc) {
        return new DocumentationHtml(false).document(doc);
    }

    /** The document as the PDF renderer takes it. */
    static String renderForPdf(ProjectDocumentation doc) {
        return new DocumentationHtml(true).document(doc);
    }

    /** The id of a component's section: its locator, with characters an id can't hold replaced. */
    static String anchor(String locator) {
        return "c-" + locator.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private String document(ProjectDocumentation doc) {
        // the body first: the graphs it contains add the page rules the head needs
        bodyContent(doc);
        String body = out.toString();
        out.setLength(0);
        out.append("<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en\">\n<head>\n<meta charset=\"UTF-8\"/>\n");
        out.append("<title>").append(esc(doc.name())).append(" – ETL project documentation</title>\n");
        if (forPdf) {
            out.append("<bookmarks>").append(bookmarks(doc)).append("</bookmarks>\n");
        }
        out.append("<style>\n").append(resource("documentation.css"));
        for (String rule : pageRules) {
            out.append(rule).append('\n');
        }
        out.append("</style>\n</head>\n<body class=\"").append(forPdf ? "pdf" : "screen").append("\">\n");
        out.append(body);
        if (!forPdf) {
            out.append("<script>\n").append(resource("documentation.js")).append("</script>\n");
        }
        out.append("</body>\n</html>\n");
        return out.toString();
    }

    private void bodyContent(ProjectDocumentation doc) {
        title(doc);
        toc(doc);
        overview(doc);
        if (doc.graph() != null) {
            graph(doc.graph(), "Flow graph of project " + doc.name(), "flow-graph", "Flow graph");
        }
        components(doc);
        externalJobs(doc);
        appendix(doc);
    }

    private void title(ProjectDocumentation doc) {
        out.append("<header class=\"title\">\n<p class=\"kind\">ETL project</p>\n<h1>").append(esc(doc.name())).append("</h1>\n");
        if (doc.description() != null) {
            out.append("<div class=\"description\">").append(text(doc.description())).append("</div>\n");
        }
        out.append("<table class=\"facts\">\n");
        if (!doc.tags().isEmpty()) {
            row("Tags", tags(doc.tags()));
        }
        row("Active", doc.active() ? "yes" : "no (the project is inactive)");
        // the project editor's labels: the owner is the project's creator
        row("Owner", blank(doc.owner()) != null ? esc(doc.owner()) : "<span class=\"none\">none</span>");
        if (blank(doc.responsible()) != null) {
            row("Responsible", esc(doc.responsible()));
        }
        if (blank(doc.mail()) != null) {
            row("Mail", esc(doc.mail()));
        }
        row("Generated", esc(WHEN.format(doc.generatedAt())) + (doc.generatedBy() != null ? " by " + esc(doc.generatedBy()) : "")
                + (doc.installation() != null ? " on " + esc(doc.installation()) : ""));
        out.append("</table>\n");
        if (!forPdf) {
            // relative: the same path with the format, for the UI's path and the API's alike
            out.append("<p class=\"download\"><a href=\"?format=pdf\">Download as PDF</a></p>\n");
        }
        out.append("</header>\n");
    }

    private void toc(ProjectDocumentation doc) {
        out.append("<nav class=\"toc\">\n<h2>Contents</h2>\n<ol>\n");
        tocEntry("overview", "Overview");
        if (doc.graph() != null) {
            tocEntry("flow-graph", "Flow graph");
        }
        out.append("<li><a href=\"#components\">Components</a>\n<ol>\n");
        for (Section s : doc.sections()) {
            if (!s.items().isEmpty()) {
                tocEntry("kind-" + s.kind(), s.kind().heading + " (" + s.items().size() + ")");
            }
        }
        out.append("</ol></li>\n");
        if (!doc.externalTargets().isEmpty()) {
            tocEntry("external-jobs", "External jobs (" + doc.externalTargets().size() + ")");
        }
        tocEntry("appendix", "Appendix");
        out.append("</ol>\n</nav>\n");
    }

    private void tocEntry(String id, String label) {
        out.append("<li><a href=\"#").append(id).append("\">").append(esc(label)).append("</a></li>\n");
    }

    private String bookmarks(ProjectDocumentation doc) {
        StringBuilder b = new StringBuilder();
        b.append(bookmark("overview", "Overview", null));
        if (doc.graph() != null) {
            b.append(bookmark("flow-graph", "Flow graph", null));
        }
        StringBuilder kinds = new StringBuilder();
        for (Section s : doc.sections()) {
            if (!s.items().isEmpty()) {
                kinds.append(bookmark("kind-" + s.kind(), s.kind().heading, null));
            }
        }
        b.append(bookmark("components", "Components", kinds.toString()));
        if (!doc.externalTargets().isEmpty()) {
            StringBuilder targets = new StringBuilder();
            for (ExternalTarget t : doc.externalTargets()) {
                targets.append(bookmark(targetAnchor(t), t.key(), null));
            }
            b.append(bookmark("external-jobs", "External jobs", targets.toString()));
        }
        b.append(bookmark("appendix", "Appendix", null));
        return b.toString();
    }

    private static String bookmark(String id, String name, String children) {
        return "<bookmark name=\"" + esc(name) + "\" href=\"#" + id + "\">" + (children != null ? children : "") + "</bookmark>";
    }

    private void overview(ProjectDocumentation doc) {
        h(2, "overview", "Overview");
        h(3, null, "Entry points");
        if (doc.entryPoints().isEmpty()) {
            out.append("<p class=\"none\">The project has no jobs.</p>\n");
        } else {
            out.append("<table class=\"list\">\n<thead><tr><th>Job</th><th>Starts</th><th>Called from</th></tr></thead>\n<tbody>\n");
            for (EntryPoint e : doc.entryPoints()) {
                out.append("<tr><td>").append(link(doc.name() + ".jobs." + e.job(), e.job())).append("</td><td>")
                        .append(esc(DocumentationBuilder.startText(e))).append("</td><td>");
                List<String> callers = new ArrayList<>();
                for (Caller c : e.calledFrom()) {
                    callers.add(c.project().equals(doc.name()) ? link(doc.name() + ".jobs." + c.job(), c.job()) + " (this project)"
                            : esc(c.project()) + ": " + esc(c.job()));
                }
                out.append(String.join("<br/>", callers)).append("</td></tr>\n");
            }
            out.append("</tbody>\n</table>\n");
            out.append("<p class=\"note\">Called from: the external jobs that run the job, as project: external job. Active ones of active ")
                    .append("projects on this installation; a target written with a variable is resolved with its project's defaults. Calls ")
                    .append("from other installations (remote and sync jobs) are not known here.</p>\n");
        }

        h(3, null, "Variables");
        if (doc.variables().isEmpty()) {
            out.append("<p class=\"none\">The project has no variables.</p>\n");
        } else {
            out.append("<table class=\"list\">\n<thead><tr><th>Name</th><th>Default</th><th>Description</th></tr></thead>\n<tbody>\n");
            for (Variable v : doc.variables()) {
                out.append("<tr><td class=\"name\">").append(esc(v.name())).append("</td><td class=\"value\">")
                        .append(v.hidden() ? "<span class=\"none\">hidden</span>" : esc(v.defaultValue())).append("</td><td>")
                        .append(v.comment() != null ? text(v.comment()) : "").append("</td></tr>\n");
            }
            out.append("</tbody>\n</table>\n");
        }

        if (!doc.externalConnections().isEmpty()) {
            h(3, null, "External connections");
            out.append("<table class=\"list\">\n<thead><tr><th>Connection</th><th>Is the connection</th><th>Of project</th></tr></thead>\n<tbody>\n");
            for (ExternalConnection c : doc.externalConnections()) {
                out.append("<tr><td>").append(link(doc.name() + ".connections." + c.connection(), c.connection())).append("</td><td>")
                        .append(esc(c.target())).append("</td><td>").append(esc(c.project())).append("</td></tr>\n");
            }
            out.append("</tbody>\n</table>\n");
        }

        h(3, null, "Components per kind");
        out.append("<table class=\"list counts\">\n<tbody>\n");
        for (Section s : doc.sections()) {
            out.append("<tr><td>").append(s.kind().heading).append("</td><td class=\"number\">").append(s.items().size()).append("</td></tr>\n");
        }
        out.append("</tbody>\n</table>\n");
    }

    private void components(ProjectDocumentation doc) {
        h(2, "components", "Components");
        out.append("<p class=\"note\">Active components only, by kind and name.</p>\n");
        for (Section s : doc.sections()) {
            if (s.items().isEmpty()) {
                continue;
            }
            h(3, "kind-" + s.kind(), s.kind().heading);
            for (Item item : s.items()) {
                out.append("<div class=\"component ").append(s.kind()).append("\" id=\"").append(anchor(item.locator())).append("\">\n");
                out.append("<h4>").append(esc(item.name())).append(" <span class=\"type\">").append(esc(item.type())).append("</span></h4>\n");
                if (item.detail() != null) {
                    out.append("<p class=\"detail\">").append(esc(item.detail())).append("</p>\n");
                }
                if (!item.tags().isEmpty()) {
                    out.append("<p class=\"tags\">").append(tags(item.tags())).append("</p>\n");
                }
                out.append(item.description() != null ? "<div class=\"description\">" + text(item.description()) + "</div>\n"
                        : "<p class=\"none\">No description.</p>\n");
                out.append("</div>\n");
            }
        }
    }

    private void externalJobs(ProjectDocumentation doc) {
        if (doc.externalTargets().isEmpty()) {
            return;
        }
        h(2, "external-jobs", "External jobs");
        out.append("<p class=\"note\">The jobs of other projects that this project's external jobs run, each once.</p>\n");
        for (ExternalTarget t : doc.externalTargets()) {
            h(3, targetAnchor(t), "Job " + t.job() + " of project " + t.project());
            List<String> callers = new ArrayList<>();
            for (String caller : t.callers()) {
                callers.add(link(doc.name() + ".jobs." + caller, caller));
            }
            out.append("<p class=\"detail\">Run by ").append(String.join(", ", callers)).append(".</p>\n");
            switch (t.state()) {
            case noAccess -> out.append("<p class=\"none\">You may not read project ").append(esc(t.project())).append(".</p>\n");
            case notFound -> out.append("<p class=\"none\">")
                    .append(t.unresolved() != null ? "The project name " + esc(t.unresolved()) + " uses a variable the project does not define."
                            : "There is no such " + (t.projectDescription() == null && t.graph() == null ? "project or job." : "job."))
                    .append("</p>\n");
            case shown -> {
                h(4, null, "Project " + t.project());
                out.append(t.projectDescription() != null ? "<div class=\"description\">" + text(t.projectDescription()) + "</div>\n"
                        : "<p class=\"none\">No description.</p>\n");
                h(4, null, "Job " + t.job());
                out.append(t.jobDescription() != null ? "<div class=\"description\">" + text(t.jobDescription()) + "</div>\n"
                        : "<p class=\"none\">No description.</p>\n");
                if (t.graph() != null) {
                    graph(t.graph(), "Flow graph of job " + t.job() + " of project " + t.project(), null, null);
                }
            }
            }
        }
    }

    private void appendix(ProjectDocumentation doc) {
        h(2, "appendix", "Appendix");
        h(3, null, "Components that don't validate");
        if (doc.invalidComponents().isEmpty()) {
            out.append("<p class=\"none\">All components validate.</p>\n");
        } else {
            out.append("<ul>\n");
            for (String locator : doc.invalidComponents()) {
                out.append("<li>").append(esc(locator)).append("</li>\n");
            }
            out.append("</ul>\n<p class=\"note\">They are shown in red in the flow graph; the component editor's validation gives the reason.</p>\n");
        }
        h(3, null, "About this document");
        out.append("<p>Generated from the project's configuration on request. It shows names, descriptions and structure only: no credentials, ")
                .append("no values of hidden variables, no script or SQL text. Inactive components are left out. ")
                .append("The descriptions are those of the project, its components and variables, as their authors wrote them.</p>\n");
    }

    /**
     * A graph: in the browser in a zoomable frame; in the PDF on a page of its own, sized after the graph, with the
     * heading (if any) on that page.
     */
    private void graph(String svg, String caption, String headingId, String heading) {
        Element root = svg(svg);
        if (heading != null && !forPdf) {
            h(2, headingId, heading);
        }
        if (root == null) {
            if (heading != null && forPdf) {
                h(2, headingId, heading);
            }
            out.append("<p class=\"none\">The flow graph could not be drawn.</p>\n");
            return;
        }
        double width = number(root.getAttributeValue("width"));
        double height = number(root.getAttributeValue("height"));
        if (root.getAttribute("viewBox") == null && width > 0 && height > 0) {
            root.setAttribute("viewBox", "0 0 " + fmt(width) + " " + fmt(height));
        }
        String markup = new XMLOutputter(Format.getRawFormat().setOmitDeclaration(true)).outputString(root);
        int n = ++graphs;
        if (forPdf) {
            GraphPage page = GraphPage.of(width, height);
            pageRules.add(page.rule("graph" + n));
            root.setAttribute("width", fmt(width * page.scale()) + "px");
            root.setAttribute("height", fmt(height * page.scale()) + "px");
            markup = new XMLOutputter(Format.getRawFormat().setOmitDeclaration(true)).outputString(root);
            out.append("<div class=\"graph-page\" style=\"page: graph").append(n).append("; width: ").append(fmt(page.contentWidthMm())).append("mm;\">\n");
            if (heading != null) {
                h(2, headingId, heading);
            }
            out.append("<p class=\"caption\">").append(esc(caption))
                    .append(page.scale() < 1 ? " (scaled to " + Math.round(page.scale() * 100) + " %)" : "").append("</p>\n").append(markup).append("\n</div>\n");
        } else {
            out.append("<figure class=\"graph\" data-width=\"").append(fmt(width)).append("\" data-height=\"").append(fmt(height)).append("\">\n");
            out.append("<figcaption>").append(esc(caption)).append(" <span class=\"zoom\"><button type=\"button\" data-zoom=\"fit\">Fit</button>")
                    .append("<button type=\"button\" data-zoom=\"0.5\">50 %</button><button type=\"button\" data-zoom=\"1\">100 %</button>")
                    .append("<button type=\"button\" data-zoom=\"1.5\">150 %</button></span></figcaption>\n");
            out.append("<div class=\"frame\">").append(markup).append("</div>\n</figure>\n");
        }
    }

    /**
     * The graph's SVG prepared for the document: without XML declaration, node links pointing to the sections' ids, the
     * flow graph stylesheet inside (the PDF's SVG renderer sees no styles from outside the SVG).
     */
    private Element svg(String svg) {
        try {
            Element root = XMLUtil.stringTojdom(svg);
            root.detach();
            for (Element e : root.getDescendants(new org.jdom2.filter.ElementFilter())) {
                Attribute href = e.getAttribute("href", XLINK);
                if (href != null && href.getValue().startsWith("#")) {
                    href.setValue("#" + anchor(href.getValue().substring(1)));
                }
            }
            root.setAttribute("class", "flowGraph");
            Element style = new Element("style", root.getNamespace());
            style.setAttribute("type", "text/css");
            style.setText(graphStyles());
            root.addContent(0, style);
            return root;
        } catch (Exception e) {
            return null;
        }
    }

    private static String graphStyles;

    /** css/default/flowgraph.css with every var() replaced by its fallback and rx/ry dropped (Batik knows neither). */
    static synchronized String graphStyles() {
        if (graphStyles == null) {
            String css;
            try (InputStream in = DocumentationHtml.class.getResourceAsStream("/META-INF/resources/css/default/flowgraph.css")) {
                css = in != null ? new String(in.readAllBytes(), StandardCharsets.UTF_8) : "";
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            css = css.replaceAll("(?s)/\\*.*?\\*/", "");
            css = css.replaceAll("var\\(--[a-z-]+,\\s*([^)]+)\\)", "$1");
            css = css.replaceAll("\\s*r[xy]:[^;]*;", "");
            graphStyles = css;
        }
        return graphStyles;
    }

    private static String resource(String name) {
        try (InputStream in = DocumentationHtml.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void h(int level, String id, String text) {
        out.append("<h").append(level);
        if (id != null) {
            out.append(" id=\"").append(id).append('"');
        }
        out.append('>').append(esc(text)).append("</h").append(level).append(">\n");
    }

    private void row(String label, String html) {
        out.append("<tr><th>").append(esc(label)).append("</th><td>").append(html).append("</td></tr>\n");
    }

    private static String link(String locator, String label) {
        return "<a href=\"#" + anchor(locator) + "\">" + esc(label) + "</a>";
    }

    private static String targetAnchor(ExternalTarget t) {
        return "x-" + t.key().replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static String tags(Collection<String> tags) {
        StringBuilder b = new StringBuilder();
        for (String tag : tags) {
            b.append("<span class=\"tag\">").append(esc(tag)).append("</span> ");
        }
        return b.toString().trim();
    }

    /** Plain text as paragraphs: blank lines separate them, single line breaks stay. */
    private static String text(String plain) {
        StringBuilder b = new StringBuilder();
        for (String paragraph : plain.split("\\n\\s*\\n")) {
            b.append("<p>").append(esc(paragraph.strip()).replace("\n", "<br/>")).append("</p>");
        }
        return b.toString();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
            case '<' -> b.append("&lt;");
            case '>' -> b.append("&gt;");
            case '&' -> b.append("&amp;");
            case '"' -> b.append("&quot;");
            default -> {
                // characters XML 1.0 does not allow (the PDF renderer parses the document as XML)
                if (c >= 0x20 || c == '\n' || c == '\t' || c == '\r') {
                    b.append(c);
                }
            }
            }
        }
        return b.toString();
    }

    private static double number(String value) {
        if (value == null) {
            return 0;
        }
        Matcher m = NUMBER.matcher(value);
        return m.find() ? Double.parseDouble(m.group()) : 0;
    }

    static String fmt(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
