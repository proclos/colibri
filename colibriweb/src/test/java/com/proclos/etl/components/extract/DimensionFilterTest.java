/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.etl.components.extract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.junit.jupiter.api.Test;

import com.proclos.etl.components.config.extract.CubeExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionExtractConfigurator;
import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.config.transform.TreeViewConfigurator;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * The dimension filter as the OLAP extracts, the tree transforms and KJUB (dynamic elements, access rules) use it:
 * the rules of a block are applied in order, and the results of several blocks are united. The example is the one of the user documentation:
 *
 * <pre>
 * Alle
 *   Wien: Staatsoper (Oper), Volksoper (Oper), Burgtheater (Theater)
 *   Graz: Oper Graz (Oper), Schauspielhaus (Theater)
 * </pre>
 *
 * with the attributes Typ and Stadt on the venues.
 */
class DimensionFilterTest {

    private static final Set<String> EVERYTHING = Set.of("Alle", "Wien", "Graz", "Staatsoper", "Volksoper", "Burgtheater", "Oper Graz", "Schauspielhaus");

    private static TreeManager location() {
        TreeManager tree = new TreeManager("Location");
        tree.setAutoCommit(false);
        IAttribute typ = tree.addAttribute("Typ", ElementType.ELEMENT_STRING);
        IAttribute stadt = tree.addAttribute("Stadt", ElementType.ELEMENT_STRING);
        IElement alle = tree.addBaseElement("Alle", ElementType.ELEMENT_CONSOLIDATED);
        String[][] venues = { { "Staatsoper", "Oper", "Wien" }, { "Volksoper", "Oper", "Wien" }, { "Burgtheater", "Theater", "Wien" },
                { "Oper Graz", "Oper", "Graz" }, { "Schauspielhaus", "Theater", "Graz" } };
        for (String city : new String[] { "Wien", "Graz" }) {
            tree.addConsolidation(alle, tree.addBaseElement(city, ElementType.ELEMENT_CONSOLIDATED), 1.0);
        }
        for (String[] v : venues) {
            IElement venue = tree.addBaseElement(v[0], ElementType.ELEMENT_NUMERIC);
            tree.addConsolidation(tree.getElementByName(v[2]), venue, 1.0);
            tree.addAttributeValue(typ, venue, v[1]);
            tree.addAttributeValue(stadt, venue, v[2]);
        }
        tree.commitConsolidations();
        tree.commitAttributeValues();
        return tree;
    }

    /** A rule on an attribute's value, matching the elements themselves. */
    private static Element rule(String type, String attribute, String value) {
        return rule(type, attribute, "equal", value, "onlyNodes");
    }

    private static Element rule(String type, String attribute, String operator, String value, String mode) {
        Element condition = new Element("condition");
        condition.setAttribute("type", type);
        condition.setAttribute("operator", operator);
        condition.setAttribute("value", value);
        condition.setAttribute("mode", mode);
        if (attribute != null) {
            condition.setAttribute("attribute", attribute);
        }
        return condition;
    }

    private static DimensionFilter filter(Element... rules) throws Exception {
        Element dimension = new Element("dimension");
        dimension.setAttribute("name", "Location");
        for (Element rule : rules) {
            dimension.addContent(rule);
        }
        DimensionFilter filter = new DimensionFilter(location(), new DimensionFilterDefinition(null, dimension, null));
        if (!filter.isEmpty()) {
            filter.configure();
        }
        return filter;
    }

