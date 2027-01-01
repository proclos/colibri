/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.extract.DimensionFilterDefinition;
import com.proclos.etl.components.config.extract.TreeCondition;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.filter.IDimensionHolder;
import com.proclos.etl.core.source.filter.Conditions.Modes;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/**
 *
 * @author Christian Schwarzinger
 * @author Kais Haddadin
 *
 */
public class DimensionFilter {

	private Map<String, Set<IElement>> acceptedLists = new HashMap<String, Set<IElement>>();
	private Map<String, Set<IElement>> deniedLists = new HashMap<String, Set<IElement>>();
	private IDimension dimension;
	private DimensionFilterDefinition dimensionFilterDefinition;
	private Collection<String> matches = new HashSet<>();
	// Shared with every TreeCondition below (see that class' field doc comment) so
	// dimension.getAttributeSearch(...) -- an O(elements) reverse-index build -- runs
	// at most once per attribute for this filter's whole configure() pass, not once
	// per condition on that attribute.
	private final Map<String, Map<String, List<IElement>>> attributeSearchCache = new HashMap<>();
	private static final Logger log = LogManager.getLogger(DimensionFilter.class);
	int cc = 0;

	public DimensionFilter(IDimension dimension, DimensionFilterDefinition dimensionFilterDefinition) {

		this.dimension = dimension;
		this.dimensionFilterDefinition = dimensionFilterDefinition;

		for (TreeCondition tc : dimensionFilterDefinition.getAllConditions()) { // attach dimension to Evaluators in need for it
			if (tc.getEvaluator() instanceof IDimensionHolder) {
				IDimensionHolder h = (IDimensionHolder) tc.getEvaluator();
				h.setDimension(dimension);
			}
			tc.setAttributeSearchCache(attributeSearchCache);
		}

		// Use dimension cache while filtering
		dimension.getElements();
		for (String field : this.dimensionFilterDefinition.getFieldNames()) {

			Set<IElement> accepted = new HashSet<>(dimension.getElementsSet());
			acceptedLists.put(field, accepted);
			deniedLists.put(field, new HashSet<>());

			// set the initial status is until here accept all
			// if no filters leave it as accept all and the Filter is an empty filter (not runnable)
			// or if there is no definition (only appear in case Cube Filter)
			if (dimensionFilterDefinition == null || dimensionFilterDefinition.getAllConditions().size() == 0) {
				return;
			}
			// if and only if the first filter is an accept then deny all (deny and restrict start from all elements)
			else if (dimensionFilterDefinition.getConditions(field).get(0).getMode().equals(Modes.ACCEPT)) {
				denyAll(field);
			}
		}
	}

	protected void denyAll(String field) {
		deniedLists.get(field).addAll(acceptedLists.get(field));
		acceptedLists.get(field).clear();
	}

	protected void accept(String field, Collection<? extends IElement> elements) {
		acceptedLists.get(field).addAll(elements);
		// ensure to work around bad implementation of HashSet#removeAll
		Set<IElement> set = deniedLists.get(field);
		for (IElement e : elements) {
			set.remove(e);
		}
	}

	/** Keeps of the accepted elements only those among {@code elements}; the others become denied. */
	protected void restrict(String field, Collection<? extends IElement> elements) {
		Set<IElement> keep = new HashSet<>(elements);
		Set<IElement> denied = deniedLists.get(field);
		Iterator<IElement> accepted = acceptedLists.get(field).iterator();
		while (accepted.hasNext()) {
			IElement e = accepted.next();
			if (!keep.contains(e)) {
				accepted.remove();
				denied.add(e);
			}
		}
	}

	protected void deny(String field, Collection<? extends IElement> elements) {
		// ensure to work around bad implementation of HashSet#removeAll
		Set<IElement> set = acceptedLists.get(field);
		for (IElement e : elements) {
			set.remove(e);
		}
		deniedLists.get(field).addAll(elements);
	}

	public String getName() {
		return dimension.getName();
	}

	public boolean isEmpty() {
		return (dimensionFilterDefinition.getAllConditions().size() == 0);
	}

	public IElement[] getElements() {
		Set<IElement> resultSet = getElementSet();
		return resultSet.toArray(new IElement[resultSet.size()]);
	}

