package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.ManagedAttribute;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IAttributeManager;
import com.proclos.joc.IElement;

/** Composite attributes evaluated outside the View editor ({@link CompositeAttributes}): for the REST API and the MCP tools. */
class CompositeAttributesTest {

    private static final String PRODUCT_SHEET = """
            <content>
              <item label="Product" />
              <item label="Article number">Article number</item>
              <item label="kWp">kWp</item>
            </content>""";

    /** A dimension named Product whose attributes have the given values for every element. */
    private static IAttributeManager dimension(Map<String, String> values) {
        return (IAttributeManager) Proxy.newProxyInstance(CompositeAttributesTest.class.getClassLoader(), new Class<?>[] { IAttributeManager.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("getName") || method.getName().equals("getFriendlyName")) {
                        return "Product";
                    }
                    if (!method.getName().equals("getAttributeByName") || !values.containsKey(args[0])) {
                        return null;
                    }
                    String name = (String) args[0];
                    return Proxy.newProxyInstance(CompositeAttributesTest.class.getClassLoader(), new Class<?>[] { IAttribute.class },
                            (p, m, a) -> m.getName().equals("evaluate") ? values.get(name)
                                    : m.getName().equals("evaluateList") ? List.of(values.get(name)) : m.getName().equals("toString") ? name : null);
                });
    }

    private static IElement element(String name) {
        return (IElement) Proxy.newProxyInstance(CompositeAttributesTest.class.getClassLoader(), new Class<?>[] { IElement.class },
                (proxy, method, args) -> method.getName().equals("getName") ? name : null);
    }

    private static ManagedAttribute attribute(String xml, boolean multiColumn, String delimiter) {
        ManagedAttribute a = new ManagedAttribute();
        a.setName("Product sheet");
        a.setXml(xml);
        a.setMultiColumn(multiColumn);
        a.setDelimiter(delimiter);
        return a;
    }

    @Test
    void piecesComeFromTheStoredXmlWithLabelsAndDateFormats() {
        List<AttributePiece> pieces = CompositeAttributes.pieces("""
                <content><item label="Adviser" /><item dateInputFormat="yyyy-MM-dd" dateOutputFormat="dd.MM.yyyy">Since</item></content>""");
        assertEquals(2, pieces.size());
        assertNull(pieces.get(0).getValue());
        assertEquals("Adviser", pieces.get(0).getLabel());
        assertEquals("Since", pieces.get(1).getValue());
        assertEquals("dd.MM.yyyy", pieces.get(1).getDateOutputFormat());
    }

    @Test
    void withoutContentTheAttributeIsTheElementName() {
        List<AttributePiece> pieces = CompositeAttributes.pieces(null);
        assertEquals(1, pieces.size());
        assertNull(pieces.get(0).getValue());
    }

    @Test
    void unreadableContentIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CompositeAttributes.pieces("<content><item>"));
    }

    @Test
    void aMultiColumnAttributeGivesOneValuePerColumn() {
        SyntheticAttribute a = CompositeAttributes.evaluable(attribute(PRODUCT_SHEET, true, null), dimension(Map.of("Article number", "HS-PV10")));
        assertEquals(List.of("Product", "Article number", "kWp"), CompositeAttributes.columns(a));
        // kWp has no attribute in this dimension: an empty column, in its place
        assertEquals(List.of("PV 10 kWp", "HS-PV10", ""), CompositeAttributes.values(a, element("PV 10 kWp")));
    }

    @Test
    void aOneLabelAttributeJoinsItsPiecesByTheDelimiter() {
        SyntheticAttribute a = CompositeAttributes.evaluable(attribute("<content><item>Postcode</item><item /></content>", false, " "),
                dimension(Map.of("Postcode", "1210")));
        assertEquals(List.of("Product sheet"), CompositeAttributes.columns(a));
        assertEquals(List.of("1210 Vienna 21 Floridsdorf"), CompositeAttributes.values(a, element("Vienna 21 Floridsdorf")));
    }
}
