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

package com.proclos.etl.core.node.tree;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.proclos.etl.core.source.filter.LevelRangeEvaluator;
import org.junit.jupiter.api.Timeout;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IElement.ElementType;
import com.proclos.joc.JocException;

class TreeManagerTest {

	private static String names(Element[] elements) {
		return String.join(",", Arrays.stream(elements).map(Element::getName).toList());
	}

	@Test
	void sortsByTheNextFieldWhereTheFirstIsEqual() throws Exception {
		TreeManager tree = new TreeManager("Products");
		Attribute group = tree.addAttribute("group", ElementType.ELEMENT_STRING);
		Attribute rank = tree.addAttribute("rank", ElementType.ELEMENT_NUMERIC);
		Object[][] elements = { { "a", "x", 10.0 }, { "b", "x", 9.0 }, { "c", "w", 1.0 }, { "d", "x", 100.0 } };
		for (Object[] e : elements) {
			Element element = tree.addBaseElement((String) e[0], ElementType.ELEMENT_NUMERIC);
			tree.addAttributeValue(group, element, e[1]);
			tree.addAttributeValue(rank, element, e[2]);
		}
		Map<String, Boolean> fields = new LinkedHashMap<>();
		fields.put("group", false);
		fields.put("rank", false);
		tree.sort(fields, true, true);
		assertEquals("c,b,a,d", names(tree.getElements()));
	}

	@Test
	void aNameThatIsTakenIsRefused() throws Exception {
		TreeManager tree = new TreeManager("Products");
		Element a = tree.addBaseElement("a", ElementType.ELEMENT_NUMERIC);
		Element b = tree.addBaseElement("b", ElementType.ELEMENT_NUMERIC);
		assertThrows(JocException.class, () -> tree.renameElement("a", "B"));
		assertTrue(tree.getElement("a") == a && tree.getElement("b") == b);
		assertEquals("a,b", names(tree.getElements()));
		assertEquals("A", tree.renameElement("a", "A").getName()); // its own name in another case
		assertTrue(tree.renameElement("a", "c") == a && tree.getElement("c") == a && tree.getElement("a") == null);
	}

	@Test
	void aCircularLinkIsLeftOut() throws Exception {
		TreeManager tree = new TreeManager("Products");
		Element a = tree.addBaseElement("a", ElementType.ELEMENT_CONSOLIDATED);
		Element b = tree.addBaseElement("b", ElementType.ELEMENT_CONSOLIDATED);
		Element c = tree.addBaseElement("c", ElementType.ELEMENT_NUMERIC);
		tree.addConsolidation(a, b, 1.0);
		tree.addConsolidation(b, c, -1.0);
		tree.addConsolidation(c, a, 1.0);
		assertEquals("a", names(tree.getRootElements()));
		assertEquals("", names(c.getChildren()));
		assertEquals(-1.0, c.getWeight(b));
		// without b, its child becomes a root
		tree.removeElements(new Element[] { b });
		assertEquals("a,c", names(tree.getElements()));
		assertEquals("a,c", names(tree.getRootElements()));
	}

	/** Two elements per level, each below both of the level above: 2^levels paths. */
	private static TreeManager lattice(int levels) {
		TreeManager tree = new TreeManager("Lattice");
		tree.setAutoCommit(false);
		for (int l = 0; l < levels; l++) {
			for (String s : new String[] { "a", "b" }) {
				Element e = tree.addBaseElement(s + l, ElementType.ELEMENT_NUMERIC);
				if (l > 0) {
					tree.addConsolidation(tree.getElement("a" + (l - 1)), e, 1.0);
					tree.addConsolidation(tree.getElement("b" + (l - 1)), e, 1.0);
				}
			}
		}
		tree.commitConsolidations();
		return tree;
	}

	@Test
	@Timeout(20)
	void severalParentsPerElementAreNoMatterOfPaths() throws Exception {
		TreeManager tree = lattice(60);
		assertEquals(60, tree.getLevelsCount());
		assertEquals(120, tree.getDescendants(null, false).size());
		assertEquals(4 * 59, tree.getConsolidationSet(null, false).size());
		assertEquals(119, tree.getElement("a0").getSubTree().size());
		assertEquals(119, tree.getElement("a0").getSubTreeAttributes().size());
		tree.addConsolidation(tree.getElement("a59"), tree.getElement("b0"), 1.0); // a circle over all levels
		tree.commitConsolidations();
		assertEquals("a0,b0", names(tree.getRootElements()));

		LevelRangeEvaluator levels = new LevelRangeEvaluator("[59,59]", false);
		levels.setDimension(tree);
		assertTrue(levels.evaluate("a59"));
		assertFalse(levels.evaluate("a58"));
	}

	@Test
	void descendantsComeDepthFirst() throws Exception {
		TreeManager tree = lattice(3);
		assertEquals("a1,a2,b2,b1", String.join(",", tree.getDescendants(tree.getElement("a0"), false).stream().map(ITreeElement::getName).toList()));
	}

	@Test
	void aCopyHasItsOwnWeights() throws Exception {
		TreeManager tree = new TreeManager("Accounts");
		Element profit = tree.addBaseElement("Profit", ElementType.ELEMENT_NUMERIC);
		Element costs = tree.addBaseElement("Costs", ElementType.ELEMENT_NUMERIC);
		tree.addConsolidation(profit, costs, -1.0);
		TreeManager copy = tree.copyOf(tree.getElementsSet(), null);
		assertEquals(-1.0, copy.getElement("Costs").getWeight(copy.getElement("Profit")));
		copy.removeConsolidation(copy.getElement("Profit"));
		assertEquals(-1.0, costs.getWeight(profit));
	}

	@Test
	void aSubtreeGoesWithWhatIsOnlyBelowIt() throws Exception {
		for (boolean keep : new boolean[] { false, true }) {
			TreeManager tree = new TreeManager("Products");
			for (String name : "R,P,C,S,Q".split(",")) {
				tree.addBaseElement(name, ElementType.ELEMENT_NUMERIC);
			}
			for (String link : "R>P,P>C,P>S,R>Q,Q>S".split(",")) {
				tree.addConsolidation(tree.getElement(link.substring(0, 1)), tree.getElement(link.substring(2)), 1.0);
			}
			tree.removeElementSubtree(tree.getElement("P"), keep);
			assertEquals(keep ? "R,P,S,Q" : "R,S,Q", names(tree.getElements()));
			assertEquals("R", names(tree.getRootElements()));
		}
	}
}