	public Set<IElement> getElementSet() {
		Set<String> fieldNames = this.dimensionFilterDefinition.getFieldNames();

		if (fieldNames.size() == 0) {
			return new LinkedHashSet<>(Arrays.asList(dimension.getElements()));
		}

		Set<IElement> union = new HashSet<IElement>();
		for (String field : fieldNames) { // the definition's keys are its blocks; their results are united
			union.addAll(acceptedLists.get(field));
		}
		// in the dimension's order: one pass over its elements instead of a TreeSet whose comparator looked up two positions
		// per comparison in a map of every element, built per filter (a quarter of a Filter Compilation's time on Event,
		// plan dynamic-element-performance.md, D)
		Set<IElement> finalResult = new LinkedHashSet<IElement>(union.size() * 4 / 3 + 1);
		for (IElement e : dimension.getElements()) {
			if (union.contains(e)) {
				finalResult.add(e);
			}
		}
		return finalResult;
	}

	/**
	 * Applies what a rule selects to the result so far: accept adds it, deny removes it, restrict keeps only it.
	 */
	private void process(String field, Modes mode, Collection<? extends IElement> elements) {
		switch (mode) {
		case ACCEPT:
			accept(field, elements);
			break;
		case RESTRICT:
			restrict(field, elements);
			break;
		default:
			deny(field, elements);
		}
	}

	// The filter modes below collect what a rule selects, starting from the elements its condition matches.
	// They only collect: restrict needs the whole selection before it is applied.

	private void filterOnlyRoots(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Set<IElement> elementVisited,
			Collection<IElement> selected) {

		if (allElementsInSearchRange) {
			selected.addAll(Arrays.asList(dimension.getRootElements()));
		} else {
			for (IElement e : filteredNodes) {
				if (!elementVisited.contains(e)) {
					elementVisited.add(e);
					if (e.getParentCount() != 0) {
						filterOnlyRoots(Arrays.asList(e.getParents()), allElementsInSearchRange, elementVisited, selected);
					} else {
						selected.add(e);
					}
				}
			}
		}
	}

	private void filterNodesToBases(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Set<IElement> elementVisited,
			Collection<IElement> selected) {

		if (allElementsInSearchRange) {
			selected.addAll(filteredNodes);
		} else {
			for (IElement e : filteredNodes) {
				if (!elementVisited.contains(e)) {
					elementVisited.add(e);
					selected.add(e);
					if (e.getChildCount() != 0) {
						filterNodesToBases(Arrays.asList(e.getChildren()), allElementsInSearchRange, elementVisited, selected);
					}
				}
			}
		}
	}

	private void filterNodesToConsolidates(Collection<? extends IElement> filteredNodes, Set<IElement> elementVisited, Collection<IElement> selected) {

		for (IElement e : filteredNodes) {
			if (!elementVisited.contains(e)) {
				elementVisited.add(e);
				if (e.getChildCount() != 0) {
					selected.add(e);
					filterNodesToConsolidates(Arrays.asList(e.getChildren()), elementVisited, selected);
				}
			}
		}
	}

	private void filterRootToNodes(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Set<IElement> elementVisited,
			Collection<IElement> selected) {

		if (allElementsInSearchRange) {
			selected.addAll(filteredNodes);
		} else {
			for (IElement e : filteredNodes) {
				if (!elementVisited.contains(e)) {
					elementVisited.add(e);
					selected.add(e);
					if (e != null && e.getParentCount() != 0) {
						filterRootToNodes(Arrays.asList(e.getParents()), allElementsInSearchRange, elementVisited, selected);
					}
				}
			}
		}
	}

	private void filterRootToBases(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Collection<IElement> selected) {

		if (allElementsInSearchRange) {
			selected.addAll(filteredNodes);
		} else {
			filterRootToNodes(filteredNodes, allElementsInSearchRange, new HashSet<>(), selected);
			filterNodesToBases(filteredNodes, allElementsInSearchRange, new HashSet<>(), selected);
		}
	}

