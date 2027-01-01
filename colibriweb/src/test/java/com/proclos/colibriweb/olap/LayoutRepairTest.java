package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** The repair of stored view layouts in their present format ({@link LayoutRepair}). */
class LayoutRepairTest {

    static final String LAYOUT = """
            <view>
              <rows>
                <dimension name="Event" database="V">
                  <e dynId="10">·Alle Events</e>
                  <e dynId="999">·Gesperrt</e>
                  <e dynId="998">*Global</e>
                  <e dynId="997">·Unbekannt</e>
                  <e dynId="996">·Doppelt</e>
                  <e>Main Hall</e>
                  <e>Main Hall\\Konzert A</e>
                  <e>Konzert B</e>
                  <expansions>
                    <expansion name="·Alle Events" />
                    <expansion name="Main Hall"><paths><p>x</p></paths></expansion>
                    <expansion name="Konzert A"><paths><p>early</p></paths></expansion>
                    <expansion name="Konzert A"><paths><p>late</p></paths></expansion>
                    <expansion name="Konzert B"><paths><p>b</p></paths></expansion>
                    <expansion name="Konzert B" />
                    <expansion name="main hall"><paths><p>case</p></paths></expansion>
                    <expansion name="Gone"><paths><p>orphan</p></paths></expansion>
                  </expansions>
                </dimension>
              </rows>
              <filters>
                <dimension name="Kennzahlen" database="V">
                  <e active="true">Brutto</e>
                  <e active="true">Netto</e>
                  <e active="false">Anzahl</e>
                </dimension>
              </filters>
            </view>
            """;

    /** Usable in Event: 10 (own), 20 (own, "·Gesperrt"), 30 (global "*Global"), 40 and 41 (both "·Doppelt"). */
    static final LayoutRepair.DynamicElements ELEMENTS = new LayoutRepair.DynamicElements() {
        final Map<String, List<Long>> names = Map.of("·Alle Events", List.of(10L), "·Gesperrt", List.of(20L), "*Global", List.of(30L), "·Doppelt",
                List.of(40L, 41L));

        @Override
        public boolean usable(String dimension, long id) {
            return "Event".equals(dimension) && List.of(10L, 20L, 30L, 40L, 41L).contains(id);
        }

        @Override
        public List<Long> byTreeName(String dimension, String treeName) {
            return "Event".equals(dimension) ? names.getOrDefault(LayoutRepair.normalized(treeName), List.of()) : List.of();
        }
    };

    static Element dimension(Element layout, String name) {
        for (Element d : layout.getDescendants(new org.jdom2.filter.ElementFilter("dimension"))) {
            if (name.equals(d.getAttributeValue("name"))) {
                return d;
            }
        }
        throw new AssertionError(name);
    }

    static Element entry(Element layout, String dimension, String text) {
        return dimension(layout, dimension).getChildren("e").stream().filter(e -> e.getText().equals(text)).findFirst().orElseThrow();
    }

    static List<String> expansions(Element layout, String dimension) {
        Element x = dimension(layout, dimension).getChild("expansions");
        return x == null ? List.of() : x.getChildren("expansion").stream().map(e -> e.getAttributeValue("name") + "=" + e.getValue().trim()).toList();
    }

    @Test
    void dynIdsByName() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        LayoutRepair.Result r = LayoutRepair.repair(layout, ELEMENTS);
        assertEquals("10", entry(layout, "Event", "·Alle Events").getAttributeValue("dynId"), "a usable id stays");
        assertEquals("20", entry(layout, "Event", "·Gesperrt").getAttributeValue("dynId"), "a stale id by its own element's name");
        assertEquals("30", entry(layout, "Event", "*Global").getAttributeValue("dynId"), "a stale id by the global element's name");
        assertNull(entry(layout, "Event", "·Unbekannt").getAttributeValue("dynId"), "nothing of that name: dropped, the name stays");
        assertNull(entry(layout, "Event", "·Doppelt").getAttributeValue("dynId"), "ambiguous: dropped, the name decides as in the loader");
        assertEquals(2, r.dynIdsRewritten);
        assertEquals(2, r.dynIdsDropped);
    }

    @Test
    void viewLocalPrefixInEitherForm() throws Exception {
        // U+0387 in the layout, U+00B7 in the lookup's key: equal in NFC
        Element layout = XMLUtil.stringTojdom("<view><rows><dimension name=\"Event\"><e dynId=\"1\">·Gesperrt</e></dimension></rows></view>");
        LayoutRepair.repair(layout, ELEMENTS);
        assertEquals("20", dimension(layout, "Event").getChild("e").getAttributeValue("dynId"));
    }

    @Test
    void onlyTheExpansionsTheLoaderReads() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        LayoutRepair.Result r = LayoutRepair.repair(layout, ELEMENTS);
        // empty, earlier duplicate, last-but-empty (it wins in the loader, so "b" never applied), case-mismatched, orphaned
        assertEquals(List.of("Main Hall=x", "Konzert A=late"), expansions(layout, "Event"));
        assertEquals(6, r.expansionsRemoved);
    }

    @Test
    void oneActiveEntryTheLast() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        LayoutRepair.Result r = LayoutRepair.repair(layout, ELEMENTS);
        assertNull(entry(layout, "Kennzahlen", "Brutto").getAttributeValue("active"));
        assertEquals("true", entry(layout, "Kennzahlen", "Netto").getAttributeValue("active"));
        assertNull(entry(layout, "Kennzahlen", "Anzahl").getAttributeValue("active"));
        assertEquals(1, r.activeMarksRemoved);
    }

    @Test
    void idempotent() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        assertTrue(LayoutRepair.repair(layout, ELEMENTS).changed());
        String once = XMLUtil.jdomToString(layout, org.jdom2.output.Format.getCompactFormat());
        assertFalse(LayoutRepair.repair(layout, ELEMENTS).changed());
        assertEquals(once, XMLUtil.jdomToString(layout, org.jdom2.output.Format.getCompactFormat()));
    }

    @Test
    void withoutLookupDynIdsStay() throws Exception {
        Element layout = XMLUtil.stringTojdom(LAYOUT);
        LayoutRepair.Result r = LayoutRepair.repair(layout, null);
        assertEquals("999", entry(layout, "Event", "·Gesperrt").getAttributeValue("dynId"));
        assertEquals(0, r.dynIdsRewritten + r.dynIdsDropped);
    }
}
