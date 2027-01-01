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

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IDimension;
import com.proclos.joc.IDimension.DimensionType;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementOperation;
import com.proclos.joc.IElement.ElementType;

/**
 * The trees of a ranking element (plan {@code olap-abc-analysis.md} §6). The <b>definition</b> is what the dimension's forest
 * keeps for the whole session: the root with the configuration as its script and, below it, the ABC classes or the rest
 * element, without members, so that a layout's entries resolve (a filter on "A"). The <b>calculated</b> tree is built per
 * calculation from the ranking's result and replaces the definition in one {@link DynamicForrest} only
 * ({@link DynamicForrest#setCalculated}); every element other than the members is a dynamic element that sums, so the root,
 * the classes and the rest are read as virtual elements where the engine can.
 */
public final class RankingTrees {

	private RankingTrees() {
	}

	/** The definition tree of a ranking element named {@code treeName} (with its prefix). */
	public static ITreeManager definition(String treeName, RankingDefinition definition, String script, IDimension dimension, AtomicLong idGenerator) {
		TreeManager manager = new TreeManager(treeName, idGenerator);
		manager.setCompleteDimension(false);
		manager.addAttributes(dimension.getAttributes(), true);
		manager.setAutoCommit(false);
		ITreeElement root = manager.addBaseElement(treeName, ElementType.ELEMENT_DYNAMIC);
		root.setScript(script);
		root.setOperation(ElementOperation.SUM);
		for (String group : definition.groupNames()) {
			ITreeElement g = manager.addBaseElement(groupName(group, treeName, dimension), ElementType.ELEMENT_DYNAMIC);
			g.setOperation(ElementOperation.SUM);
			manager.addConsolidation(root, g, 1.0);
		}
		manager.commitConsolidations();
		manager.setAutoCommit(true);
		manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
		return manager;
	}

	/**
	 * The tree of one calculation: below the root the groups in their order (an ABC class or the rest, empty ones too)
	 * with their members, or the members themselves (a group without name). The root, the groups and their ids are those of
	 * the definition, so a cell or a layout entry keeps its key from one calculation to the next; the members are the
	 * dimension's elements with their own subtrees (a member that consolidates can be opened).
	 */
	public static ITreeManager calculated(ITreeManager definitionTree, List<RankingCalculator.Group> groups, IDimension dimension, AtomicLong idGenerator) {
		String treeName = definitionTree.getName();
		ITreeElement definitionRoot = definitionTree.getElement(treeName);
		TreeManager manager = new TreeManager(treeName, idGenerator);
		manager.setCompleteDimension(false);
		manager.addAttributes(dimension.getAttributes(), true);
		manager.setAutoCommit(false);
		ITreeElement root = manager.addBaseElement(treeName, ElementType.ELEMENT_DYNAMIC, definitionRoot.getId());
		root.setScript(definitionRoot.getScript());
		root.setOperation(ElementOperation.SUM);
		root.setVisible(definitionRoot.isVisible());
		// first every member with its subtree, then every link, committed once: addSubtree commits what is pending, and a
		// link added between two of them made each commit copy the class's children so far (75,000 members: 14 s, now 0.2 s)
		List<IElement> parents = new java.util.ArrayList<>();
		List<IElement> members = new java.util.ArrayList<>();
		for (RankingCalculator.Group group : groups) {
			IElement parent = root;
			if (group.name() != null) {
				// kept when empty: a filter on it reads nothing (not the total), zero suppression hides its row
				String name = groupName(group.name(), treeName, dimension);
				ITreeElement known = definitionTree.getElement(name);
				ITreeElement g = known != null ? manager.addBaseElement(name, ElementType.ELEMENT_DYNAMIC, known.getId())
						: manager.addBaseElement(name, ElementType.ELEMENT_DYNAMIC);
				g.setOperation(ElementOperation.SUM);
				parents.add(root);
				members.add(g);
				parent = g;
			}
			for (String member : group.members()) {
				IElement element = dimension.getElementByName(member);
				if (element != null) {
					manager.addSubtree(element, null);
					parents.add(parent);
					members.add(element);
				}
			}
		}
		for (int i = 0; i < members.size(); i++) {
			manager.addConsolidation(parents.get(i), members.get(i), 1.0);
		}
		manager.commitConsolidations();
		manager.setAutoCommit(true);
		manager.setType(DimensionType.DIMENSION_DYNAMIC_CONSOLIDATES);
		manager.setOpenLevelsCount(definitionTree.getOpenLevelsCount());
		manager.setExpansion(definitionTree.getExpansion());
		manager.setId(definitionTree.getId());
		return manager;
	}

	/** The ranking's name as users know it: the tree name without the marker of a dynamic element. */
	public static String displayName(String treeName) {
		return ElementLabel.unmarked(treeName);
	}

	/**
	 * The element name of a group: its name, unless the dimension has an element of that name (a customer called "A"), which
	 * a layout entry would resolve to instead; then the name followed by the ranking's name in brackets.
	 */
	static String groupName(String group, String treeName, IDimension dimension) {
		return dimension.getElementByName(group) == null ? group : group + " (" + treeName + ")";
	}
}
