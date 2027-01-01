package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.ManagedAttribute;

/** describe_cube's line on a composite attribute ({@link CubeProfile#compositeLine}). */
class CubeProfileCompositeTest {

    private static ManagedAttribute attribute(long id, String xml, boolean multiColumn, String delimiter, String description) {
        ManagedAttribute a = new ManagedAttribute();
        a.setId(id);
        a.setName("Product sheet");
        a.setXml(xml);
        a.setMultiColumn(multiColumn);
        a.setDelimiter(delimiter);
        a.setDescription(description);
        return a;
    }

    @Test
    void aMultiColumnAttributeListsItsColumns() {
        ManagedAttribute sheet = attribute(7, """
                <content><item label="Product" /><item label="Article number">Article number</item>
                <item label="From" dateInputFormat="yyyy-MM-dd" dateOutputFormat="dd.MM.yyyy">Start</item></content>""", true, null,
                "A product with its article number\n and size.");
        assertEquals("Product sheet (id 7): columns Product (the element's name), Article number, From (Start) as a date dd.MM.yyyy"
                + " — A product with its article number and size.", CubeProfile.compositeLine(sheet));
    }

    @Test
    void aOneLabelAttributeNamesItsPiecesAndDelimiter() {
        assertEquals("Product sheet (id 8): one label of Postcode + the element's name, joined by \" \"",
                CubeProfile.compositeLine(attribute(8, "<content><item>Postcode</item><item /></content>", false, null, null)));
        assertEquals("Product sheet (id 9): one label of the element's name + States, joined by \" – \"",
                CubeProfile.compositeLine(attribute(9, "<content><item /><item>States</item></content>", false, " – ", "")));
    }
}
