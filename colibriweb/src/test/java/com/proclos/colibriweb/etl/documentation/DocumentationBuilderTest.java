package com.proclos.colibriweb.etl.documentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Transform;
import com.proclos.colibriweb.entity.etl.Variable;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.ExternalTarget;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Kind;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.Start;
import com.proclos.colibriweb.etl.documentation.ProjectDocumentation.TargetState;

/** The project documentation's model from entities ({@link DocumentationBuilder}), its HTML and its PDF. */
class DocumentationBuilderTest {

    /** Projects by name, the unreadable ones, and a small SVG per graph with a node linking to the graph's locator. */
    static class FakeSources implements DocumentationBuilder.Sources {
        final Map<String, Project> projects = new HashMap<>();
        Set<String> unreadable = Set.of();

        @Override
        public Project project(String name) {
            return projects.get(name);
        }

        @Override
        public boolean readable(Project project) {
            return !unreadable.contains(project.getName());
        }

        @Override
        public String graph(Project project, String locator) {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" "
                    + "width=\"" + (locator.contains("jobs") ? 400 : 2400) + "\" height=\"200\"><g><a xlink:href=\"#" + locator
                    + "\" class=\"job\"><rect class=\"job\" x=\"10\" y=\"10\" width=\"120\" height=\"40\"/><text x=\"20\" y=\"35\">" + locator
                    + "</text></a></g></svg>";
        }

        @Override
        public List<String> invalidComponents(Project project) {
            return List.of();
        }

        final List<DocumentationBuilder.ExternalCall> calls = new java.util.ArrayList<>();

        @Override
        public List<DocumentationBuilder.ExternalCall> externalCalls() {
            return calls;
        }
    }

    static Project project(String name, String description) {
        Project p = new Project();
        p.setName(name);
        p.setDescription(description);
        return p;
    }

    static <T extends Component> T add(Project p, T c, String name, String type, String description, String xml) {
        c.setName(name);
        c.setType(type);
        c.setDescription(description);
        c.setProject(p);
        c.setComponentXML(xml != null ? xml : "<x name=\"" + name + "\" type=\"" + type + "\"/>");
        if (c instanceof Job job) {
            p.getJobs().add(job);
        } else if (c instanceof Connection connection) {
            p.getConnections().add(connection);
        } else if (c instanceof Transform transform) {
            p.getTransforms().add(transform);
        }
        return c;
    }

    static Job externalJob(Project p, String name, String targetProject, String targetJob) {
        return add(p, new Job(), name, "ExternalJob", null, "<job name=\"" + name + "\" type=\"ExternalJob\"><project>" + targetProject
                + "</project><execution nameref=\"" + targetJob + "\" type=\"job\"/></job>");
    }

    static Variable variable(Project p, String name, String value, String comment) {
        Variable v = new Variable();
        v.setName(name);
        v.setValue(value);
        v.setComment(comment);
        p.getVariables().add(v);
        return v;
    }

    /** NIGHTLY-like: a scheduled default job with external jobs to a year project (variable), a missing one and an unreadable one. */
    static FakeSources nightly() {
        FakeSources sources = new FakeSources();
        Project nightly = project("NIGHTLY", "<p>Runs the <b>nightly</b> loads.</p><p>Second &amp; last.</p>");
        nightly.setTags("Production, nightly");
        variable(nightly, "year", "2026", "The year loaded");
        variable(nightly, "_#aws_secret_access_key", "geheim", "Encrypted");
        variable(nightly, "dbPassword", "plain", null);
        Job def = add(nightly, new Job(), "default", "Standard", "Starts everything.", null);
        FetchInterval interval = new FetchInterval();
        interval.setName("0 0 4 * * ?");
        interval.setDescription("daily at 04:00");
        def.setInterval(interval);
        def.setIsManual(false);
        Job service = add(nightly, new Job(), "Listener", "Standard", null, null);
        service.setIsService(true);
        externalJob(nightly, "Year", "prod_ET_313_Y${year}", "default");
        externalJob(nightly, "YearAgain", "prod_ET_313_Y2026", "default");
        externalJob(nightly, "Missing", "NoSuchProject", "default");
        externalJob(nightly, "Secret", "Hidden", "default");
        externalJob(nightly, "Unresolved", "prod_${nope}", "default");
        Job inactive = add(nightly, new Job(), "Old", "Standard", null, null);
        inactive.setActive(false);
        add(nightly, new Connection(), "Shared", "File", null,
                "<connection name=\"Shared\" type=\"File\" external=\"true\"><comment/><external><project>Globals${year}</project><connection nameref=\"Out\"/></external></connection>");
        add(nightly, new Transform(), "b-transform", "FieldTransform", "Second", null);
        add(nightly, new Transform(), "A-transform", "FieldTransform", "First", null);
        sources.projects.put("NIGHTLY", nightly);

        Project year = project("prod_ET_313_Y2026", "The year project.");
        add(year, new Job(), "default", "Standard", "Loads the year.", null);
        // the year project calls NIGHTLY back: one level only, no loop
        externalJob(year, "Back", "NIGHTLY", "default");
        sources.projects.put(year.getName(), year);
        sources.projects.put("Hidden", project("Hidden", "Not for everyone"));
        // who runs NIGHTLY's jobs: the year project (written with a variable), an unresolved one, another job's target
        java.util.Properties yearVars = new java.util.Properties();
        yearVars.setProperty("which", "NIGHTLY");
        sources.calls.add(new DocumentationBuilder.ExternalCall("prod_ET_313_Y2026", "Back", "NIGHTLY", "default", null));
        sources.calls.add(new DocumentationBuilder.ExternalCall("Admin", "Rerun", "${which}", "default", yearVars));
        sources.calls.add(new DocumentationBuilder.ExternalCall("Admin", "Broken", "${unknown}", "default", new java.util.Properties()));
        sources.calls.add(new DocumentationBuilder.ExternalCall("Admin", "Other", "Live", "default", null));
        sources.calls.add(new DocumentationBuilder.ExternalCall("NIGHTLY", "Self", "NIGHTLY", "Listener", null));
        sources.unreadable = Set.of("Hidden");
        return sources;
    }

