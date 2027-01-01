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

package com.proclos.etl.components.transform;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.transform.TreeJoinConfigurator;
import com.proclos.etl.components.config.transform.TreeJoinConfigurator.Hook;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Consolidation;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeColumn;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.joc.IConsolidation;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class TreeJoin extends TreeSource implements ITransform {

	private class TreeJoinProcessor extends Processor implements ITreeProcessor {

		private List<ITreeSource> sources;
		private ITreeManager manager;
		private Row row = new Row();
		private List<IElement> elements;
		private int currentElement = 0;

		public TreeJoinProcessor(List<ITreeSource> sources, ITreeManager manager) {
			this.sources = sources;
			this.manager = manager;
		}

		@Override
		public ITreeManager getManager() {
			return manager;
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (currentElement < elements.size() - 1) {
				currentElement++;
				TreeColumn c = row.getColumn(0, TreeColumn.class);
				c.setElement(elements.get(currentElement));
				return true;
			}
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		public int getRowsAccepted() {
			return elements.size();
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			TreeColumn treeColumn = new TreeColumn();
			row.addColumn(treeColumn);
			elements = new ArrayList<IElement>();
			for (int i = 0; i < hookList.size(); i++) {
				String hook = hookList.get(i);
				Double weight = hookWeights.get(i);
				// empty is default when no root is specified.
				ITreeElement hookNode = (!hook.isEmpty()) ? manager.getElement(hook) : null;
				ITreeSource generator = sources.get(i);
				ITreeProcessor sourceProcessor = generator.generate();
				elements.addAll(Arrays.asList(sourceProcessor.getManager().getElements()));
				IDimension m = generator.getTreeManager();
				manager.addElements(m.getRootElements(), false); // add root elements in correct order. addSubtree changes order if elements have multiple parents.
				manager.addAttributes(m.getAttributes(), false);
				// the links to the hook after all subtrees, in one commit: addSubtree commits its links at once, and each commit
				// copied the hook's children so far (quadratic in the number of roots, e.g. a flat list joined under one node)
				List<IConsolidation> links = new ArrayList<>();
				if (hookNode != null || hook.isEmpty()) {// hook already present
					for (IElement e : m.getRootElements()) {
						manager.addSubtree(e, null);
						if (!hook.isEmpty() && !e.getName().equalsIgnoreCase(hook)) {
							links.add(new Consolidation(hookNode, e, weight));
						}
					}
				} else {// add with hook node on root level
					log.debug("Hook node " + hook + " does not exist yet in joint tree. It is created on root level.");
					ITreeElement newRootNode = manager.provideElement(hook, ElementType.ELEMENT_NUMERIC);
					for (IElement e : m.getRootElements()) {
						manager.addSubtree(e, null);
						links.add(new Consolidation(newRootNode, e, weight));
					}
				}
				manager.addConsolidations(links.toArray(IConsolidation[]::new)); // a TreeManager of its own, autocommit on
			}
			manager.sort(getConfigurator().getSorterDefintion(), getConfigurator().isSortPositions(), true);
		}

		@Override
		protected void cleanUp() {

		}

	}

	private ArrayList<String> hookList = new ArrayList<String>();
	private ArrayList<Double> hookWeights = new ArrayList<Double>();
	private static final Logger log = LogManager.getLogger(TreeJoin.class);

	public TreeJoin() {
		setConfigurator(new TreeJoinConfigurator());
	}

	public TreeJoinConfigurator getConfigurator() {
		return (TreeJoinConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public Row getAttributes() throws ComponentRuntimeException {
		Row row = new Row();
		for (ITreeSource s : getSourceManager().getTreeSources()) {
			row.addColumns(s.getAttributes());
		}
		return row;
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		return initTreeProcessor(new TreeJoinProcessor(getSourceManager().getTreeSources(), new TreeManager(getName())), Facets.INPUT);
	}

	private void addTreeSource(ITreeSource generator, String hookNode, double weight) throws ComponentRuntimeException {
		getSourceManager().add(generator);
		hookList.add(hookNode);
		hookWeights.add(weight);
		invalidateTreeCache();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			addManager(new SourceManager());
			getSourceManager().setAllowDuplicates(true);
			for (Hook hook : getConfigurator().getHooks()) {
				addTreeSource((ITreeSource) hook.source, hook.node, hook.weight);
			}
		} catch (Exception e) {
			throw new InitializationException("In transform " + getConfigurator().getName() + ": " + Errors.describe(e), e);
		}
	}

}
