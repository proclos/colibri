package com.proclos.colibriweb.entity.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.util.XMLUtil;

/**
 * An export (project file, backup) writes a component's configuration in the latest notation: the type's configurator converts
 * it (component registry and class looked up as the engine does), what is stored stays as it is.
 */
class ComponentExportTest {

    private static String print(Element element) {
        return new XMLOutputter(Format.getCompactFormat()).outputString(element);
    }

    private static <T extends Component> T component(T component, String type, String xml) throws Exception {
        component.setName("c");
        component.setType(type);
        component.setComponentXML(xml);
        return component;
    }

    @Test
    void anExtractIsExportedWithTheConditionsInBlocks() throws Exception {
        String stored = "<extract name=\"c\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Location\">"
                + "<condition type=\"accept\" operator=\"equal\" value=\"Oper\" attribute=\"Typ\" /></dimension></query></extract>";
        Extract extract = component(new Extract(), "Dimension", stored);
        assertEquals("<extract name=\"c\" type=\"Dimension\"><connection nameref=\"olap\" /><query><dimension name=\"Location\"><conditions>"
                + "<condition type=\"accept\" operator=\"equal\" value=\"Oper\" attribute=\"Typ\" /></conditions></dimension></query></extract>",
                print(extract.toXml()));
        assertEquals(stored, extract.getComponentXML(), "what is stored is not changed");
    }

    @Test
    void aJobIsExportedWithItsVariablesAndExecutionsGrouped() throws Exception {
        Job job = component(new Job(), "Standard",
                "<job name=\"c\" type=\"Standard\"><variable name=\"v\" value=\"1\" /><execution nameref=\"t\" type=\"transform\" /></job>");
        assertEquals("<job name=\"c\" type=\"Standard\"><variables><variable name=\"v\" value=\"1\" /></variables>"
                + "<executions><execution nameref=\"t\" type=\"transform\" /></executions></job>", print(job.toXml()));
    }

    @Test
    void theLatestNotationIsExportedUnchanged() throws Exception {
        String xml = "<transform name=\"c\" type=\"TreeFH\"><sources><source nameref=\"s\" /></sources><target><levels /></target></transform>";
        assertEquals(xml, print(component(new Transform(), "TreeFH", xml).toXml()));
    }

    @Test
    void anUnknownTypeIsExportedAsStored() throws Exception {
        String xml = "<extract name=\"c\" type=\"NoSuchType\"><condition operator=\"equal\" value=\"x\" /></extract>";
        assertEquals(xml, print(component(new Extract(), "NoSuchType", xml).toXml()));
        assertEquals(print(XMLUtil.stringTojdom(xml)), print(component(new Extract(), "NoSuchType", xml).toLatestNotation(XMLUtil.stringTojdom(xml))));
    }
}