    static ProjectDocumentation build(FakeSources sources) {
        return new DocumentationBuilder(sources).build(sources.projects.get("NIGHTLY"), "Claude", "dev.local");
    }

    @Test
    void componentsAreActiveOnlyAndSortedByName() {
        ProjectDocumentation doc = build(nightly());
        var jobs = doc.sections().stream().filter(s -> s.kind() == Kind.job).findFirst().orElseThrow().items();
        assertEquals(List.of("default", "Listener", "Missing", "Secret", "Unresolved", "Year", "YearAgain"), jobs.stream().map(i -> i.name()).toList());
        var transforms = doc.sections().stream().filter(s -> s.kind() == Kind.transform).findFirst().orElseThrow().items();
        assertEquals(List.of("A-transform", "b-transform"), transforms.stream().map(i -> i.name()).toList());
        assertEquals("NIGHTLY.jobs.default", jobs.get(0).locator());
    }

    @Test
    void entryPointsShowHowEachJobStarts() {
        ProjectDocumentation doc = build(nightly());
        assertEquals(Start.service, doc.entryPoints().get(0).start());
        assertEquals("Listener", doc.entryPoints().get(0).job());
        assertEquals(Start.scheduled, doc.entryPoints().get(1).start());
        assertEquals("0 0 4 * * ? (daily at 04:00)", doc.entryPoints().get(1).schedule());
        assertTrue(doc.entryPoints().stream().skip(2).allMatch(e -> e.start() == Start.manual));
    }

    @Test
    void externalJobsAreFollowedOnceEachWithTheVariablesResolved() {
        ProjectDocumentation doc = build(nightly());
        Map<String, ExternalTarget> targets = new HashMap<>();
        doc.externalTargets().forEach(t -> targets.put(t.key(), t));
        assertEquals(4, targets.size(), targets.keySet().toString());

        ExternalTarget year = targets.get("prod_ET_313_Y2026.default");
        assertEquals(TargetState.shown, year.state());
        assertEquals(List.of("Year", "YearAgain"), year.callers());
        assertEquals("The year project.", year.projectDescription());
        assertEquals("Loads the year.", year.jobDescription());
        assertTrue(year.graph().contains("prod_ET_313_Y2026.jobs.default"));

        assertEquals(TargetState.notFound, targets.get("NoSuchProject.default").state());
        assertEquals(TargetState.noAccess, targets.get("Hidden.default").state());
        assertNull(targets.get("Hidden.default").projectDescription());
        ExternalTarget unresolved = targets.get("prod_${nope}.default");
        assertEquals(TargetState.notFound, unresolved.state());
        assertEquals("prod_${nope}", unresolved.unresolved());
    }

    @Test
    void entryPointsNameTheExternalJobsCallingThem() {
        ProjectDocumentation doc = build(nightly());
        Map<String, List<ProjectDocumentation.Caller>> callers = new HashMap<>();
        doc.entryPoints().forEach(e -> callers.put(e.job(), e.calledFrom()));
        assertEquals(List.of(new ProjectDocumentation.Caller("Admin", "Rerun"), new ProjectDocumentation.Caller("prod_ET_313_Y2026", "Back")),
                callers.get("default"));
        assertEquals(List.of(new ProjectDocumentation.Caller("NIGHTLY", "Self")), callers.get("Listener"));
        assertEquals(List.of(), callers.get("Year"));
        String html = DocumentationHtml.render(doc);
        assertTrue(html.contains("<th>Called from</th>"));
        assertTrue(html.contains("Admin: Rerun<br/>prod_ET_313_Y2026: Back"));
        assertTrue(html.contains("<a href=\"#c-NIGHTLY.jobs.Self\">Self</a> (this project)"));
        assertFalse(html.contains("Broken"));
    }

