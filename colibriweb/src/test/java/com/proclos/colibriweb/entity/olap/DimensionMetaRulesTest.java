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

package com.proclos.colibriweb.entity.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.entity.olap.ElementAccess.Logic;
import com.proclos.colibriweb.entity.olap.ElementAccess.Mode;
import com.proclos.colibriweb.entity.olap.ElementAccess.Operator;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * The rules of a dynamic element (and of a dimension access rule, which shares the code) as KJUB hands them to the
 * dimension filter: applied in order, with accept, deny and restrict ("keep only"). The example is the one of the
 * help; the filter itself is covered by DimensionFilterTest.
 */
class DimensionMetaRulesTest {

    private static TreeManager venues() {
        TreeManager tree = new TreeManager("Location");
        tree.setAutoCommit(false);
        IAttribute typ = tree.addAttribute("Typ", ElementType.ELEMENT_STRING);
        IAttribute stadt = tree.addAttribute("Stadt", ElementType.ELEMENT_STRING);
        String[][] venues = { { "Staatsoper", "Oper", "Wien" }, { "Volksoper", "Oper", "Wien" }, { "Burgtheater", "Theater", "Wien" },
                { "Oper Graz", "Oper", "Graz" }, { "Schauspielhaus", "Theater", "Graz" } };
        for (String[] v : venues) {
            IElement venue = tree.addBaseElement(v[0], ElementType.ELEMENT_NUMERIC);
            tree.addAttributeValue(typ, venue, v[1]);
            tree.addAttributeValue(stadt, venue, v[2]);
        }
        tree.commitConsolidations();
        tree.commitAttributeValues();
        return tree;
    }

    private static ElementAccess rule(Logic logic, String attribute, String value) {
        ElementAccess rule = new ElementAccess();
        rule.setAccept(logic);
        rule.setAttribute(attribute);
        rule.setOperator(Operator.equal);
        rule.setMode(Mode.onlyNodes);
        rule.setValue(value);
        return rule;
    }

    private static Set<String> result(ElementAccess... rules) throws Exception {
        DynamicElement element = new DynamicElement();
        for (ElementAccess rule : rules) {
            element.getElementFilters().add(rule);
        }
        // the tree has the dynamic element itself as root above what the rules select
        return element.getTree(venues()).getElementsSet().stream().filter(e -> e.getChildCount() == 0).map(IElement::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> names(String... names) {
        return new TreeSet<>(Set.of(names));
    }

    @Test
    void rulesApplyInOrderWhateverTheirAttribute() throws Exception {
        assertEquals(names("Staatsoper", "Volksoper"), result(rule(Logic.accept, "Typ", "Oper"), rule(Logic.deny, "Stadt", "Graz")));
        assertEquals(names("Staatsoper", "Volksoper", "Burgtheater", "Oper Graz"), result(rule(Logic.deny, "Stadt", "Graz"), rule(Logic.accept, "Typ", "Oper")));
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz", "Schauspielhaus"), result(rule(Logic.accept, "Typ", "Oper"), rule(Logic.accept, "Stadt", "Graz")));
    }

    @Test
    void keepOnlyNarrowsWhatWasSelectedBefore() throws Exception {
        assertEquals(names("Oper Graz"), result(rule(Logic.accept, "Typ", "Oper"), rule(Logic.restrict, "Stadt", "Graz")));
        assertEquals(names("Oper Graz", "Schauspielhaus"), result(rule(Logic.restrict, "Stadt", "Graz")));
    }

    private static ElementAccess inBlock(int block, ElementAccess rule) {
        rule.setBlock(block);
        return rule;
    }

    @Test
    void theResultsOfBlocksAreUnited() throws Exception {
        // (operas except Graz) or (theatres except Wien)
        assertEquals(names("Staatsoper", "Volksoper", "Schauspielhaus"),
                result(inBlock(0, rule(Logic.accept, "Typ", "Oper")), inBlock(0, rule(Logic.deny, "Stadt", "Graz")),
                        inBlock(1, rule(Logic.accept, "Typ", "Theater")), inBlock(1, rule(Logic.deny, "Stadt", "Wien"))));
        // the same rules in one block: the second deny also removes the Wien operas accepted before it
        assertEquals(names("Schauspielhaus"), result(rule(Logic.accept, "Typ", "Oper"), rule(Logic.deny, "Stadt", "Graz"),
                rule(Logic.accept, "Typ", "Theater"), rule(Logic.deny, "Stadt", "Wien")));
    }

    @Test
    void rulesStoredBeforeBlocksAreOneBlock() throws Exception {
        ElementAccess rule = rule(Logic.accept, "Typ", "Oper");
        assertEquals(0, rule.getBlock());
        rule.setBlock(null);
        assertEquals(0, rule.getBlock());
    }

    @Test
    void theBlockSurvivesCopyAndXmlTransfer() throws Exception {
        ElementAccess rule = inBlock(2, rule(Logic.restrict, "Stadt", "Graz"));
        assertEquals(2, rule.copyOf().getBlock());
        ElementAccess imported = new ElementAccess();
        imported.fromXml(rule.toXml(), null);
        assertEquals(2, imported.getBlock());
        assertEquals(Logic.restrict, imported.getAccept());
        // block 0 is not written, so exports of single-block rule sets stay as they were
        assertNull(rule(Logic.accept, "Typ", "Oper").toXml().getAttribute("block"));
    }

    @Test
    void aRuleSwitchedOffIsLeftOut() throws Exception {
        ElementAccess off = rule(Logic.restrict, "Stadt", "Graz");
        off.setActive(false);
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), result(rule(Logic.accept, "Typ", "Oper"), off));
    }

