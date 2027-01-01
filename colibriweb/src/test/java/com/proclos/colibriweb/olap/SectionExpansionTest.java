package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IElement;

/** Opening and closing elements with sections ({@link SectionExpansion}). */
class SectionExpansionTest {

    static final Map<String, IElement> ELEMENTS = new HashMap<>();
    static final Map<String, List<String>> TREE = Map.of("P", List.of("A", "B", "C"), "A", List.of("A1", "A2"));

    static IElement el(String name) {
        return ELEMENTS.computeIfAbsent(name, n -> (IElement) Proxy.newProxyInstance(IElement.class.getClassLoader(), new Class<?>[] { IElement.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "getName" -> n;
                case "getChildren" -> TREE.getOrDefault(n, List.of()).stream().map(SectionExpansionTest::el).toArray(IElement[]::new);
                case "getChildCount" -> TREE.getOrDefault(n, List.of()).size();
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> n;
                default -> null;
                }));
    }

    static ElementWrapper w(String path) {
        String[] p = PaloLibUtil.stringPathToStringArray(path);
        ElementWrapper w = new ElementWrapper();
        w.setElement(el(p[p.length - 1]));
        w.setParentPath(java.util.Arrays.copyOf(p, p.length - 1));
        return w;
    }

    static List<IElement> children(String name) {
        return TREE.getOrDefault(name, List.of()).stream().map(SectionExpansionTest::el).toList();
    }

    static List<String> paths(List<ElementWrapper> selection) {
        return selection.stream().map(ElementWrapper::getStringPath).toList();
    }

    static final List<String> S1 = List.of("X1"), S2 = List.of("X2");

    @Test
    void opensRightAfterTheParent() {
        ElementWrapper p = w("P");
        List<ElementWrapper> sel = SectionExpansion.open(new ArrayList<>(List.of(w("Q"), p, w("R"))), p, children("P"), S1);
        assertEquals(List.of("Q", "P", "P\\A", "P\\B", "P\\C", "R"), paths(sel));
        assertEquals(Set.of(S1), sel.get(2).getBlockPath());
    }

    @Test
    void partlyPresentChildrenKeepTheirWrappersAndGetTheSection() {
        // before 2026-11-22 a child inserted before present ones shifted them, and the stale index gave the section to the wrong one
        ElementWrapper p = w("P"), b = w("P\\B"), c = w("P\\C");
        b.getBlockPath().add(S2);
        c.getBlockPath().add(S2);
        List<ElementWrapper> sel = SectionExpansion.open(new ArrayList<>(List.of(p, b, c)), p, children("P"), S1);
        assertEquals(List.of("P", "P\\A", "P\\B", "P\\C"), paths(sel));
        assertSame(b, sel.get(2));
        assertEquals(Set.of(S1, S2), b.getBlockPath());
        assertEquals(Set.of(S1), sel.get(1).getBlockPath());
    }

    @Test
    void aPresentChildMovesWithWhatIsBelowIt() {
        ElementWrapper p = w("P");
        List<ElementWrapper> sel = SectionExpansion.open(new ArrayList<>(List.of(p, w("Z"), w("P\\A"), w("P\\A\\A1"))), p, children("P"), null);
        assertEquals(List.of("P", "P\\A", "P\\A\\A1", "P\\B", "P\\C", "Z"), paths(sel));
    }

    @Test
    void openingInOneSectionKeepsAChildShownEverywhere() {
        ElementWrapper p = w("P"), a = w("P\\A");
        SectionExpansion.open(new ArrayList<>(List.of(p, a)), p, children("P"), S1);
        assertTrue(a.getBlockPath().isEmpty(), "still everywhere, not only in S1");
    }

    @Test
    void closingInOneSectionKeepsTheOthers() {
        // before 2026-11-22 an element opened everywhere and closed in one section was closed everywhere
        ElementWrapper p = w("P");
        List<ElementWrapper> sel = SectionExpansion.open(new ArrayList<>(List.of(p)), p, children("P"), null);
        sel = SectionExpansion.close(sel, p, S1, Set.of(S1, S2));
        assertEquals(List.of("P", "P\\A", "P\\B", "P\\C"), paths(sel));
        assertEquals(Set.of(S2), sel.get(1).getBlockPath());
        sel = SectionExpansion.close(sel, p, S2, Set.of(S2));
        assertEquals(List.of("P"), paths(sel), "closed in its last section: gone");
    }

