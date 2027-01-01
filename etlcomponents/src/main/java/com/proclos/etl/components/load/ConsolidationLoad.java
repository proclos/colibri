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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.load.DimensionConfigurator;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.node.tree.Consolidation;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.node.tree.UniqueConsolidation;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class ConsolidationLoad extends AbstractDimensionLoad {

	private static final Logger log = LogManager.getLogger(ConsolidationLoad.class);
	private ConsolidationMode mode;

	private static enum ConsolidationMode {
		UNIQUE, UNIQUEROOT, MULTIPLE
	}

	private class ConsolidationHandler {

		private Set<IConsolidation> consolidations = new LinkedHashSet<IConsolidation>();
		private TreeManager uniqueRootTree;
		private IDimension dim;
		private int existingConsolidations = 0;
		private int sourceConsoldiations = 0;

		public ConsolidationHandler(IDimension dim, boolean readExisting) {
			this.dim = dim;
			IElement[] elements = dim.getElements();

			if (readExisting) {
				switch (mode) {
					case UNIQUEROOT: {
						uniqueRootTree = new TreeManager(dim, false);
						uniqueRootTree.setAutoCommit(false);
						existingConsolidations = uniqueRootTree.getConsolidations().length;
						break;
					}
					case UNIQUE: {
						for (IElement e : elements) {
							for (IElement c : e.getChildren()) {
								consolidations.add(new UniqueConsolidation(e, c, c.getWeight(e)));
								existingConsolidations++;
							}
						}
						break;
					}
					case MULTIPLE: {
						for (IElement e : elements) {
							for (IElement c : e.getChildren()) {
								consolidations.add(new Consolidation(e, c, c.getWeight(e)));
								existingConsolidations++;
							}
						}
						break;
					}
				}
			}
		}

		public int getExistingConsolidationCount() {
			return existingConsolidations;
		}

		public int getSourceConsolidationCount() {
			return sourceConsoldiations;
		}

		public void add(IElement parent, IElement child, Double weight) {
			switch (mode) {
				case MULTIPLE: {
					Consolidation c = new Consolidation(parent, child, weight);
					consolidations.remove(c); // ensures that weight of last consolidation is taken.
					consolidations.add(c);
					break;
				}
				case UNIQUE: {
					Consolidation c = new UniqueConsolidation(parent, child, weight);
					consolidations.remove(c); // ensure that only newest consolidation stays.
					consolidations.add(c);
					break;
				}
				case UNIQUEROOT: {
					uniqueRootTree.addConsolidation(parent, child, weight);
				}
			}
			sourceConsoldiations++;
		}

		public void remove(IElement parent, IElement child) {
			Consolidation c = new Consolidation(parent, child, null);
			consolidations.remove(c);
			// in case the parent does not have children anymore
			Consolidation emptyc = new Consolidation(parent, null, null);
			consolidations.add(emptyc);
			sourceConsoldiations++;
		}

		public int getFinalConsolidationCount() {
			int count = 0;
			for (IConsolidation c : consolidations) {
				// do not count consolidations with child=null which are used to remove all consolidations under a node
				if (c.getChild() != null)
					count++;
			}
			return count;
		}

		private boolean isUniquePerRootCons(Map<IElement, Set<IConsolidation>> rootConSets, IElement child) {
			IElement[] exclusive = child.getParents();
			if (exclusive != null && exclusive.length > 1) {
				for (IElement root : rootConSets.keySet()) {
					Set<IConsolidation> c = rootConSets.get(root);
					int count = 0;
					for (IElement e : exclusive) {
						if (e.equals(root) || c.contains(new UniqueConsolidation(null, e, null)))
							count++;
					}
					if (count > 1) {
						return false;
					}
				}
			}
			return true;
		}

		private void setConsolidationsForUniqueRoot() {
			uniqueRootTree.commitConsolidations();
			Map<IElement, IConsolidation> childMap = new HashMap<IElement, IConsolidation>();
			Map<IElement, Set<IConsolidation>> rootConSets = new HashMap<IElement, Set<IConsolidation>>();
			Map<IElement, Set<IConsolidation>> testConSets = new LinkedHashMap<IElement, Set<IConsolidation>>();
			IElement[] rootElements = uniqueRootTree.getRootElements();
			for (IElement e : rootElements) { // calculate ordered unique per root sets containing last added parent
				Set<IConsolidation> uniqueConSet = uniqueRootTree.getConsolidationSet(e, true);
				rootConSets.put(e, uniqueConSet);
			}
			uniqueRootTree.clearConsolidations();
			for (IElement e : rootElements) { // first pass - apply unique per root sets to tree - result may still have illegal nodes due to different consolidations in subtrees
				Set<IConsolidation> rootConSet = rootConSets.get(e);
				for (IConsolidation c : rootConSet) {
					uniqueRootTree.addConsolidation(c.getParent(), c.getChild(), c.getWeight());
				}
			}
			uniqueRootTree.commitConsolidations();
			// now we have stripped subtrees of multiple consolidations. so isUniquePerRootCons will also work if migrating a sub-subtree for one node to an other within the root subtree
			for (IElement e : rootElements) { // filter out illegal nodes
				Set<IConsolidation> rootConSet = rootConSets.get(e);
				testConSets.put(e, rootConSet);
				for (IConsolidation c : rootConSet) {
					IConsolidation cCon = childMap.get(c.getChild());
					// 3 conditions to consider for finally adding consolidation to dim:
					// 1 no existing unique consolidation (over all subtrees)
					// 2 existing unique consolidation, but current consolidation has equal parent and thus is equal
					// 3 multiple consolidation but only a single parent is contained in a single subtree
					if (cCon == null || cCon.getParent().equals(c.getParent()) || isUniquePerRootCons(testConSets, c.getChild())) {
						IConsolidation subTreeCon = new Consolidation(lookupByName(c.getParent().getName()), lookupByName(c.getChild().getName()),
								c.getWeight());
						consolidations.add(subTreeCon);
						if (cCon == null)
							childMap.put(c.getChild(), c);
					}
				}
			}
			uniqueRootTree.clear();
			uniqueRootTree = null;
		}

		public Set<IConsolidation> getConsolidations() {
			if (mode.equals(ConsolidationMode.UNIQUEROOT) && uniqueRootTree != null) {
				setConsolidationsForUniqueRoot();
			}
			return consolidations;
		}

		public IElement lookupByName(String name) {
			return dim.getElementByName(name);
		}

	}

	public ConsolidationLoad() {
		setConfigurator(new DimensionConfigurator());
	}

	public ConsolidationLoad(IConfigurator configurator) throws InitializationException {
		setConfigurator(configurator);
		init();
	}

	private void buildConsolidations(ConsolidationHandler conHandler, Set<IConsolidation> sourceConsolidations) {
		log.debug("Building consolidations handler");
		String parentName = "";
		String childName = "";
		int i = 0;
		for (IConsolidation c : sourceConsolidations) {
			i++;
			try {
				Double weight = c.getWeight();
				parentName = c.getParent().getName();
				childName = c.getChild().getName();
				IElement parent = conHandler.lookupByName(parentName);
				IElement child = conHandler.lookupByName(childName);
				if ((parent != null) && (child != null)) {
					switch (getMode()) {
						case CREATE:
						case UPDATE:
						case INSERT:
						case INSERTPARALLEL:
						case ADD: {
							conHandler.add(parent, child, weight);
							break;
						}
						case DELETE: {
							conHandler.remove(parent, child);
							break;
						}
						default:
					}
				}
			} catch (Exception e) {
				log.warn("Failed to consolidate " + parentName + " with " + childName + "in load " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			}
			if (i % 10000 == 0)
				log.debug("Internally consolidated: " + i);
		}
	}

	protected void exportConsolidations(IDimension manager) throws ComponentRuntimeException {
		IDimension dim = null;
		try {
			log.debug("Retrieving consolidations...");
			dim = getDimension();
			boolean needExisting = (getMode().equals(Modes.INSERT) || getMode().equals(Modes.ADD) || getMode().equals(Modes.DELETE)
					|| getMode().equals(Modes.INSERTPARALLEL));
			mode = ConsolidationMode.MULTIPLE;
			switch (getMode()) {
				case INSERT:
					mode = ConsolidationMode.UNIQUE;
					break;
				case INSERTPARALLEL:
					mode = ConsolidationMode.UNIQUEROOT;
					break;
				default:
					break;
			}

			// Read all elements from the dimension and store them in Consolidation Handler
			ConsolidationHandler conHandler = new ConsolidationHandler(dim, needExisting);
			Set<IConsolidation> sourceConsolidations = manager.getConsolidationSet(null, getMode().equals(Modes.INSERT));

			// Build up new and existing consolidations in Handler
			buildConsolidations(conHandler, sourceConsolidations);
			Set<IConsolidation> finalConsolidationSet = conHandler.getConsolidations();

			if (!getMode().equals(Modes.ADD) && dim.hasConsolidatedElements()) {

				int oldParents = 0;
				if (getMode().equals(Modes.INSERT) || getMode().equals(Modes.INSERTPARALLEL)) {
					// remove all consolidation for the elements not mentioned in the final consolidation list
					HashSet<IElement> elements = new HashSet<IElement>(dim.getElements().length);
					elements.addAll(Arrays.asList(dim.getElements()));
					for (IConsolidation cons : finalConsolidationSet) {
						elements.remove(cons.getParent());
					}
					dim.removeConsolidations(elements.toArray(new IElement[0]));
					oldParents = elements.size();

				} else {
					// Remove all existing consolidations
					oldParents = dim.removeAllConsolidations();
				}
				if (getMode().equals(Modes.UPDATE))
					log.info("Removing all consolidations for dimension update");
				log.debug("Number of parents whose consolidations are removed: " + oldParents);
			}

			log.debug("Writing consolidations in bulk");
			if (finalConsolidationSet.size() > 0) {
				dim.updateConsolidations(finalConsolidationSet.toArray(new IConsolidation[finalConsolidationSet.size()]));
			}
			if (needExisting) {
				log.info("Consolidations in dimension before load: " + conHandler.getExistingConsolidationCount());
			}
			log.info("Consolidations from source: " + conHandler.getSourceConsolidationCount());
			log.info("Consolidations in dimension after load: " + conHandler.getFinalConsolidationCount());
		} catch (Exception e) {
			getContext().fail(log, "Failed to consolidate elements in load " + getName() + ": " + Errors.describe(e), Errors.internal(e));
		} finally {
		}
	}

	public void executeLoad() {
		log.info("Starting load of Consolidations: " + getName());
		try {
			if (getDimension() != null) {
				exportConsolidations(getView().renderTree(Views.PCW).getManager());
			}
		} catch (Exception e) {
			getContext().fail(log, "Cannot load " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			log.debug(e);
		}
		log.info("Finished load of Consolidations " + getName() + ".");
	}

	public void init() throws InitializationException {
		super.init();
	}

}
