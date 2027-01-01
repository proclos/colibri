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

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.transform.TreeConfigurator;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.LevelNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.TreeSource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.ListProcessorsProvider;
import com.proclos.etl.core.source.processor.TreeBuildProcessor;
import com.proclos.etl.core.source.processor.UnionProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.transform.TransformInputProcessor;
import com.proclos.joc.IElement.ElementType;

public class TreeFH extends TreeSource implements ITransform {

	private Row columns;
	private String defaultElement;
	private String defaultParentElement;
	boolean skipEmptyLevel;
	private ElementType globalElementType;
	private static Logger log = LogManager.getLogger(TreeFH.class);

	public TreeFH() {
		setConfigurator(new TreeConfigurator());
	}

	public TreeConfigurator getConfigurator() {
		return (TreeConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public Row getRow() {
		return columns;
	}

	protected FunctionManager getFunctionManager() {
		return (FunctionManager) getManager(ITypes.Functions);
	}

	protected List<LevelNode> getLevels() {
		return getRow().getColumns(LevelNode.class);
	}

	public Row getAttributes() {
		Row row = new Row();
		for (Attribute attributeDef : getConfigurator().getAttributes()) {
			row.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(attributeDef, null));
		}
		return row;
	}

	public IProcessor getProcessor(Views view) throws ComponentRuntimeException {
		// check if format is not given, which causes no generation but a pass-through of the input source.
		if (view.equals(Views.NONE))
			return getSourceProcessor(getSampleSize());
		// else generate and Render Tree
		return super.getProcessor(view);
	}

	public IProcessor getSourceProcessor(int size) throws ComponentRuntimeException {
		if (isExecutable()) {
			// return native format
			IProcessor sourceProcessor = initProcessor(UnionProcessor.getInstance(new ListProcessorsProvider(getSourceManager().getProcessors(size))),
					Facets.INPUT);
			IProcessor processor = initProcessor(new TransformInputProcessor(sourceProcessor, getFunctionManager(), getRow()), Facets.HIDDEN);
			processor.setLastRow(size);
			return processor;
		}
		return null;
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		if (ElementType.ELEMENT_STRING.equals(globalElementType) && getLevels().size() > 1) {
			log.warn("Dimension is of type STRING. This will not allow consolidated values!");
		}
		IProcessor processor = getSourceProcessor(0);
		// add default element
		TreeBuildProcessor treeBuilder = new TreeBuildProcessor(processor, Views.FHWA);
		treeBuilder.setAttributes(getAttributes().getColumns(AttributeNode.class));
		treeBuilder.setSkipEmptyLevel(skipEmptyLevel);
		treeBuilder.setGlobalElementType(globalElementType);
		treeBuilder.setDefaultElement(defaultElement);
		treeBuilder.setDefaultParentElement(defaultParentElement);
		treeBuilder.setConsolidationMode(getConfigurator().getConsolidationMode());
		initProcessor(treeBuilder, Facets.HIDDEN).run();
		treeBuilder.getManager().sort(getConfigurator().getSorterDefintion(), getConfigurator().isSortPositions(), true);
		setTreeManager(treeBuilder.getManager());
		// Check the number of levels in tree
		int levelsCount = getTreeManager().getLevelsCount();
		log.debug("Number of Levels: " + levelsCount);
		if (levelsCount > getLevels().size())
			log.warn("Transform " + getName() + " defines " + getLevels().size() + " levels but the resulting tree has a maximum depth of " + levelsCount
					+ ". Check the uniqueness of data between the levels.");
		return treeBuilder;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row result = new Row();
		result.addColumns(getLevels());
		return result;
	}

	public void init() throws InitializationException {
		super.init();
		try {
			columns = getConfigurator().getRow();
			addManager(new SourceManager());
			addManager(new FunctionManager());
			getSourceManager().addAll(getConfigurator().getSources());
			getFunctionManager().addAll(getConfigurator().getFunctions());
			defaultElement = getConfigurator().getDefaultElement();
			defaultParentElement = getConfigurator().getDefaultParentElement();
			skipEmptyLevel = getConfigurator().getSkipEmptyLevel();
			globalElementType = getConfigurator().getGlobalElementType();
			if (defaultParentElement != null && defaultElement == null)
				throw new InitializationException("No default parent element can be defined without a default element");
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}
}