    @Test
    void anExternalJobsExecutionMayStandWithinExecutions() throws Exception {
        assertEquals("Dimensions", DocumentationBuilder.targetJob(com.proclos.etl.core.util.XMLUtil.stringTojdom(
                "<job name=\"x\" type=\"ExternalJob\"><project>Live</project><executions><execution nameref=\"Dimensions\" type=\"job\"/></executions></job>")));
        assertEquals("default", DocumentationBuilder.targetJob(com.proclos.etl.core.util.XMLUtil.stringTojdom(
                "<job name=\"x\" type=\"ExternalJob\"><project>Live</project><execution nameref=\"default\" type=\"job\"/></job>")));
        assertNull(DocumentationBuilder.targetJob(com.proclos.etl.core.util.XMLUtil.stringTojdom(
                "<job name=\"x\" type=\"ExternalJob\"><project>Live</project><executions/></job>")));
    }

    @Test
    void secretsAreNotShownAndOldHtmlBecomesText() {
        ProjectDocumentation doc = build(nightly());
        var byName = new HashMap<String, ProjectDocumentation.Variable>();
        doc.variables().forEach(v -> byName.put(v.name(), v));
        assertEquals("2026", byName.get("year").defaultValue());
        assertTrue(byName.get("aws_secret_access_key").hidden());
        assertNull(byName.get("aws_secret_access_key").defaultValue());
        assertTrue(byName.get("dbPassword").hidden());
        assertEquals("Runs the nightly loads.\nSecond & last.", doc.description());
        assertEquals(List.of("Production", "nightly"), doc.tags());
        assertEquals("Globals2026", doc.externalConnections().get(0).project());
    }

    @Test
    void theHtmlIsWellFormedAndLinksTheGraphNodesToTheSections() throws Exception {
        ProjectDocumentation doc = build(nightly());
        String html = DocumentationHtml.render(doc);
        // well-formed XML (the PDF renderer parses it as such)
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.newDocumentBuilder().parse(new ByteArrayInputStream(html.substring(html.indexOf("<html")).getBytes("UTF-8")));
        assertTrue(html.contains("id=\"c-NIGHTLY.jobs.default\""));
        assertTrue(html.contains("xlink:href=\"#c-NIGHTLY\""), "the project graph's node links to the anchor");
        assertTrue(html.contains("<style type=\"text/css\">"), "the graph carries its stylesheet");
        assertFalse(html.contains("var(--"), "no CSS variables inside the SVG");
        assertFalse(html.contains("geheim") || html.contains("plain</td>"), "no secret values");
        assertFalse(html.contains("Old"), "no inactive component");
        assertTrue(html.contains("You may not read project Hidden."));
        assertTrue(html.contains("<script>"));
        assertTrue(html.contains("Runs the nightly loads.<br/>Second &amp; last."));
    }

    @Test
    void graphPagesFollowTheGraphsSize() {
        GraphPage small = GraphPage.of(400, 200);
        assertEquals("A4", small.format());
        assertEquals(297, small.widthMm());
        assertEquals(1, small.scale());
        GraphPage wide = GraphPage.of(2400, 200);
        assertEquals("A2", wide.format());
        assertTrue(wide.scale() < 1);
        GraphPage tall = GraphPage.of(500, 1300);
        assertEquals(tall.widthMm() < tall.heightMm(), true, "portrait for a high graph");
    }

    @Test
    void thePdfHasTheHeadingsBookmarksAndGraphPages() throws Exception {
        ProjectDocumentation doc = build(nightly());
        byte[] pdf = DocumentationPdf.render(doc);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            for (String heading : List.of("NIGHTLY", "Overview", "Entry points", "Variables", "Components", "External jobs",
                    "Job default of project prod_ET_313_Y2026", "Appendix")) {
                assertTrue(text.contains(heading), heading);
            }
            assertFalse(text.contains("geheim"));
            assertFalse(text.contains("svg.flowGraph"), "the graphs are drawn, not their stylesheet printed as text");
            List<String> bookmarks = new java.util.ArrayList<>();
            for (PDOutlineItem item : document.getDocumentCatalog().getDocumentOutline().children()) {
                bookmarks.add(item.getTitle());
            }
            assertEquals(List.of("Overview", "Flow graph", "Components", "External jobs", "Appendix"), bookmarks);
            // the project graph (2400 px wide) gets an A2 landscape page, the target job's graph an A4 landscape one, both
            // with their height trimmed to the graph
            boolean a2 = false, a4Landscape = false;
            for (var page : document.getPages()) {
                float w = page.getMediaBox().getWidth(), h = page.getMediaBox().getHeight();
                a2 |= Math.abs(w - 1683.8f) < 2 && h < 1190;
                a4Landscape |= Math.abs(w - 841.9f) < 2 && h < 595;
            }
            assertTrue(a2, "A2 landscape page");
            assertTrue(a4Landscape, "A4 landscape page");
        }
    }
}
