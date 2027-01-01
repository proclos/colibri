package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** The storage rule for view layouts ({@link LayoutSlimming}). */
class LayoutSlimmingTest {

    static final String LAYOUT = """
            <view>
              <rows>
                <dimension name="Event" database="V">
                  <e dynId="1">·Alle Events</e>
                  <e>·Alle Events\\Konzert A</e>
                  <e>·Alle Events\\Konzert B</e>
                  <e>Main Hall</e>
                  <e dynId="2">·Gesperrt</e>
                  <e>·Gesperrt\\Event X</e>
                  <expansions>
                    <expansion name="·Alle Events" />
                    <expansion name="Konzert A" />
                    <expansion name="Konzert B" />
                    <expansion name="Main Hall"><paths><p>x</p></paths></expansion>
                    <expansion name="·Gesperrt" />
                    <expansion name="Event X" />
                  </expansions>
                </dimension>
              </rows>
              <filters>
                <dimension name="Kennzahlen" database="V">
                  <e active="true">Brutto</e>
                  <expansions><expansion name="Brutto" /></expansions>
                  <a name="format" element="Brutto" value="#,##0.00" />
                </dimension>
              </filters>
            </view>
            """;

    /** dynId 1 opens by itself (FORCED), 2 is RESTRICTED (not by the storage rule). */
    static final LayoutSlimming.Rule RULE = (dimension, e) -> "1".equals(e.getAttributeValue("dynId"));

    static List<String> entries(Element layout, String dimension) {
        for (Element d : layout.getDescendants(new org.jdom2.filter.ElementFilter("dimension"))) {
            if (dimension.equals(d.getAttributeValue("name"))) {
                return d.getChildren("e").stream().map(Element::getTextTrim).toList();
            }
        }
        return List.of();
    }

    static List<String> expansions(Element layout, String dimension) {
        for (Element d : layout.getDescendants(new org.jdom2.filter.ElementFilter("dimension"))) {
            if (dimension.equals(d.getAttributeValue("name"))) {
                return d.getChild("expansions").getChildren("expansion").stream().map(x -> x.getAttributeValue("name")).toList();
            }
        }
        return List.of();
    }

    @Test
    void theGeneratedChildrenGoTheRestStays() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        assertEquals(2, LayoutSlimming.slim(layout, RULE));
        assertEquals(List.of("·Alle Events", "Main Hall", "·Gesperrt", "·Gesperrt\\Event X"), entries(layout, "Event"));
        assertEquals(List.of("·Alle Events", "Main Hall", "·Gesperrt", "Event X"), expansions(layout, "Event"));
        // the hand-made expansion keeps its paths, the other dimension is untouched
        String xml = XMLUtil.jdomToString(layout);
        assertTrue(xml.contains("<p>x</p>"), xml);
        assertEquals(List.of("Brutto"), entries(layout, "Kennzahlen"));
        assertTrue(xml.contains("element=\"Brutto\" value=\"#,##0.00\""), xml);
    }

    @Test
    void slimmingTwiceChangesNothingMore() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        LayoutSlimming.slim(layout, RULE);
        String once = XMLUtil.jdomToString(layout);
        assertEquals(0, LayoutSlimming.slim(layout, RULE));
        assertEquals(once, XMLUtil.jdomToString(layout));
    }

    @Test
    void anExpansionNamedLikeAKeptEntryStays() throws Exception {
        // "Konzert A" is both a generated child and, under another root, a real selection
        Element layout = XMLUtil.stringTojdom(LAYOUT.replace("<e>Main Hall</e>", "<e>Main Hall</e><e>Main Hall\\Konzert A</e>"));
        LayoutSlimming.slim(layout, RULE);
        assertTrue(expansions(layout, "Event").contains("Konzert A"));
        assertFalse(expansions(layout, "Event").contains("Konzert B"));
    }

    @Test
    void theStorageRuleLeavesRestrictedAlone() {
        assertTrue(LayoutSlimming.opensItself(1, true, "FLEXIBLE"));
        assertTrue(LayoutSlimming.opensItself(0, false, "FLEXIBLE"));
        assertTrue(LayoutSlimming.opensItself(0, true, "FORCED"));
        assertFalse(LayoutSlimming.opensItself(0, true, "RESTRICTED"));
        assertFalse(LayoutSlimming.opensItself(null, null, null));
        assertEquals("Alle Events", LayoutSlimming.dynamicName("·Alle Events"));
    }
}
