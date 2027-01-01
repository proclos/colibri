package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

/**
 * The labels of an element's columns ({@link ElementInfo#getLabels()}, {@link ElementInfo#getLabel()}): what the Excel
 * export writes into the follow-up rows, where the table leaves the repeated coordinates blank.
 */
class ElementInfoLabelTest {

    private static IElement element(String name) {
        return (IElement) Proxy.newProxyInstance(ElementInfoLabelTest.class.getClassLoader(), new Class<?>[] { IElement.class },
                (proxy, method, args) -> method.getName().equals("getName") ? name : null);
    }

    /** An attribute shown in one column per piece: evaluateList gives the pieces, evaluate the joined text. */
    private static IAttribute multiColumn(List<String> pieces) {
        return (IAttribute) Proxy.newProxyInstance(ElementInfoLabelTest.class.getClassLoader(), new Class<?>[] { IAttribute.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "evaluateList" -> pieces;
                case "evaluate" -> String.join(" - ", pieces);
                case "isMultiColumn" -> true;
                default -> null;
                });
    }

    /** The column infos of a follow-up row: the element's own column and one attribute column per further piece. */
    private static List<ElementInfo> placeholderColumns(IElement element, IAttribute attribute, int columns) {
        ElementInfo info = new ElementInfo(new ElementWrapper(element, new String[0]), attribute, true, false, true, null);
        info.setExpandMultiColumn(true);
        List<ElementInfo> result = new java.util.ArrayList<>(List.of(info));
        for (int k = 1; k < columns; k++) {
            ElementInfo column = info.getAttributeInfo();
            column.setColId(k);
            result.add(column);
        }
        return result;
    }

    @Test
    void eachColumnOfAPlaceholderGetsItsOwnPiece() {
        List<ElementInfo> columns = placeholderColumns(element("e4711"), multiColumn(List.of("4711", "Concert")), 2);
        assertEquals("4711", columns.get(0).getLabel());
        assertEquals("Concert", columns.get(1).getLabel());
    }

    @Test
    void notTheJoinedTextOfToString() {
        List<ElementInfo> columns = placeholderColumns(element("e4711"), multiColumn(List.of("4711", "Concert")), 2);
        assertEquals("4711 - Concert", columns.get(1).toString()); // what the export wrote before
    }

    @Test
    void whereOnlyTheNameStandsTheLabelIs() {
        List<ElementInfo> columns = placeholderColumns(element("Wien"), multiColumn(List.of("Wien")), 1);
        assertEquals(List.of("Wien"), columns.get(0).getLabels());
        assertEquals("Wien", columns.get(0).getLabel());
    }

    @Test
    void theTableShowsTheSameLabelsForARowThatIsNoPlaceholder() {
        ElementInfo info = new ElementInfo(new ElementWrapper(element("e4711"), new String[0]), multiColumn(List.of("4711", "Concert")), true, false, false,
                null);
        info.setExpandMultiColumn(true);
        assertEquals(info.getLabels(), info.getDisplayData());
    }
}
