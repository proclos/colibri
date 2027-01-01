package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** Open expansions of layout version 2 ({@link LayoutOpenings}). */
class LayoutOpeningsTest {

    /** Children by element name (the last path segment), as the dimension has them now. */
    static LayoutOpenings.Tree tree(Map<String, List<String>> children) {
        return path -> {
            String[] p = PaloLibUtil.stringPathToStringArray(path);
            return children.getOrDefault(p[p.length - 1], List.of());
        };
    }

    static final Map<String, List<String>> DIM = Map.of("Alle", List.of("A", "B", "C"), "A", List.of("A1", "A2"), "B", List.of("B1"));

    static Element dim(String body) throws Exception {
        return XMLUtil.stringTojdom("<dimension name=\"D\">" + body + "</dimension>");
    }

    static List<String> paths(Element d, LayoutOpenings.Tree t) {
        return LayoutOpenings.items(d, t).stream().map(LayoutOpenings.Item::path).toList();
    }

    static List<String> entries(Element d) {
        List<String> r = new ArrayList<>();
        for (Element e : d.getChildren("e")) {
            r.add(e.getText() + (e.getAttribute("open") != null ? " [open]" : "") + (e.getAttribute("active") != null ? " [active]" : ""));
        }
        return r;
    }

    @Test
    void snapshotChildrenBecomeAnOpening() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><e>Andere</e>");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        assertEquals(List.of("Alle [open]", "Andere"), entries(d));
        assertEquals(before, LayoutOpenings.items(d, t));
    }

    @Test
    void newChildrenAppearOnLoad() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e>");
        assertTrue(LayoutOpenings.compress(d, tree(DIM)));
        Map<String, List<String>> later = new HashMap<>(DIM);
        later.put("Alle", List.of("A", "B", "C", "D"));
        assertEquals(List.of("Alle", "Alle\\A", "Alle\\B", "Alle\\C", "Alle\\D"), paths(d, tree(later)));
    }

    @Test
    void notAllChildrenStaysASelection() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\C</e>");
        assertFalse(LayoutOpenings.compress(d, tree(DIM)));
        assertEquals(List.of("Alle", "Alle\\A", "Alle\\C"), entries(d));
    }

    @Test
    void otherOrderStaysASelection() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\B</e><e>Alle\\A</e><e>Alle\\C</e>");
        assertFalse(LayoutOpenings.compress(d, tree(DIM)));
    }

    @Test
    void nestedOpenings() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\A\\A1</e><e>Alle\\A\\A2</e><e>Alle\\B</e><e>Alle\\C</e>");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        assertEquals(List.of("Alle [open]", "Alle\\A [open]"), entries(d));
        assertEquals(before, LayoutOpenings.items(d, t));
        assertFalse(LayoutOpenings.compress(d, t), "already compressed");
    }

    @Test
    void blockPathsOfTheChildrenGoToTheOpening() throws Exception {
        String sections = "<paths><p>X</p></paths>";
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><expansions>"
                + "<expansion name=\"A\">" + sections + "</expansion><expansion name=\"B\">" + sections + "</expansion><expansion name=\"C\">" + sections
                + "</expansion></expansions>");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        Element open = d.getChild("expansions").getChild("open");
        assertEquals("Alle", open.getAttributeValue("path"));
        assertEquals("X", open.getChild("paths").getChildText("p"));
        assertEquals(before, LayoutOpenings.items(d, t));
    }

    @Test
    void differentBlockPathsStayASelection() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><expansions>"
                + "<expansion name=\"A\"><paths><p>X</p></paths></expansion></expansions>");
        assertFalse(LayoutOpenings.compress(d, tree(DIM)));
    }

    @Test
    void theActiveChildStaysStored() throws Exception {
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e active=\"true\">Alle\\B</e><e>Alle\\C</e><a name=\"format\" element=\"A\" value=\"0\" />");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        assertEquals(List.of("Alle [open]", "Alle\\B [active]"), entries(d));
        assertEquals(before, LayoutOpenings.items(d, t));
        assertEquals("format", d.getChild("a").getAttributeValue("name"), "other content stays");
    }

    @Test
    void anElementTwiceWithTheSameName() throws Exception {
        // B1 under B and B1 at the top: name-keyed block paths must still come out the same
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><e>B</e><e>B\\B1</e>");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        assertEquals(before, LayoutOpenings.items(d, t));
        assertEquals(List.of("Alle [open]", "B [open]"), entries(d));
    }

    @Test
    void sectionsAfterAnEmptyOneCount() throws Exception {
        // until 2026-11-22 initFromConfig added each list to the set before filling it, which dropped every section after <paths/>
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><expansions>"
                + "<expansion name=\"A\"><paths><p>X</p></paths><paths/><paths><p>Y</p></paths></expansion></expansions>");
        assertEquals(java.util.Set.of(List.of("X"), List.of(), List.of("Y")), LayoutOpenings.items(d, tree(DIM)).get(1).blockPath());
    }

    @Test
    void theEmptySectionIsWrittenLast() throws Exception {
        String s = "<paths><p>X</p></paths><paths/>";
        Element d = dim("<e>Alle</e><e>Alle\\A</e><e>Alle\\B</e><e>Alle\\C</e><expansions><expansion name=\"A\">" + s
                + "</expansion><expansion name=\"B\">" + s + "</expansion><expansion name=\"C\">" + s + "</expansion></expansions>");
        LayoutOpenings.Tree t = tree(DIM);
        List<LayoutOpenings.Item> before = LayoutOpenings.items(d, t);
        assertTrue(LayoutOpenings.compress(d, t));
        assertEquals(before, LayoutOpenings.items(d, t));
        List<Element> paths = d.getChild("expansions").getChild("open").getChildren("paths");
        assertTrue(paths.get(paths.size() - 1).getChildren().isEmpty());
    }
}
