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

import com.proclos.etl.components.config.transform.TreePCConfigurator;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.node.AttributeNode;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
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

public class TreePC extends TreeSource implements ITransform {

	private Row columns;
	protected String defaultElement;
	protected String defaultParentElement;

	public TreePC() {
		setConfigurator(new TreePCConfigurator());
	}

	public TreePCConfigurator getConfigurator() {
		return (TreePCConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public Row getRow() {
		return columns;
	}

	protected List<CoordinateNode> getCoordinates() {
		return getRow().getColumns(CoordinateNode.class);
	}

	protected FunctionManager getFunctionManager() {
		return (FunctionManager) getManager(ITypes.Functions);
	}

	public Row getAttributes() {
		Row row = new Row();
		row.addColumns(getRow().getColumns(AttributeNode.class));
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
			Row attributes = getAttributes();
			if (attributes.size() == 1 && attributes.getColumn(0).getName().equals("*") && attributes.getColumn(0).getValueAsString().equals("*")) {// dynamic attributes
				getRow().removeColumn(attributes.getColumn(0));
				attributes = new Row();
				for (IColumn c : sourceProcessor.current().getColumns()) {
					if (!getRow().containsColumn(c.getName())) {
						// define as attribute
						Attribute definition = new Attribute(c.getName(), ElementType.ELEMENT_STRING);
						AttributeNode acolumn = ColumnNodeFactory.getInstance().createAttributeNode(definition, new Column(c.getName()));
						attributes.addColumn(acolumn);
					}
				}
				getRow().addColumns(attributes);
			}
			IProcessor processor = initProcessor(new TransformInputProcessor(sourceProcessor, getFunctionManager(), getRow()), Facets.HIDDEN);
			processor.setLastRow(size);
			return processor;
		}
		return null;
	}

	public ITreeProcessor buildTree() throws ComponentRuntimeException {
		IProcessor sourceProcessor = getSourceProcessor(getSampleSize());
		TreeBuildProcessor treeBuilder = new TreeBuildProcessor(sourceProcessor, Views.PCWA);
		treeBuilder.setAttributes(getAttributes().getColumns(AttributeNode.class));
		treeBuilder.setDefaultElement(defaultElement);
		treeBuilder.setDefaultParentElement(defaultParentElement);
		treeBuilder.setConsolidationMode(getConfigurator().getConsolidationMode());
		initProcessor(treeBuilder, Facets.HIDDEN).run();
		treeBuilder.getManager().sort(getConfigurator().getSorterDefintion(), getConfigurator().isSortPositions(), true);
		setTreeManager(treeBuilder.getManager());
		return treeBuilder;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		Row row = new Row();
		row.addColumns(getRow().getColumns(CoordinateNode.class));
		return row;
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
			if (defaultParentElement != null && defaultElement == null)
				throw new InitializationException("No default parent element can be defined without a default element");
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
