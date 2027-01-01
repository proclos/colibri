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

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.olap.DynamicElement;
import com.proclos.colibriweb.entity.olap.DynamicType;
import com.proclos.colibriweb.entity.olap.ElementAccess;
import com.proclos.colibriweb.entity.olap.IDynamicAccess;
import com.proclos.etl.core.node.tree.Consolidation;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class DynamicElementCalculator {

	private static final Logger log = LogManager.getLogger(DynamicElementCalculator.class);

	public Map<IDynamicAccess, CompletableFuture<ITreeManager>> calculateDynamicElements(List<DynamicElement> dynamicElements, IDimension dimension,
			AtomicLong idGenerator) {
		long timestamp = System.currentTimeMillis();
		List<IDynamicAccess> dynamicUnmatched = new ArrayList<>();
		List<IDynamicAccess> dynamicComposition = new ArrayList<>();
		Map<IDynamicAccess, CompletableFuture<ITreeManager>> dynamicMatched = new LinkedHashMap<>();
		// first pass: calculate all dynamic elements with filters present
		for (DynamicElement de : dynamicElements) {
			if (de.getType().isBasic()) {
				// built when first asked for (plan dynamic-element-performance.md, B), not whenever the dimension is loaded
				dynamicMatched.put(de, new LazyTreeFuture(() -> de.getTree(dimension, idGenerator)));
			} else {
				switch (de.getType()) {
					case ALL_THE_REST:
						dynamicUnmatched.add(de);
						break;
					case COMPOSITION:
						dynamicComposition.add(de);
						break;
					default:
						break;
				}

			}
		}
		// second pass: compositions and 'All the Rest', built from the basic elements they name (and only those are built for
		// them; before, they waited for every basic element of the dimension)
		Map<IDynamicAccess, CompletableFuture<ITreeManager>> basics = new LinkedHashMap<>(dynamicMatched);
		for (IDynamicAccess da : dynamicComposition) {
			dynamicMatched.put(da, new LazyTreeFuture(() -> calculateCompositeElement(da, named(da, basics), dimension, idGenerator)));
		}
		for (IDynamicAccess da : dynamicUnmatched) {
			dynamicMatched.put(da, new LazyTreeFuture(() -> calculateRestElement(da, named(da, basics), dimension, idGenerator)));
		}
		log.debug("Calculated dynamic elements of dimension " + dimension.getName() + " in " + (System.currentTimeMillis() - timestamp));
		return dynamicMatched;
	}

	/**
	 * The name of the Ranking that the rule rows of a Composition or 'All the Rest' name (by tree name, or by id as the
	 * calculator falls back to), null if none or another type. Refused (plan dynamic-element-performance.md, A): these are
	 * built once per cache from the other elements' trees, and a Ranking's tree there has no members (they come per query),
	 * so a Composition of one would be empty and 'All the Rest' minus one everything. A Ranking has a Rest of its own.
	 */
	public static String namedRanking(IDynamicAccess element, Collection<? extends IDynamicAccess> dimensionElements) {
		if (element == null || (element.getType() != DynamicType.COMPOSITION && element.getType() != DynamicType.ALL_THE_REST)) {
			return null;
		}
		for (IDynamicAccess other : dimensionElements) {
			if (other.getType() != DynamicType.RANKING || other == element) {
				continue;
			}
			for (ElementAccess ea : element.getElementFilters()) {
				if (other.getTreeName().equals(ea.getValue()) || (other.getId() != null && String.valueOf(other.getId()).equals(ea.getAttribute()))) {
					return other.getName();
				}
			}
		}
		return null;
	}

	/**
	 * The trees of the basic elements a Composition or 'All the Rest' names, as the calculation matches them: by tree name,
	 * or by id. The others are left unbuilt.
	 */
	static List<CompletableFuture<ITreeManager>> named(IDynamicAccess element, Map<IDynamicAccess, CompletableFuture<ITreeManager>> basics) {
		Set<String> names = element.getElementFilters().stream().map(ElementAccess::getValue).collect(Collectors.toSet());
		Set<String> ids = element.getElementFilters().stream().map(ElementAccess::getAttribute).collect(Collectors.toSet());
		List<CompletableFuture<ITreeManager>> result = new ArrayList<>();
		for (Map.Entry<IDynamicAccess, CompletableFuture<ITreeManager>> b : basics.entrySet()) {
			if (names.contains(b.getKey().getTreeName()) || (b.getKey().getId() != null && ids.contains(String.valueOf(b.getKey().getId())))) {
				result.add(b.getValue());
			}
		}
		return result;
	}

	/** Whether the tree is a Ranking's definition: it has no members here (see {@link #namedRanking}). */
	private static boolean isRanking(ITreeManager tree) {
		IElement root = tree.getElementByName(tree.getName());
		return root != null && RankingDefinition.isRanking(root.getScript());
	}

	public ITreeManager calculateCompositeElement(IDynamicAccess cde, Collection<CompletableFuture<ITreeManager>> trees, IDimension dimension,
			AtomicLong idGenerator) {
		ITreeManager deTree = new TreeManager(cde.getTreeName(), idGenerator);
		deTree.setId(cde.getId());
		Set<String> addDynElementsNames = cde.getElementFilters().stream().map(ea -> ea.getValue()).collect(Collectors.toSet());
		Set<String> addDynElementsIds = cde.getElementFilters().stream().map(ea -> ea.getAttribute()).collect(Collectors.toSet());
		processRoot(deTree, cde);
		// the links to the composed children are added after all subtrees, in one commit: addSubtree commits its links at
		// once, and each commit copied the root's children so far (quadratic in the number of children)
		List<IConsolidation> links = new ArrayList<>();
		for (Future<ITreeManager> futureTree : trees) {
			try {
				ITreeManager refTree = futureTree.get();
				if (addDynElementsNames.contains(refTree.getName()) || addDynElementsIds.contains(String.valueOf(refTree.getId()))) {
					if (isRanking(refTree)) { // the panel and the API refuse it; an import may still bring one
						log.warn("Composition " + cde.getName() + ": the Ranking " + refTree.getName() + " is left out (its members come per query)");
						continue;
					}
					Double weight = findWeight(cde.getElementFilters(), refTree.getName(), refTree.getId());
					ITreeElement subsitutedRoot = refTree.getSubstitutedRoot();
					IElement treeRoot = deTree.getElementByName(deTree.getName());
					if (subsitutedRoot != null) {
						IConsolidation cons = new Consolidation(treeRoot, subsitutedRoot, weight != null ? weight : 1.0);
						deTree.addSubtree(subsitutedRoot, null); // readd original root as new subtree root
						links.add(cons);
						treeRoot = subsitutedRoot; // readd children to original root in next step.
						weight = null; // ensure original weights of children to substituted root
					}
					for (IElement root : refTree.getRootElements()) {
						for (IElement c : root.getChildren()) {
							IConsolidation cons = new Consolidation(treeRoot, c, weight != null ? weight : c.getWeight(root));
							deTree.addSubtree(c, null);
							links.add(cons);
						}
					}
				}
			} catch (ExecutionException ee) {
				log.error("Failed to calculate Dynamic Element: ", ee);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			}
		}
		deTree.addConsolidations(links.toArray(IConsolidation[]::new));
		cde.sort(deTree);
		return deTree;
	}

	public ITreeManager calculateRestElement(IDynamicAccess ude, Collection<CompletableFuture<ITreeManager>> trees, IDimension dimension,
			AtomicLong idGenerator) {
		ITreeManager deTree = new TreeManager(ude.getTreeName(), idGenerator);
		deTree.addAttributes(dimension.getAttributes(), true);
		deTree.addElements(dimension.getBasesElements(), false);
		deTree.setId(ude.getId());
		Set<String> removeDynElementsNames = ude.getElementFilters().stream().map(ea -> ea.getValue()).collect(Collectors.toSet());
		Set<String> removeDynElementsIds = ude.getElementFilters().stream().map(ea -> ea.getAttribute()).collect(Collectors.toSet());
		Set<IElement> toRemove = new HashSet<>();
		for (Future<ITreeManager> futureTree : trees) {
			try {
				ITreeManager refTree = futureTree.get();
				if (removeDynElementsNames.contains(refTree.getName()) || removeDynElementsIds.contains(String.valueOf(refTree.getId()))) {
					if (isRanking(refTree)) { // the panel and the API refuse it; an import may still bring one
						log.warn("'All the Rest' " + ude.getName() + ": the Ranking " + refTree.getName() + " is left out (its members come per query)");
						continue;
					}
					for (IElement root : refTree.getRootElements()) {
						for (IElement e : refTree.getDescendants(root, true)) {
							if (e.getChildCount() == 0 && deTree.getElement(e.getName()) != null) {
								toRemove.addAll(deTree.getDescendants(e, true));
							}
						}
					}
				}
			} catch (ExecutionException ee) {
				log.error("Failed to calculate Dynamic Element: ", ee);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			}
		}
		deTree.removeElements(toRemove.toArray(new IElement[toRemove.size()]));
		processRoot(deTree, ude);
		ude.sort(deTree);
		return deTree;
	}

	private void processRoot(ITreeManager deTree, IDynamicAccess ude) {
		ITreeElement[] roots = deTree.getRootElements();
		ITreeElement root = deTree.addBaseElement(ude.getTreeName(), IElement.ElementType.ELEMENT_DYNAMIC);
		root.setOperation(ude.getOperation());
		root.setVisible(ude.getVisible());
		deTree.setAutoCommit(false);
		for (IElement c : roots) {
			deTree.addConsolidation(root, c, 1.0);
		}
		deTree.commitConsolidations();
		deTree.setAutoCommit(true);
	}

	private Double findWeight(List<ElementAccess> rules, String name, Long id) {
		for (ElementAccess a : rules) {
			if (name.equals(a.getValue()) || String.valueOf(id).equals(a.getAttribute())) {
				return a.getWeight();
			}
		}
		return null;
	}

}
