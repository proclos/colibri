package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringWriter;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.core.TreeDimension;

/**
 * The OLAP API shows an attribute value as a View does: both go through {@link IAttribute#evaluate}, whose one text rule
 * is {@link IAttribute#text} (a numeric value reads {@code 10.0}).
 */
public class AttributeTextTest {

    /** Product: a with kW 10 and Code A-1, b without values. */
    public static IDimension product() throws Exception {
        TreeDimension dim = new TreeDimension("Product");
        dim.addBaseElement("a", ElementType.ELEMENT_NUMERIC);
        dim.addBaseElement("b", ElementType.ELEMENT_NUMERIC);
        IAttribute kw = dim.addAttribute("kW", ElementType.ELEMENT_NUMERIC);
        IAttribute code = dim.addAttribute("Code", ElementType.ELEMENT_STRING);
        dim.addAttributeValues(kw, new IElement[] { dim.getElementByName("a") }, new Object[] { 10.0 });
        dim.addAttributeValues(code, new IElement[] { dim.getElementByName("a") }, new Object[] { "A-1" });
        return dim;
    }

    /** The text a View shows for the attribute: a composite attribute of that one piece. */
    public static String view(IDimension dim, String attribute, String element) {
        SyntheticAttribute shown = new SyntheticAttribute(-1L, "shown", List.of(new AttributePiece(attribute)), dim, false, "");
        return shown.evaluate(dim.getElementByName(element), false).toString();
    }

    @Test
    void theTextRule() {
        assertEquals("", IAttribute.text(null));
        assertEquals("10.0", IAttribute.text(10.0));
        assertEquals("A-1", IAttribute.text("A-1"));
    }

    @Test
    void elementsReadsAsTheView() throws Exception {
        IDimension dim = product();
        assertEquals("10.0", view(dim, "kW", "a"));
        assertEquals(List.of(view(dim, "kW", "a")), DimensionResource.attributeReader(null, dim, "kW").apply(dim.getElementByName("a")));
        assertEquals(List.of(view(dim, "Code", "a")), DimensionResource.attributeReader(null, dim, "Code").apply(dim.getElementByName("a")));
        assertEquals(List.of(), DimensionResource.attributeReader(null, dim, "kW").apply(dim.getElementByName("b")), "no value, no entry");
    }

    @Test
    void queryReadsAsTheView() throws Exception {
        IDimension dim = product();
        assertEquals("{\"attributes\":{\"kW\":\"10.0\",\"Code\":\"A-1\"}}", query(dim, "a"));
        assertEquals("{\"attributes\":{}}", query(dim, "b"));
    }

    private static String query(IDimension dim, String element) throws Exception {
        StringWriter out = new StringWriter();
        try (JsonGenerator json = new JsonFactory().createGenerator(out)) {
            json.writeStartObject();
            DimensionQuery.writeAttributes(json, dim.getElementByName(element), List.of(dim.getAttributeByName("kW"), dim.getAttributeByName("Code")));
            json.writeEndObject();
        }
        return out.toString();
    }
}