    @Test
    void theLabelOfRestrictIsKeepOnly() {
        assertEquals("keep only", Logic.restrict.getLabel());
        assertEquals("accept", Logic.accept.getLabel());
        assertEquals("deny", Logic.deny.getLabel());
    }

    private static Set<String> leaves(IDimension dimension) {
        return dimension.getElementsSet().stream().filter(e -> e.getChildCount() == 0).map(IElement::getName).collect(Collectors.toCollection(TreeSet::new));
    }

    /** What the OLAP API shows of a dimension (2026-12-19): the elements the rules of the caller's groups leave, else all. */
    @Test
    void aUserSeesWhatTheAccessRulesOfTheirGroupsLeave() throws Exception {
        ColibriGroup opera = new ColibriGroup();
        opera.setId(7L);
        DimensionAccess access = new DimensionAccess();
        access.setName("Operas");
        access.setGroup(opera);
        access.getElementFilters().add(rule(Logic.accept, "Typ", "Oper"));
        ManagedDimension dimension = new ManagedDimension();
        dimension.setName("Location");
        dimension.getDimensionAccess().add(access);
        TreeManager venues = venues();
        ColibriUser member = new ColibriUser();
        member.getGroups().add(opera);
        assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), dimension.visibleTo(member, venues).getElementsSet().stream()
                .filter(e -> e.getChildCount() == 0).map(IElement::getName).collect(Collectors.toCollection(TreeSet::new)));
        assertSame(venues, dimension.visibleTo(new ColibriUser(), venues)); // no rule for them
        // a rule without a working condition allows nothing, and beside another rule it adds nothing
        DimensionAccess unfinished = new DimensionAccess();
        unfinished.setName("Unfinished");
        unfinished.setGroup(opera);
        dimension.getDimensionAccess().add(unfinished);
        ElementAccess off = rule(Logic.accept, "Typ", "Theater");
        off.setActive(false);
        for (List<ElementAccess> rows : List.of(List.<ElementAccess>of(), List.of(off), List.of(rule(Logic.accept, "Typ", "")), List.of(rule(Logic.accept, "Typ", null)))) {
            unfinished.getElementFilters().clear();
            unfinished.getElementFilters().addAll(rows);
            assertEquals(names("Staatsoper", "Volksoper", "Oper Graz"), leaves(dimension.visibleTo(member, venues)));
        }
        dimension.getDimensionAccess().remove(access);
        for (List<ElementAccess> rows : List.of(List.<ElementAccess>of(), List.of(off), List.of(rule(Logic.accept, "Typ", "")), List.of(rule(Logic.accept, "Typ", null)))) {
            unfinished.getElementFilters().clear();
            unfinished.getElementFilters().addAll(rows);
            assertEquals(Set.of(), leaves(dimension.visibleTo(member, venues)));
        }
        dimension.getDimensionAccess().clear(); // deleting the rule lifts the restriction
        assertSame(venues, dimension.visibleTo(member, venues));
    }
}
