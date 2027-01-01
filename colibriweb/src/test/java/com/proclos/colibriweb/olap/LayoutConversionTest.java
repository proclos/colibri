package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** Conversion of a stored layout to version 2 ({@link LayoutConversion}) and the rename of a dynamic element in layouts. */
class LayoutConversionTest {

    static final String LAYOUT = """
            <view>
              <filters>
                <dimension name="Zeit"><e active="true" dynId="7">*Alt</e><e dynId="7">*Alt\\Kind</e></dimension>
              </filters>
              <rows>
                <dimension name="Event">
                  <e>Alle</e><e>Alle\\A</e><e>Alle\\B</e>
                  <expansions><expansion name="A"><paths><p>*Alt</p></paths></expansion><expansion name="B"><paths><p>*Alt</p></paths></expansion></expansions>
                </dimension>
              </rows>
            </view>
            """;

    static LayoutConversion.Dim dim(Map<String, List<String>> children, Set<String> names, Map<Long, String> ids) {
        return new LayoutConversion.Dim() {
            @Override
            public LayoutOpenings.Tree tree() {
                return LayoutOpeningsTest.tree(children);
            }

            @Override
            public boolean resolves(String elementName) {
                return names.contains(elementName);
            }

            @Override
            public String treeNameOf(long dynId) {
                return ids.get(dynId);
            }
        };
    }

    @Test
    void convertsWithNamesFixedAndOpenings() throws Exception {
        Element view = XMLUtil.stringTojdom(LAYOUT);
        // *Alt was renamed to *Neu since the save: its name no longer resolves, its id does
        LayoutConversion.Dim zeit = dim(Map.of(), Set.of("*Neu", "Kind"), Map.of(7L, "*Neu"));
        LayoutConversion.Dim event = dim(Map.of("Alle", List.of("A", "B")), Set.of("Alle", "A", "B"), Map.of());
        LayoutConversion.Outcome o = LayoutConversion.convert(view, name -> "Zeit".equals(name) ? zeit : event);
        assertTrue(o.changed);
        assertEquals(1, o.namesFixed);
        assertEquals(2, o.dynIdsDropped);
        assertEquals(1, o.dimensionsOpened);
        assertEquals("2", view.getAttributeValue("layout"));
        List<Element> z = view.getChild("filters").getChild("dimension").getChildren("e");
        assertEquals("*Neu", z.get(0).getText());
        assertEquals("*Neu\\Kind", z.get(1).getText());
        assertNull(z.get(0).getAttributeValue("dynId"));
        Element e = view.getChild("rows").getChild("dimension");
        assertEquals(1, e.getChildren("e").size());
        assertEquals("children", e.getChild("e").getAttributeValue("open"));

        LayoutConversion.Outcome again = LayoutConversion.convert(view, name -> "Zeit".equals(name) ? zeit : event);
        assertFalse(again.changed, "a second run changes nothing");
    }

    @Test
    void aDimensionThatCantBeLoadedKeepsTheLayout() throws Exception {
        Element view = XMLUtil.stringTojdom(LAYOUT);
        LayoutConversion.Outcome o = LayoutConversion.convert(view, name -> null);
        assertNotNull(o.keptBecause);
        assertNull(view.getAttributeValue("layout"));
        assertEquals("7", view.getChild("filters").getChild("dimension").getChild("e").getAttributeValue("dynId"));
    }

    @Test
    void renameRewritesEntriesAndSections() throws Exception {
        Element view = XMLUtil.stringTojdom(LAYOUT.replace(" dynId=\"7\"", ""));
        int n = DynamicElementRename.rename(view, "Zeit", "*Alt", "*Neu");
        assertEquals(4, n, "two entries in Zeit, two sections in Event");
        assertEquals("*Neu\\Kind", view.getChild("filters").getChild("dimension").getChildren("e").get(1).getText());
        assertEquals("*Neu", view.getChild("rows").getChild("dimension").getChild("expansions").getChild("expansion").getChild("paths").getChildText("p"));
    }

