package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/** The conversion of composite attributes stored with literal text pieces ({@link ManagedAttribute#dropTextPieces}). */
class ManagedAttributeTextPiecesTest {

    private static Element content(String items) throws Exception {
        return XMLUtil.stringTojdom("<content>" + items + "</content>");
    }

    private static List<String> pieces(Element content) {
        return content.getChildren("item").stream().map(i -> i.getAttributes().isEmpty() ? i.getText() : "typed:" + i.getText()).collect(Collectors.toList());
    }

    @Test
    void oneSeparatorBecomesTheDelimiter() throws Exception {
        Element c = content("<item type='attribute' /><item type='text'>|</item><item type='attribute'>Name</item><item type='text'>|</item><item type='attribute'>From</item>");
        assertEquals(" | ", ManagedAttribute.dropTextPieces(c, false, null));
        assertEquals(List.of("", "Name", "From"), pieces(c));
    }

    @Test
    void commaAndSemicolonGetNoSpaceBefore() throws Exception {
        assertEquals(", ", ManagedAttribute.dropTextPieces(content("<item type='attribute'>Name</item><item type='text'>,</item><item type='attribute'>From</item>"), false, ""));
        assertEquals("; ", ManagedAttribute.dropTextPieces(
                content("<item type='attribute'>Name</item><item type='text'>;</item><item type='attribute'>From</item><item type='text'>-</item><item type='attribute'>Time</item>"),
                false, " "));
    }

    @Test
    void emptyTextPiecesAreJustDropped() throws Exception {
        Element c = content("<item type='text' /><item type='attribute'>Name</item><item type='attribute'>From</item>");
        assertNull(ManagedAttribute.dropTextPieces(c, false, null));
        assertEquals(List.of("Name", "From"), pieces(c));
    }

    @Test
    void anExistingDelimiterAndMultiColumnKeepTheirDelimiter() throws Exception {
        String items = "<item type='attribute'>Name</item><item type='text'>,</item><item type='attribute'>From</item>";
        assertEquals("/", ManagedAttribute.dropTextPieces(content(items), false, "/"));
        Element c = content(items);
        assertNull(ManagedAttribute.dropTextPieces(c, true, null));
        assertEquals(List.of("Name", "From"), pieces(c));
    }

    @Test
    void aConvertedDefinitionDoesNotChange() throws Exception {
        Element c = content("<item>Name</item><item label='Start'>From</item>");
        assertEquals(", ", ManagedAttribute.dropTextPieces(c, false, ", "));
        assertEquals(2, c.getChildren("item").size());
        assertEquals("Start", c.getChildren("item").get(1).getAttributeValue("label"));
    }
}
