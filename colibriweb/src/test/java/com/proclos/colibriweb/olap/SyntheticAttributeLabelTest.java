package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IAttributeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

/** The one-text label of a composite attribute ({@link SyntheticAttribute#evaluate}). */
class SyntheticAttributeLabelTest {

    /** A dimension whose attributes have the given values for every element; "None" exists without a value. */
    private static IAttributeManager dimension(Map<String, String> values) {
        return (IAttributeManager) Proxy.newProxyInstance(SyntheticAttributeLabelTest.class.getClassLoader(), new Class<?>[] { IAttributeManager.class },
                (proxy, method, args) -> {
                    if (!method.getName().equals("getAttributeByName") || !(values.containsKey(args[0]) || "None".equals(args[0]))) {
                        return null;
                    }
                    String name = (String) args[0];
                    return Proxy.newProxyInstance(SyntheticAttributeLabelTest.class.getClassLoader(), new Class<?>[] { IAttribute.class },
                            (p, m, a) -> m.getName().equals("evaluate") ? values.get(name)
                                    : m.getName().equals("evaluateList") ? List.of(values.get(name)) : m.getName().equals("toString") ? name : null);
                });
    }

    private static IElement element(String name) {
        return (IElement) Proxy.newProxyInstance(SyntheticAttributeLabelTest.class.getClassLoader(), new Class<?>[] { IElement.class },
                (proxy, method, args) -> method.getName().equals("getName") ? name : null);
    }

    private static String label(String delimiter, Map<String, String> values, String... pieces) {
        List<AttributePiece> list = java.util.Arrays.stream(pieces).map(AttributePiece::new).collect(java.util.stream.Collectors.toList());
        return new SyntheticAttribute(1L, "a", list, dimension(values), false, delimiter).evaluate(element("4711"), false).toString();
    }

    @Test
    void piecesAreJoinedByTheDelimiter() {
        assertEquals("4711 | Concert | 2026-05-01", label(" | ", Map.of("Name", "Concert", "From", "2026-05-01"), null, "Name", "From"));
        assertEquals("Concert 2026-05-01", label(null, Map.of("Name", "Concert", "From", "2026-05-01"), "Name", "From"));
    }

    @Test
    void aPieceWithoutValueIsLeftOut() {
        assertEquals("4711, Concert", label(", ", Map.of("Name", "Concert"), null, "Name", "None", "Unknown"));
    }

    @Test
    void withoutAnyAttributeValueTheLabelIsTheElementName() {
        assertEquals("4711", label(", ", Map.of(), null, "None"));
        assertEquals("4711", label(", ", Map.of(), "None", "Unknown"));
    }

    @Test
    void aDateIsShownInItsOutputFormat() {
        AttributePiece from = new AttributePiece("From");
        from.setDateInputFormat("yyyy-MM-dd");
        from.setDateOutputFormat("dd.MM.yyyy");
        SyntheticAttribute a = new SyntheticAttribute(1L, "a", List.of(new AttributePiece("Name"), from), dimension(Map.of("Name", "Concert", "From", "2026-05-01")), false,
                ", ");
        assertEquals("Concert, 01.05.2026", a.evaluate(element("4711"), false).toString());
    }

    @Test
    void aPieceWithAnInvalidDateFormatShowsItsValueAsItIs() {
        AttributePiece from = new AttributePiece("From");
        from.setDateInputFormat("yyyy-MM-dd");
        from.setDateOutputFormat("dd.MM.yyyy p");
        SyntheticAttribute a = new SyntheticAttribute(1L, "a", List.of(new AttributePiece("Name"), from), dimension(Map.of("Name", "Concert", "From", "2026-05-01")), false,
                ", ");
        assertEquals("Concert, 2026-05-01", a.evaluate(element("4711"), false).toString());
        List<String> invalid = SyntheticAttribute.invalidDateFormats(List.of(new AttributePiece("Name"), from));
        assertEquals(1, invalid.size());
        assertEquals(true, invalid.get(0).startsWith("'dd.MM.yyyy p'"), invalid.get(0));
        from.setDateOutputFormat("dd.MM.yyyy");
        assertEquals(List.of(), SyntheticAttribute.invalidDateFormats(List.of(from)));
    }

    @Test
    void theElementNameWithOnlyAnInputFormatIsShownAsADate() {
        AttributePiece name = new AttributePiece(null);
        name.setDateInputFormat("yyyyMMdd");
        SyntheticAttribute a = new SyntheticAttribute(1L, "a", List.of(name), dimension(Map.of()), false, null);
        assertEquals("01.05.2026", a.evaluate(element("20260501"), false).toString());
    }

    @Test
    void aDateColumnSortsByItsDateNotByItsText() {
        AttributePiece from = new AttributePiece("From");
        from.setDateInputFormat("yyyy-MM-dd");
        from.setDateOutputFormat("dd.MM.yyyy");
        List<AttributePiece> pieces = List.of(new AttributePiece("Name"), from);
        SyntheticAttribute october = new SyntheticAttribute(1L, "a", pieces, dimension(Map.of("Name", "Concert", "From", "2026-10-31")), true, null);
        SyntheticAttribute november = new SyntheticAttribute(1L, "a", pieces, dimension(Map.of("Name", "Concert", "From", "2026-11-01")), true, null);
        assertEquals(List.of("Concert", "31.10.2026"), october.evaluateList(element("4711")));
        String first = october.evaluateSortList(element("4711")).get(1);
        String second = november.evaluateSortList(element("4711")).get(1);
        assertEquals(true, first.compareTo(second) < 0, first + " before " + second);
        assertEquals("Concert", october.evaluateSortList(element("4711")).get(0));
    }

    @Test
    void aMissingOrUnreadableDateSortsByItsText() {
        AttributePiece from = new AttributePiece("From");
        from.setDateInputFormat("yyyy-MM-dd");
        from.setDateOutputFormat("dd.MM.yyyy");
        List<AttributePiece> pieces = List.of(new AttributePiece("Name"), from);
        for (String value : new String[] { "", "tba", "31.10.2026" }) {
            SyntheticAttribute a = new SyntheticAttribute(1L, "a", pieces, dimension(Map.of("Name", "Concert", "From", value)), true, null);
            assertEquals(value, a.evaluateSortList(element("4711")).get(1));
            assertEquals(value, a.evaluateList(element("4711")).get(1));
        }
    }
}