    @Test
    void closingWithoutSectionClosesEverywhere() {
        ElementWrapper p = w("P");
        List<ElementWrapper> sel = SectionExpansion.open(new ArrayList<>(List.of(p)), p, children("P"), S1);
        sel = SectionExpansion.open(sel, sel.get(1), children("A"), S1);
        assertEquals(List.of("P", "P\\A", "P\\A\\A1", "P\\A\\A2", "P\\B", "P\\C"), paths(sel));
        assertEquals(List.of("P"), paths(SectionExpansion.close(sel, p, null, null)));
    }

    @Test
    void openAllWalksTheTree() {
        ElementWrapper p = w("P");
        p.getBlockPath().add(S1);
        List<ElementWrapper> sel = SectionExpansion.openAll(List.of(p), x -> children(x.getElement().getName()));
        assertEquals(List.of("P", "P\\A", "P\\A\\A1", "P\\A\\A2", "P\\B", "P\\C"), paths(sel));
        assertEquals(Set.of(S1), p.getBlockPath(), "the top keeps its sections");
        assertTrue(sel.get(1).getBlockPath().isEmpty());
    }

    static ElementWrapper withSections(String path, List<List<String>> sections) {
        ElementWrapper x = w(path);
        x.getBlockPath().addAll(sections);
        return x;
    }

    static Map<String, ElementSelectionHandler> handler(String name, ElementWrapper... ws) {
        ElementSelectionHandler h = new ElementSelectionHandler();
        h.getSelectedElementObjects().addAll(List.of(ws));
        return Map.of(name, h);
    }

    @Test
    void reorderedDimensionsInFrontReorderTheSections() {
        // rows [Jahr, Monat, Event] -> [Monat, Jahr, Event]: Event's sections follow by name
        ElementWrapper a = withSections("P\\A", List.of(List.of("2024", "Mai")));
        SectionExpansion.moveSections(SectionExpansion.outer(List.of("Jahr", "Monat", "Event"), List.of()),
                SectionExpansion.outer(List.of("Monat", "Jahr", "Event"), List.of()), handler("Event", a));
        assertEquals(Set.of(List.of("Mai", "2024")), a.getBlockPath());
    }

    @Test
    void aDimensionGoneFromInFrontDropsItsPath() {
        ElementWrapper a = withSections("P\\A", List.of(List.of("2024", "Mai"), List.of("2024", "Juni")));
        SectionExpansion.moveSections(SectionExpansion.outer(List.of("Jahr", "Monat", "Event"), List.of()),
                SectionExpansion.outer(List.of("Jahr", "Event"), List.of("Monat")), handler("Event", a));
        assertEquals(Set.of(List.of("2024")), a.getBlockPath());
    }

    @Test
    void aDimensionNewInFrontShowsEverywhere() {
        // before 2026-11-22 the sections stayed and matched nothing: the opened children vanished
        ElementWrapper a = withSections("P\\A", List.of(List.of("2024")));
        SectionExpansion.moveSections(SectionExpansion.outer(List.of("Jahr", "Event"), List.of()),
                SectionExpansion.outer(List.of("Jahr", "Typ", "Event"), List.of()), handler("Event", a));
        assertTrue(a.getBlockPath().isEmpty());
    }

    @Test
    void theSameDimensionsInFrontKeepTheSections() {
        // swapping axes: Event goes to the columns with Jahr still in front
        ElementWrapper a = withSections("P\\A", List.of(List.of("2024")));
        SectionExpansion.moveSections(SectionExpansion.outer(List.of("Jahr", "Event"), List.of("K")),
                SectionExpansion.outer(List.of("K"), List.of("Jahr", "Event")), handler("Event", a));
        assertEquals(Set.of(List.of("2024")), a.getBlockPath());
    }
}
