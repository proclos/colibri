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

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * Which root element is a dimension's total, and so comes first in the default selection. The shape is that of
 * "Producer": every producer is a root next to "Alle Producer", and the first root in the database's order is a
 * single producer.
 */
class TotalRootTest {

    private static TreeManager dimension(String... leaves) {
        TreeManager tree = new TreeManager("Producer");
        tree.setAutoCommit(false);
        for (String leaf : leaves) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        return tree;
    }

    private static void consolidate(TreeManager tree, String parent, double weight, String... children) {
        IElement p = tree.getElementByName(parent);
        if (p == null) {
            p = tree.addBaseElement(parent, ElementType.ELEMENT_CONSOLIDATED);
        }
        for (String child : children) {
            tree.addConsolidation(p, tree.getElementByName(child), weight);
        }
    }

    private static List<String> names(IElement[] elements) {
        return Arrays.stream(elements).map(IElement::getName).toList();
    }

    private static String name(IElement element) {
        return element != null ? element.getName() : null;
    }

    @Test
    void theRootThatConsolidatesEveryLeafComesFirst() {
        TreeManager tree = dimension();
        tree.addBaseElement("producer1", ElementType.ELEMENT_CONSOLIDATED); // first root, as in the database
        tree.addBaseElement("Alle Producer", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("producer2", ElementType.ELEMENT_CONSOLIDATED);
        for (String leaf : List.of("e1", "e2", "e3", "e4")) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        consolidate(tree, "producer1", 1.0, "e1");
        consolidate(tree, "producer2", 1.0, "e2", "e3");
        consolidate(tree, "Alle Producer", 1.0, "e1", "e2", "e3", "e4");
        tree.commitConsolidations();

        assertEquals(List.of("producer1", "Alle Producer", "producer2"), names(tree.getRootElements()));
        assertEquals("Alle Producer", name(TotalRoot.find(tree)));
        assertEquals(List.of("Alle Producer", "producer1", "producer2"), names(TotalRoot.rootsTotalFirst(tree)));
    }

    @Test
    void theTotalMayConsolidateThroughGroups() {
        TreeManager tree = dimension();
        tree.addBaseElement("producer1", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("Alle Producer", ElementType.ELEMENT_CONSOLIDATED);
        for (String leaf : List.of("e1", "e2", "e3")) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        consolidate(tree, "producer1", 1.0, "e1");
        consolidate(tree, "assigned", 1.0, "e1", "e2");
        consolidate(tree, "UNASSIGNED", 1.0, "e3");
        consolidate(tree, "Alle Producer", 1.0, "assigned", "UNASSIGNED");
        tree.commitConsolidations();

        assertEquals("Alle Producer", name(TotalRoot.find(tree)));
    }

    @Test
    void withoutACompleteRootTheOrderStays() {
        TreeManager tree = dimension();
        tree.addBaseElement("producer1", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("producer2", ElementType.ELEMENT_CONSOLIDATED);
        for (String leaf : List.of("e1", "e2", "orphan")) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        consolidate(tree, "producer1", 1.0, "e1");
        consolidate(tree, "producer2", 1.0, "e2");
        tree.commitConsolidations();

        assertNull(TotalRoot.find(tree));
        assertEquals(names(tree.getRootElements()), names(TotalRoot.rootsTotalFirst(tree)));
    }

    @Test
    void ofSeveralCompleteRootsTheFirstIsTaken() {
        TreeManager tree = dimension();
        tree.addBaseElement("producer1", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("By region", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("By type", ElementType.ELEMENT_CONSOLIDATED);
        for (String leaf : List.of("e1", "e2")) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        consolidate(tree, "producer1", 1.0, "e1");
        consolidate(tree, "By region", 1.0, "e1", "e2");
        consolidate(tree, "By type", 1.0, "e1", "e2");
        tree.commitConsolidations();

        assertEquals("By region", name(TotalRoot.find(tree)));
        assertEquals(List.of("By region", "producer1", "By type"), names(TotalRoot.rootsTotalFirst(tree)));
    }

    @Test
    void aRootWithOtherWeightsIsNotATotal() {
        TreeManager tree = dimension();
        tree.addBaseElement("Delta", ElementType.ELEMENT_CONSOLIDATED);
        tree.addBaseElement("All", ElementType.ELEMENT_CONSOLIDATED);
        for (String leaf : List.of("e1", "e2")) {
            tree.addBaseElement(leaf, ElementType.ELEMENT_NUMERIC);
        }
        tree.addConsolidation(tree.getElementByName("Delta"), tree.getElementByName("e1"), 1.0);
        tree.addConsolidation(tree.getElementByName("Delta"), tree.getElementByName("e2"), -1.0);
        consolidate(tree, "All", 1.0, "e1", "e2");
        tree.commitConsolidations();

        assertEquals("All", name(TotalRoot.find(tree)));
    }

    @Test
    void aSingleRootIsTheTotalAndAnEmptyDimensionHasNone() {
        TreeManager single = dimension("e1", "e2");
        consolidate(single, "All", 1.0, "e1", "e2");
        single.commitConsolidations();
        assertEquals("All", name(TotalRoot.find(single)));
        assertEquals(List.of("All"), names(TotalRoot.rootsTotalFirst(single)));

        TreeManager emptyDimension = dimension();
        emptyDimension.commitConsolidations();
        assertNull(TotalRoot.find(emptyDimension));
        assertEquals(0, TotalRoot.rootsTotalFirst(emptyDimension).length);
    }
}
