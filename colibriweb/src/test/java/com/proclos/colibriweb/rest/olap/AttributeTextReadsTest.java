package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;

/** The reads without a View show an attribute value as a View does ({@link IAttribute#evaluate}, {@link IAttribute#text}). */
class AttributeTextReadsTest {

    @Test
    void toolsReadAsTheView() throws Exception {
        IDimension dim = AttributeTextTest.product();
        IAttribute kw = dim.getAttributeByName("kW");
        assertEquals(AttributeTextTest.view(dim, "kW", "a"), ElementNames.attributeText(dim.getElementByName("a"), kw), "read_attributes");
        assertEquals("", ElementNames.attributeText(dim.getElementByName("b"), kw));
        assertEquals("", ElementNames.attributeText(null, kw));
        assertEquals(AttributeTextTest.view(dim, "Code", "a"), CubeProfile.attributeText(dim, "a", dim.getAttributeByName("Code")), "describe_cube");
        assertNull(CubeProfile.attributeText(dim, "b", kw), "no value: left out of the profile");
    }
}
