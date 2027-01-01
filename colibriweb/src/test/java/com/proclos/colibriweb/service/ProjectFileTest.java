package com.proclos.colibriweb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

/** Project files with one or several projects: which project a restore takes, and the split into one file per project. */
class ProjectFileTest {

    private static final String SELECTION = "<project_selection><project name=\"A*work\"><x>1</x></project>"
            + "<project name=\"HR-Playground\"><x>2</x></project><project name=\"sample\"><x>3</x></project></project_selection>";

    private static Element parse(String xml) throws Exception {
        return new SAXBuilder().build(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getRootElement().detach();
    }

    private static byte[] gzip(String xml) throws Exception {
        ByteArrayOutputStream bs = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(bs)) {
            zip.write(xml.getBytes(StandardCharsets.UTF_8));
        }
        return bs.toByteArray();
    }

    private static Element gunzip(byte[] data) throws Exception {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            return new SAXBuilder().build(in).getRootElement();
        }
    }

    @Test
    void aSingleProjectIsTakenAsItIs() throws Exception {
        Element project = parse("<project name=\"old\"/>");
        assertSame(project, SyncUtil.selectProject(project, "new"));
        Element only = SyncUtil.selectProject(parse("<project_selection><project name=\"old\"/></project_selection>"), "new");
        assertEquals("old", only.getAttributeValue("name")); // a single project restores under any name, as before
    }

    @Test
    void severalProjectsGiveTheOneNamed() throws Exception {
        Element chosen = SyncUtil.selectProject(parse(SELECTION), "hr-playground");
        assertEquals("2", chosen.getChildText("x"));
        Exception e = assertThrows(Exception.class, () -> SyncUtil.selectProject(parse(SELECTION), "other"));
        assertEquals("The file holds 3 projects (A*work, HR-Playground, sample), none named other", e.getMessage());
        assertThrows(Exception.class, () -> SyncUtil.selectProject(parse("<project_selection/>"), "x"));
    }

    @Test
    void splitGivesOneFilePerProjectInTheFilesOrder() throws Exception {
        Map<String, byte[]> files = SyncUtil.splitProjectFile(gzip(SELECTION));
        assertEquals(List.of("A*work", "HR-Playground", "sample"), List.copyOf(files.keySet()));
        Element second = gunzip(files.get("HR-Playground"));
        assertEquals("project", second.getName());
        assertEquals("2", second.getChildText("x"));
        assertEquals("1", SyncUtil.selectProject(gunzip(files.get("A*work")).detach(), "A*work").getChildText("x"));
        assertEquals(List.of("one"), List.copyOf(SyncUtil.splitProjectFile(gzip("<project name=\"one\"/>")).keySet()));
    }

    @Test
    void splitRefusesDuplicatesAndNamelessProjects() throws Exception {
        Exception twice = assertThrows(Exception.class, () -> SyncUtil.splitProjectFile(
                gzip("<project_selection><project name=\"a\"/><project name=\"A\"/></project_selection>")));
        assertTrue(twice.getMessage().contains("twice"));
        assertThrows(Exception.class, () -> SyncUtil.splitProjectFile(gzip("<project_selection><project/></project_selection>")));
        assertThrows(Exception.class, () -> SyncUtil.splitProjectFile(gzip("<project_selection/>")));
    }
}