    private static Set<String> result(Element... rules) throws Exception {
        return filter(rules).getElementSet().stream().map(IElement::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> names(String... names) {
        return new TreeSet<>(Set.of(names));
    }

    private static Set<String> everythingExcept(String... names) {
        Set<String> result = new TreeSet<>(EVERYTHING);
        result.removeAll(Set.of(names));
        return result;
    }

    @Test
    void theResultIsInTheDimensionsOrderNotTheRules() throws Exception {
        // Graz accepted before the theatres: the result still lists the dimension's order (one pass over it since 2026-11-25)
        List<String> order = filter(rule("accept", "Stadt", "Graz"), rule("accept", "Typ", "Theater")).getElementSet().stream().map(IElement::getName)
                .toList();
        assertEquals(List.of("Burgtheater", "Oper Graz", "Schauspielhaus"), order);
    }

    // --- rules in order -------------------------------------------------------------------------------------------

    @Test
    void withoutRulesEverythingIsSelected() throws Exception {
        assertEquals(new TreeSet<>(EVERYTHING), result());
    }

    @Test
    void aFirstAcceptStartsWithNothing() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), result(rule("accept", "Typ", "Oper")));
    }

    @Test
    void aFirstDenyStartsWithEverything() throws Exception {
        assertEquals(everythingExcept("Oper Graz", "Schauspielhaus"), result(rule("deny", "Stadt", "Graz")));
    }

    @Test
    void aDenyRemovesFromWhatWasAcceptedBefore() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper"), result(rule("accept", "Typ", "Oper"), rule("deny", "Stadt", "Graz")));
    }

    @Test
    void theOrderOfTheRulesMatters() throws Exception {
        // starts with everything, removes Graz' venues, then adds the operas again -- the one in Graz included
        assertEquals(everythingExcept("Schauspielhaus"), result(rule("deny", "Stadt", "Graz"), rule("accept", "Typ", "Oper")));
    }

    @Test
    void twoAcceptsAddUpWhateverTheirAttribute() throws Exception {
        // "or", not "and": there is no way to say "operas in Graz" with accept rules
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz", "Schauspielhaus"), result(rule("accept", "Typ", "Oper"), rule("accept", "Stadt", "Graz")));
    }

    @Test
    void rulesOnTheNameAndOnAttributesShareOneList() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper", "Burgtheater"),
                result(rule("accept", "Stadt", "Wien"), rule("accept", null, "contains", "burg", "onlyNodes")));
        assertEquals(names("Staatsoper", "Volksoper"),
                result(rule("accept", "Stadt", "Wien"), rule("deny", null, "contains", "burg", "onlyNodes")));
    }

    @Test
    void matchesAreTheElementsTheAcceptRulesFound() throws Exception {
        DimensionFilter filter = filter(rule("accept", "Typ", "Oper"), rule("deny", "Stadt", "Graz"));
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), new TreeSet<>(filter.getMatches()));
    }

    @Test
    void conditionsAreNotGroupedByAttributeAnyMore() throws Exception {
        // with the former type="OR" the Stadt group, starting with deny, brought back nearly everything
        Element dimension = new Element("dimension");
        dimension.setAttribute("name", "Location");
        dimension.setAttribute("type", "OR");
        dimension.addContent(rule("accept", "Typ", "Oper"));
        dimension.addContent(rule("deny", "Stadt", "Graz"));
        DimensionFilter filter = new DimensionFilter(location(), new DimensionFilterDefinition(null, dimension, null));
        filter.configure();
        assertEquals(names("Staatsoper", "Volksoper"), filter.getElementSet().stream().map(IElement::getName).collect(Collectors.toCollection(TreeSet::new)));
    }

    // --- older configurations are converted when a component is loaded or run --------------------------------------

    private static Element parse(String xml) throws Exception {
        return XMLUtil.stringTojdom(xml);
    }

    private static String print(Element element) {
        return new XMLOutputter(Format.getCompactFormat()).outputString(element);
    }

    @Test
    void extractsWrapConditionsUnderADimensionIntoOneBlock() throws Exception {
        Element extract = parse("<extract name='e' type='Dimension'><connection nameref='c'/><query><dimension name='Location'>"
                + "<condition type='accept' operator='equal' value='Oper' attribute='Typ'/><condition type='deny' operator='like' value='G.*'/>"
                + "</dimension></query></extract>");
        new DimensionExtractConfigurator().convertXml(extract);
        assertEquals("<extract name=\"e\" type=\"Dimension\"><connection nameref=\"c\" /><query><dimension name=\"Location\"><conditions>"
                + "<condition type=\"accept\" operator=\"equal\" value=\"Oper\" attribute=\"Typ\" />"
                // a "like" without ignoreCase keeps its former case sensitive behaviour (an older conversion)
                + "<condition type=\"deny\" operator=\"like\" value=\"G.*\" ignoreCase=\"false\" /></conditions></dimension></query></extract>", print(extract));

        String converted = print(extract);
        new DimensionExtractConfigurator().convertXml(extract);
        assertEquals(converted, print(extract)); // converting again changes nothing
    }

    @Test
    void cubeExtractsConvertEveryDimension() throws Exception {
        Element extract = parse("<extract name='e' type='Cube'><query><cube name='C'/><dimensions><dimension name='A'><condition operator='equal' value='x'/></dimension>"
                + "<dimension name='B'/><dimension name='D'><conditions><condition operator='equal' value='y'/></conditions></dimension></dimensions></query></extract>");
        new CubeExtractConfigurator().convertXml(extract);
        assertEquals("<extract name=\"e\" type=\"Cube\"><query><cube name=\"C\" /><dimensions><dimension name=\"A\"><conditions><condition operator=\"equal\" value=\"x\" />"
                + "</conditions></dimension><dimension name=\"B\" /><dimension name=\"D\"><conditions><condition operator=\"equal\" value=\"y\" /></conditions></dimension>"
                + "</dimensions></query></extract>", print(extract));
    }

    @Test
    void treeTransformsWrapConditionsAndDropTheAttributesOfTheFormerGrouping() throws Exception {
        Element transform = parse("<transform name='t' type='TreeView'><sources><source nameref='s'/></sources><query type='OR'>"
                + "<condition type='accept' operator='equal' value='Oper' attribute='Typ' logicaloperator='AND'/></query></transform>");
        new TreeViewConfigurator().convertXml(transform);
        assertEquals("<transform name=\"t\" type=\"TreeView\"><sources><source nameref=\"s\" /></sources><query><conditions>"
                + "<condition type=\"accept\" operator=\"equal\" value=\"Oper\" attribute=\"Typ\" /></conditions></query></transform>", print(transform));
    }

    @Test
    void aConvertedConfigurationGivesTheSameResult() throws Exception {
        Element dimension = new Element("dimension");
        dimension.setAttribute("name", "Location");
        dimension.addContent(rule("accept", "Typ", "Oper"));
        dimension.addContent(rule("deny", "Stadt", "Graz"));
        Element query = new Element("query").addContent(dimension);
        new DimensionExtractConfigurator().convertXml(new Element("extract").addContent(query));
        assertEquals(1, dimension.getChildren("conditions").size());
        assertEquals(0, dimension.getChildren("condition").size());
        DimensionFilter filter = new DimensionFilter(location(), new DimensionFilterDefinition(null, dimension, null));
        filter.configure();
        assertEquals(names("Staatsoper", "Volksoper"), filter.getElementSet().stream().map(IElement::getName).collect(Collectors.toCollection(TreeSet::new)));
    }

    // --- restrict ("keep only"): keeps of the result so far what the rule selects ---------------------------------

    @Test
    void aRestrictAfterAnAcceptIsAnAnd() throws Exception {
        assertEquals(names("Oper Graz"), result(rule("accept", "Typ", "Oper"), rule("restrict", "Stadt", "Graz")));
    }

    @Test
    void aFirstRestrictStartsWithEverything() throws Exception {
        assertEquals(names("Oper Graz", "Schauspielhaus"), result(rule("restrict", "Stadt", "Graz")));
        assertEquals(names("Oper Graz"), result(rule("restrict", "Stadt", "Graz"), rule("restrict", "Typ", "Oper")));
    }

    @Test
    void restrictAcceptAndDenyWorkInOrder() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper"), result(rule("restrict", "Stadt", "Wien"), rule("deny", "Typ", "Theater")));
        // what is accepted after a restrict is not narrowed by it
        assertEquals(names("Oper Graz", "Burgtheater"),
                result(rule("accept", "Typ", "Oper"), rule("restrict", "Stadt", "Graz"), rule("accept", null, "equal", "Burgtheater", "onlyNodes")));
    }

    @Test
    void aRestrictThatSelectsNothingLeavesNothing() throws Exception {
        assertEquals(names(), result(rule("accept", "Typ", "Oper"), rule("restrict", "Stadt", "Linz")));
    }

    @Test
    void aRestrictUsesItsWholeSelectionWhateverTheMode() throws Exception {
        // everything in or above Wien, of everything: the mode's selection is applied as one set, not piece by piece
        assertEquals(names("Alle", "Wien", "Staatsoper", "Volksoper", "Burgtheater"), result(rule("restrict", null, "equal", "Wien", "rootToBases")));
        assertEquals(names("Staatsoper", "Volksoper"),
                result(rule("accept", "Typ", "Oper"), rule("restrict", null, "equal", "Wien", "nodesToBases")));
        assertEquals(names("Alle", "Wien"), result(rule("restrict", null, "equal", "Staatsoper", "rootToConsolidates")));
        assertEquals(names("Alle"), result(rule("restrict", null, "equal", "Staatsoper", "onlyRoots")));
    }

    @Test
    void matchesIncludeWhatRestrictRulesFound() throws Exception {
        DimensionFilter filter = filter(rule("accept", "Typ", "Oper"), rule("restrict", "Stadt", "Graz"));
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz", "Schauspielhaus"), new TreeSet<>(filter.getMatches()));
    }

    // --- blocks: each a list of rules in order; the result is what any block yields -------------------------------

    private static Element block(Element... rules) {
        Element conditions = new Element("conditions");
        for (Element rule : rules) {
            conditions.addContent(rule);
        }
        return conditions;
    }

    @Test
    void theResultsOfBlocksAreUnited() throws Exception {
        // (operas except Graz) or (theatres except Wien): one list cannot say this, a later deny cuts into everything before it
        assertEquals(names("Staatsoper", "Volksoper", "Schauspielhaus"),
                result(block(rule("accept", "Typ", "Oper"), rule("deny", "Stadt", "Graz")), block(rule("accept", "Typ", "Theater"), rule("deny", "Stadt", "Wien"))));
        assertEquals(names("Oper Graz", "Burgtheater"), result(block(rule("accept", "Typ", "Oper"), rule("restrict", "Stadt", "Graz")),
                block(rule("accept", "Stadt", "Wien"), rule("restrict", "Typ", "Theater"))));
    }

    @Test
    void eachBlockHasItsOwnStartingPoint() throws Exception {
        // the second block starts with everything (first rule deny) whatever the first block did
        assertEquals(everythingExcept("Burgtheater", "Schauspielhaus"), result(block(rule("accept", "Typ", "Oper")), block(rule("deny", "Typ", "Theater"))));
    }

    @Test
    void aSingleBlockIsTheSameAsRulesWithoutBlock() throws Exception {
        assertEquals(result(rule("accept", "Typ", "Oper"), rule("deny", "Stadt", "Graz")), result(block(rule("accept", "Typ", "Oper"), rule("deny", "Stadt", "Graz"))));
    }

    @Test
    void rulesWithoutBlockAreOneBlockNextToTheOthers() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz", "Schauspielhaus"),
                result(rule("accept", "Typ", "Oper"), block(rule("accept", "Stadt", "Graz"), rule("restrict", "Typ", "Theater"))));
    }

    @Test
    void anEmptyBlockAddsNothing() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), result(block(rule("accept", "Typ", "Oper")), block()));
        assertEquals(new TreeSet<>(EVERYTHING), result(block(), block()));
    }

    @Test
    void matchesComeFromAllBlocks() throws Exception {
        DimensionFilter filter = filter(block(rule("accept", "Typ", "Oper")), block(rule("accept", null, "equal", "Burgtheater", "onlyNodes")));
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz", "Burgtheater"), new TreeSet<>(filter.getMatches()));
    }

    // --- hierarchy modes: which elements, relative to the matching ones, a rule takes --------------------------

    private static Set<String> accept(String element, String mode) throws Exception {
        return result(rule("accept", null, "equal", element, mode));
    }

    @Test
    void modesOfAnAcceptOnAConsolidatedElement() throws Exception {
        assertEquals(names("Wien"), accept("Wien", "onlyNodes"));
        assertEquals(names("Wien", "Staatsoper", "Volksoper", "Burgtheater"), accept("Wien", "nodesToBases"));
        assertEquals(names("Alle", "Wien"), accept("Wien", "rootToNodes"));
        assertEquals(names("Alle", "Wien", "Staatsoper", "Volksoper", "Burgtheater"), accept("Wien", "rootToBases"));
        assertEquals(names("Staatsoper", "Volksoper", "Burgtheater"), accept("Wien", "onlyBases"));
        assertEquals(names("Alle"), accept("Wien", "onlyRoots"));
        assertEquals(names("Alle", "Wien"), accept("Wien", "rootToConsolidates"));
    }

    @Test
    void modesOfAnAcceptOnALeaf() throws Exception {
        assertEquals(names("Staatsoper"), accept("Staatsoper", "onlyNodes"));
        assertEquals(names("Staatsoper"), accept("Staatsoper", "nodesToBases"));
        assertEquals(names("Alle", "Wien", "Staatsoper"), accept("Staatsoper", "rootToNodes"));
        assertEquals(names("Alle", "Wien", "Staatsoper"), accept("Staatsoper", "rootToBases"));
        assertEquals(names("Staatsoper"), accept("Staatsoper", "onlyBases"));
        assertEquals(names("Alle"), accept("Staatsoper", "onlyRoots"));
        assertEquals(names("Alle", "Wien"), accept("Staatsoper", "rootToConsolidates"));
    }

    @Test
    void modesOfADeny() throws Exception {
        assertEquals(everythingExcept("Graz"), result(rule("deny", null, "equal", "Graz", "onlyNodes")));
        assertEquals(everythingExcept("Graz", "Oper Graz", "Schauspielhaus"), result(rule("deny", null, "equal", "Graz", "nodesToBases")));
        assertEquals(everythingExcept("Oper Graz", "Schauspielhaus"), result(rule("deny", null, "equal", "Graz", "onlyBases")));
        assertEquals(everythingExcept("Alle", "Graz"), result(rule("deny", null, "equal", "Graz", "rootToNodes")));
        assertEquals(everythingExcept("Alle"), result(rule("deny", null, "equal", "Graz", "onlyRoots")));
        assertEquals(everythingExcept("Alle", "Graz", "Oper Graz", "Schauspielhaus"), result(rule("deny", null, "equal", "Graz", "rootToBases")));
        assertEquals(everythingExcept("Alle", "Graz"), result(rule("deny", null, "equal", "Graz", "rootToConsolidates")));
    }

    @Test
    void modesOfAnAcceptThatMatchesEveryElement() throws Exception {
        assertEquals(new TreeSet<>(EVERYTHING), result(rule("accept", null, "like", ".", "onlyNodes")));
        assertEquals(new TreeSet<>(EVERYTHING), result(rule("accept", null, "like", ".", "rootToBases")));
        assertEquals(names("Staatsoper", "Volksoper", "Burgtheater", "Oper Graz", "Schauspielhaus"), result(rule("accept", null, "like", ".", "onlyBases")));
        assertEquals(names("Alle"), result(rule("accept", null, "like", ".", "onlyRoots")));
        assertEquals(names("Alle", "Wien", "Graz"), result(rule("accept", null, "like", ".", "rootToConsolidates")));
    }

    @Test
    void aModeAppliesToARuleOnAnAttributeToo() throws Exception {
        assertEquals(names("Alle", "Graz", "Oper Graz", "Schauspielhaus"), result(rule("accept", "Stadt", "equal", "Graz", "rootToNodes")));
        assertEquals(names("Alle", "Wien", "Graz", "Staatsoper", "Volksoper"),
                result(rule("accept", "Typ", "equal", "Oper", "rootToNodes"), rule("deny", "Stadt", "equal", "Graz", "onlyNodes")));
    }
}