    @Test
    void renameComparesTheViewLocalPrefixInEitherForm() throws Exception {
        Element view = XMLUtil.stringTojdom("<view><rows><dimension name=\"E\"><e>·Alle</e></dimension></rows></view>");
        assertEquals(1, DynamicElementRename.rename(view, "E", "·Alle", "·Neu"));
        assertEquals("·Neu", view.getChild("rows").getChild("dimension").getChild("e").getText());
        assertEquals(0, DynamicElementRename.rename(view, "Other", "·Neu", "·X"), "another dimension's entries stay");
    }

    static final String STALE = """
            <view>
              <rows>
                <dimension name="Jahr"><e>Alle</e></dimension>
                <dimension name="Alt"><e>X</e></dimension>
                <dimension name="Event">
                  <e>Ok</e><e>Weg</e><e open="children">Offen</e>
                  <expansions>
                    <expansion name="Ok"><paths><p>Alle</p></paths></expansion>
                    <expansion name="Weg"><paths><p>Alle</p><p>2024</p></paths></expansion>
                    <open path="Offen"><paths><p>Alle</p><p>2024</p></paths></open>
                  </expansions>
                </dimension>
              </rows>
            </view>
            """;

    static LayoutConversion.Dims cube(Set<String> inCube) {
        return new LayoutConversion.Dims() {
            @Override
            public LayoutConversion.Dim of(String name) {
                return dim(Map.of(), Set.of("Alle", "X", "Ok", "Weg", "Offen"), Map.of());
            }

            @Override
            public boolean inCube(String name) {
                return inCube.contains(name);
            }
        };
    }

    @Test
    void entriesNeverShownAreRemoved() throws Exception {
        // "Alt" is not in the cube: the loader skips it, so Event has one dimension in front and its sections have length 1
        Element view = XMLUtil.stringTojdom(STALE);
        LayoutConversion.Outcome o = LayoutConversion.convert(view, cube(Set.of("Jahr", "Event")));
        Element event = view.getChild("rows").getChildren("dimension").get(2);
        assertEquals(List.of("Ok", "Offen"), event.getChildren("e").stream().map(Element::getText).toList());
        assertNull(event.getChildren("e").get(1).getAttributeValue("open"), "its children were never shown");
        assertEquals(List.of("Event: Weg", "Event: Offen (its opening)"), o.neverShown);
        assertEquals(List.of("Ok"), event.getChild("expansions").getChildren().stream().map(x -> x.getAttributeValue("name")).toList());
    }

    @Test
    void withEveryDimensionInTheCubeTheLengthsDiffer() throws Exception {
        // all three in the cube: Event has two in front, so "Ok" (length 1) is the one never shown
        Element view = XMLUtil.stringTojdom(STALE);
        LayoutConversion.Outcome o = LayoutConversion.convert(view, cube(Set.of("Jahr", "Alt", "Event")));
        assertEquals(List.of("Event: Ok"), o.neverShown);
    }

    @Test
    void removeUnresolvedTakesOutDimensionsTheCubeLacks() throws Exception {
        // "Alt" is not in the cube and can't be loaded either: before, the whole cleanup refused (null, 409)
        Element view = XMLUtil.stringTojdom(STALE);
        LayoutConversion.Dims dims = new LayoutConversion.Dims() {
            @Override
            public LayoutConversion.Dim of(String name) {
                return "Alt".equals(name) ? null : dim(Map.of(), Set.of("Alle", "Ok", "Offen"), Map.of());
            }

            @Override
            public boolean inCube(String name) {
                return !"Alt".equals(name);
            }
        };
        List<String> removed = LayoutConversion.removeUnresolved(view, dims);
        assertEquals(List.of("dimension Alt (rows): not in the cube", "Event: Weg"), removed);
        assertEquals(List.of("Jahr", "Event"), view.getChild("rows").getChildren("dimension").stream().map(d -> d.getAttributeValue("name")).toList());
        assertNull(LayoutConversion.removeUnresolved(XMLUtil.stringTojdom(STALE), cube(Set.of("Jahr", "Alt", "Event")) instanceof LayoutConversion.Dims d
                ? new LayoutConversion.Dims() {
                    @Override
                    public LayoutConversion.Dim of(String name) throws Exception {
                        return "Alt".equals(name) ? null : d.of(name);
                    }
                } : null), "a dimension the cube has but that can't be loaded still refuses");
    }
}
