package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

class DimensionQueryTest {

    /** Alle > Wien (Staatsoper, Volksoper), Graz (Oper Graz); Staatsoper also below Opern (weight 0.5). Attribute Typ on venues. */
    private static TreeManager location() {
        TreeManager tree = new TreeManager("Location");
        tree.setAutoCommit(false);
        IAttribute typ = tree.addAttribute("Typ", ElementType.ELEMENT_STRING);
        IElement alle = tree.addBaseElement("Alle", ElementType.ELEMENT_CONSOLIDATED);
        IElement wien = tree.addBaseElement("Wien", ElementType.ELEMENT_CONSOLIDATED);
        IElement graz = tree.addBaseElement("Graz", ElementType.ELEMENT_CONSOLIDATED);
        IElement opern = tree.addBaseElement("Opern", ElementType.ELEMENT_CONSOLIDATED);
        tree.addConsolidation(alle, wien, 1.0);
        tree.addConsolidation(alle, graz, 1.0);
        String[][] venues = { { "Staatsoper", "Wien", "Oper" }, { "Volksoper", "Wien", "Oper" }, { "Oper Graz", "Graz", "Oper" } };
        for (String[] v : venues) {
            IElement venue = tree.addBaseElement(v[0], ElementType.ELEMENT_NUMERIC);
            tree.addConsolidation(tree.getElementByName(v[1]), venue, 1.0);
            tree.addAttributeValue(typ, venue, v[2]);
        }
        tree.addConsolidation(opern, tree.getElementByName("Staatsoper"), 0.5);
        tree.commitConsolidations();
        tree.commitAttributeValues();
        return tree;
    }

    private static JsonNode query(TreeManager dim, String filter, String format, List<String> attributes, boolean countOnly, int offset,
            Integer limit) throws Exception {
        var definition = DimensionQuery.definition(dim.getName(), filter);
        List<IElement> selected = DimensionQuery.select(dim, definition);
        StringWriter out = new StringWriter();
        try (JsonGenerator json = new JsonFactory().createGenerator(out)) {
            DimensionQuery.write(json, dim, selected, DimensionQuery.databaseIds(location()), DimensionQuery.attributes(dim, attributes), DimensionQuery.Format.valueOf(format),
                    countOnly, offset, limit);
        }
        return new ObjectMapper().readTree(out.toString());
    }

    @Test
    void withoutAFilterTheTreeIsComplete() throws Exception {
        JsonNode r = query(location(), null, "TREE", null, false, 0, null);
        assertEquals(7, r.get("count").asInt());
        JsonNode roots = r.get("roots");
        assertEquals(2, roots.size()); // Alle and Opern
        assertEquals("Alle", roots.get(0).get("name").asText());
        JsonNode wien = roots.get(0).get("children").get(0);
        assertEquals("Wien", wien.get("name").asText());
        assertEquals(1.0, wien.get("weight").asDouble());
        assertEquals(List.of("Staatsoper", "Volksoper"), List.of(wien.get("children").get(0).get("name").asText(),
                wien.get("children").get(1).get("name").asText()));
        JsonNode opern = roots.get(1);
        assertEquals(0.5, opern.get("children").get(0).get("weight").asDouble()); // the second parent's own weight
        assertFalse(roots.get(0).has("weight"));
    }

    @Test
    void aBareConditionSelectsLikeAnExtract() throws Exception {
        JsonNode r = query(location(), "<condition type=\"accept\" operator=\"equal\" value=\"Wien\" mode=\"rootToBases\"/>", "TREE",
                List.of("Typ"), false, 0, null);
        assertEquals(4, r.get("count").asInt()); // Alle, Wien and Wien's two bases
        JsonNode alle = r.get("roots").get(0);
        assertEquals("Alle", alle.get("name").asText());
        assertEquals(1, alle.get("children").size());
        JsonNode staatsoper = alle.get("children").get(0).get("children").get(0);
        assertEquals("Oper", staatsoper.get("attributes").get("Typ").asText());
        assertEquals(0, alle.get("attributes").size()); // no value, no entry
    }

