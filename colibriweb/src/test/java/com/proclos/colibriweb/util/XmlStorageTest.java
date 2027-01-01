package com.proclos.colibriweb.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

/** Checks and messages around the XML columns ({@link XmlStorage}). */
class XmlStorageTest {

    @Test
    void aWellFormedDocumentPasses() {
        assertDoesNotThrow(() -> XmlStorage.requireDocument("<job name=\"default\" type=\"Standard\"><comment>a &amp; b</comment></job>", "P.jobs.default"));
        assertDoesNotThrow(() -> XmlStorage.requireDocument(null, "P.jobs.default"));
    }

    @Test
    void aBrokenOneIsRefusedNamingTheComponentAndLine() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> XmlStorage.requireDocument("<job name=\"x\">\n<comment>open\n</job>", "Live.jobs.default"));
        assertTrue(e.getMessage().startsWith("Live.jobs.default cannot be stored: its XML is not a well-formed document (line 3"), e.getMessage());
        // two roots: what xmloption = document refuses
        assertThrows(IllegalStateException.class, () -> XmlStorage.requireDocument("<a/><b/>", "P.loads.x"));
    }

    @Test
    void aDoctypeIsRefused() {
        // reading the component back refuses it too
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> XmlStorage.requireDocument("<!DOCTYPE j [<!ENTITY x SYSTEM \"file:///nonexistent/colibri-xxe-test\">]><j>&x;</j>", "P.jobs.x"));
        assertTrue(e.getMessage().contains("DOCTYPE"), e.getMessage());
    }

    @Test
    void theDatabasesRefusalIsExplained() {
        Exception db = new RuntimeException("could not execute statement",
                new RuntimeException("ERROR: invalid XML content\n  Detail: line 291870: internal error: Huge input lookup"));
        String m = XmlStorage.explain(new RuntimeException("wrapper", db), "project Sales", List.of("views.Big (17.0 MB)"));
        assertTrue(m.startsWith("The database refused the XML of a component of project Sales (ERROR: invalid XML content)."), m);
        assertTrue(m.contains("xmloption = document"), m);
        assertTrue(m.endsWith("Largest components: views.Big (17.0 MB)."), m);
        assertNull(XmlStorage.explain(new RuntimeException("Not authorized"), "project P", List.of()));
    }

    @Test
    void theLargestComponentsComeFirst() {
        Element project = new Element("project");
        Element jobs = new Element("jobs");
        project.addContent(jobs);
        jobs.addContent(new Element("job").setAttribute("name", "small"));
        jobs.addContent(new Element("job").setAttribute("name", "big").setText("x".repeat(2_000_000)));
        assertEquals(List.of("jobs.big (2.0 MB)", "jobs.small (0.0 MB)"), XmlStorage.largestComponents(project, 3));
    }
}