	private void filterRootToConsolidates(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Collection<IElement> selected) {

		if (allElementsInSearchRange) {
			for (IElement e : filteredNodes) {
				if (e.getChildCount() != 0) {
					selected.add(e);
				}
			}
		} else {
			// replace the leaves with their parents if existed (if they are also roots, ignore them)
			Set<IElement> processedFilteredNodes = new HashSet<>();
			for (IElement e : filteredNodes) {
				if (e.getChildCount() == 0) {
					for (IElement p : e.getParents()) {
						processedFilteredNodes.add(p);
					}
				} else {
					processedFilteredNodes.add(e);
				}
			}
			filterRootToNodes(processedFilteredNodes, allElementsInSearchRange, new HashSet<>(), selected);
			filterNodesToConsolidates(processedFilteredNodes, new HashSet<>(), selected);
		}
	}

	private void filterOnlyBases(Collection<? extends IElement> filteredNodes, boolean allElementsInSearchRange, Set<IElement> elementVisited,
			Collection<IElement> selected) {
		if (allElementsInSearchRange) {
			for (IElement e : filteredNodes) {
				if (e.getChildCount() == 0) {
					selected.add(e);
				}
			}
		} else {
			for (IElement e : filteredNodes) {
				if (!elementVisited.contains(e)) {
					elementVisited.add(e);
					if (e.getChildCount() != 0) {
						filterOnlyBases(Arrays.asList(e.getChildren()), allElementsInSearchRange, elementVisited, selected);
					} else {
						selected.add(e);
					}
				}
			}
		}
	}

	public void configure() {
		// filter all elements
		long timestamp = System.currentTimeMillis();
		log.debug("Starting to filter for dimension: " + dimension.getName());
		for (String field : dimensionFilterDefinition.getFieldNames()) {
			List<TreeCondition> fieldConditions = dimensionFilterDefinition.getConditions(field);
			for (int i = 0; i < fieldConditions.size(); i++) {
				TreeCondition tc = fieldConditions.get(i);
				tc.setDimension(dimension);
				Collection<? extends IElement> tempResult = new ArrayList<>();
				boolean evaluated = true;
				try {
					tempResult = tc.evaluateList();
				} catch (ComponentRuntimeException e) {
					evaluated = false;
					log.warn("Cannot evaluate filter condition: " + Errors.describe(e));
				} finally {
					log.debug("Element filter done for dimension: " + dimension.getName() + " - " + (System.currentTimeMillis() - timestamp));
				}

				boolean allElementsInSearchRange = tc.getMode().equals(Modes.ACCEPT) && tempResult.size() == dimension.getElementsSet().size();

				if (!evaluated && tc.getMode().equals(Modes.RESTRICT)) {
					continue; // a rule that cannot be evaluated selects nothing; as a restrict it would empty the result
				}
				Set<IElement> selected = new HashSet<>();
				switch (tc.getFilterMode()) {
				case nodesToBases: {
					filterNodesToBases(tempResult, allElementsInSearchRange, new HashSet<>(), selected);
					break;
				}
				case rootToBases: {
					filterRootToBases(tempResult, allElementsInSearchRange, selected);
					break;
				}
				case rootToNodes: {
					filterRootToNodes(tempResult, allElementsInSearchRange, new HashSet<>(), selected);
					break;
				}
				case onlyBases: {
					filterOnlyBases(tempResult, allElementsInSearchRange, new HashSet<>(), selected);
					break;
				}
				case onlyNodes: {
					selected.addAll(tempResult);
					break;
				}
				case onlyRoots: {
					filterOnlyRoots(tempResult, allElementsInSearchRange, new HashSet<>(), selected);
					break;
				}
				case rootToConsolidates: {
					filterRootToConsolidates(tempResult, allElementsInSearchRange, selected);
					break;
				}
				default:
					continue; // an unknown mode selects nothing and must not act as an empty restrict
				}
				process(field, tc.getMode(), selected);

				if (!tc.getMode().equals(Modes.DENY)) {
					matches.addAll(tempResult.stream().map(e -> e.getName()).collect(Collectors.toSet()));
				}
			}
		}
		log.debug("Tree filter done for dimension: " + dimension.getName() + " - " + (System.currentTimeMillis() - timestamp));
	}

	public Collection<String> getMatches() {
		return matches;
	}

}