    @Test
    void aDimensionElementWithBlocksIsAccepted() throws Exception {
        String filter = "<dimension name=\"ignored\"><conditions><condition type=\"accept\" operator=\"equal\" value=\"Oper Graz\" mode=\"onlyNodes\"/></conditions>"
                + "<conditions><condition type=\"accept\" operator=\"equal\" value=\"Volksoper\" mode=\"onlyNodes\"/></conditions></dimension>";
        JsonNode r = query(location(), filter, "FLAT", null, false, 0, null);
        assertEquals(2, r.get("count").asInt()); // blocks united
        assertEquals("Volksoper", r.get("elements").get(0).get("name").asText()); // the dimension's order
        assertEquals(0, r.get("elements").get(0).get("parents").size()); // its parent is not selected
    }

    @Test
    void anAttributeConditionFilters() throws Exception {
        JsonNode r = query(location(), "<condition type=\"accept\" attribute=\"Typ\" operator=\"equal\" value=\"Oper\" mode=\"onlyBases\"/>",
                "FLAT", null, true, 0, null);
        assertEquals(3, r.get("count").asInt());
        assertFalse(r.has("elements"));
    }

    @Test
    void flatListsParentsWithWeightsAndPages() throws Exception {
        JsonNode r = query(location(), null, "FLAT", List.of("*"), false, 4, 1);
        assertEquals(7, r.get("count").asInt());
        assertEquals(1, r.get("elements").size());
        assertTrue(r.get("truncated").asBoolean());
        JsonNode staatsoper = r.get("elements").get(0);
        assertEquals("Staatsoper", staatsoper.get("name").asText());
        assertEquals(2, staatsoper.get("parents").size());
        assertEquals(0, staatsoper.get("childCount").asInt());
        assertEquals("Oper", staatsoper.get("attributes").get("Typ").asText());
    }

    @Test
    void scriptsDoctypesAndBrokenXmlAreRefused() {
        assertEquals(400, assertThrows(OlapApiException.class, () -> DimensionQuery.definition("Location",
                "<condition type=\"accept\" operator=\"script\" value=\"x\"/>")).getStatus().getStatusCode());
        assertEquals(400, assertThrows(OlapApiException.class, () -> DimensionQuery.definition("Location",
                "<!DOCTYPE d [<!ENTITY x \"y\">]><dimension><condition type=\"accept\" operator=\"equal\" value=\"&x;\"/></dimension>"))
                .getStatus().getStatusCode());
        assertEquals(400, assertThrows(OlapApiException.class, () -> DimensionQuery.definition("Location", "<condition")).getStatus()
                .getStatusCode());
        assertEquals(400, assertThrows(OlapApiException.class, () -> DimensionQuery.definition("Location", "<accept value=\"x\"/>"))
                .getStatus().getStatusCode());
        assertEquals(400, assertThrows(OlapApiException.class, () -> DimensionQuery.attributes(location(), List.of("Nope"))).getStatus()
                .getStatusCode());
    }

    /** The tree of a restricted user numbers its elements itself: the ids are the database's, and an element it doesn't have has none. */
    @Test
    void idsAreTheDatabases() throws Exception {
        TreeManager database = location();
        TreeManager restricted = new TreeManager("Location");
        restricted.setAutoCommit(false);
        restricted.addConsolidation(restricted.addBaseElement("Mine", ElementType.ELEMENT_CONSOLIDATED),
                restricted.addBaseElement("Volksoper", ElementType.ELEMENT_NUMERIC), 1.0);
        restricted.commitConsolidations();
        Long id = database.getElementByName("Volksoper").getId();
        assertFalse(id.equals(restricted.getElementByName("Volksoper").getId())); // else this test shows nothing
        for (String format : List.of("TREE", "FLAT")) {
            JsonNode r = query(restricted, null, format, null, false, 0, null);
            JsonNode mine = r.get("TREE".equals(format) ? "roots" : "elements").get(0);
            JsonNode volksoper = "TREE".equals(format) ? mine.get("children").get(0) : r.get("elements").get(1);
            assertEquals("Mine", mine.get("name").asText());
            assertFalse(mine.has("id"));
            assertEquals("Volksoper", volksoper.get("name").asText());
            assertEquals(id.longValue(), volksoper.get("id").asLong());
        }
    }
}
