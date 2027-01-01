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

package com.proclos.etl.core.source.processor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.views.ElementAttributesView;
import com.proclos.etl.core.source.processor.views.FullHierarchyView;
import com.proclos.etl.core.source.processor.views.FullHierarchyWeightedView;
import com.proclos.etl.core.source.processor.views.IModelView;
import com.proclos.etl.core.source.processor.views.LevelElementWeightAttributesView;
import com.proclos.etl.core.source.processor.views.LevelElementWeightView;
import com.proclos.etl.core.source.processor.views.NCAttributesView;
import com.proclos.etl.core.source.processor.views.NCView;
import com.proclos.etl.core.source.processor.views.ParentChildView;
import com.proclos.etl.core.source.processor.views.ParentChildWeightAttributesTypeView;
import com.proclos.etl.core.source.processor.views.ParentChildWeightAttributesView;
import com.proclos.etl.core.source.processor.views.ParentChildWeightView;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IDimension;

public class TreeViewProcessor extends Processor implements ITreeProcessor {

	private int current = 0;
	private Row row;
	private IModelView modelView;
	private Views view;
	private ITreeSource source;
	private ITreeProcessor processor;

	public TreeViewProcessor(ITreeSource source, Views view) {
		this.view = view;
		this.source = source;
	}

	public TreeViewProcessor(ITreeProcessor processor, Views view) {
		this.view = view;
		this.processor = processor;
	}

	public TreeViewProcessor(ITreeSource source, Views view, boolean description) throws ComponentRuntimeException {
		this.view = view;
		this.source = source;
		if (description)
			initRow();
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected boolean fillRow(Row row) throws ComponentRuntimeException {
		if (modelView == null) {
			// Tree Processor has already been closed
			return false;
		}
		if (current < modelView.size()) {
			row = modelView.fillRow(current);
			current++;
			return true;
		}
		// reset the processor for new use
		// reset();
		return false;
	}

	public Views getFormat() {
		return view;
	}

	protected boolean initRow() throws ComponentRuntimeException {
		boolean generated = false;
		switch (view) {
			case FH: {
				setSourceProcessor(getTreeProcessor()); // we need to generate to init rows
				modelView = new FullHierarchyView(getTreeProcessor().getManager());
				generated = true;
				break;
			}
			case FHW: { // we need to generate to init rows
				setSourceProcessor(getTreeProcessor());
				modelView = new FullHierarchyWeightedView(getTreeProcessor().getManager());
				generated = true;
				break;
			}
			case EA:
				modelView = new ElementAttributesView();
				break;
			case PC:
				modelView = new ParentChildView();
				break;
			case PCW:
				modelView = new ParentChildWeightView();
				break;
			case PCWA:
				modelView = new ParentChildWeightAttributesView();
				break;
			case NCW:
				modelView = new NCView();
				break;
			case NCWA:
				modelView = new NCAttributesView();
				break;
			case PCWAT:
				modelView = new ParentChildWeightAttributesTypeView();
				break;
			case LEW:
				modelView = new LevelElementWeightView();
				break;
			case LEWTA:
				modelView = new LevelElementWeightAttributesView();
				break;
			default:
				throw new ComponentRuntimeException("Tree View of format " + view.toString() + " not supported yet.");
		}
		row = modelView.setupRow(getAttributeRow());
		return generated;
	}

	protected ITreeProcessor getTreeProcessor() throws ComponentRuntimeException {
		if (processor == null && source != null) {
			processor = source.generate();
		}
		if (processor == null)
			throw new ComponentRuntimeException("Cannot build view on null tree.");
		return processor;
	}

	protected Row getAttributeRow() throws ComponentRuntimeException {
		IDimension manager = getTreeProcessor().getManager();
		if (source == null || (source.getAttributes().size() == 1 && source.getAttributes().getColumn(0).getName().equals("*"))) { // also generate if attributes are dynamic
			IAttribute[] attributes = manager.getAttributes();
			// This view is about to read every one of these attributes for
			// every element (see ElementAttributesView/AttributesUtil, the
			// consumer of this row) -- on a backend that resolves attribute
			// values lazily (joc-flux-embedded), let it bulk-load them up
			// front instead of paying for each one on first access mid-loop.
			// No-op on a backend without lazy attribute values (legacy Palo).
			manager.preloadAttributes(Arrays.asList(attributes));
			Row result = new Row();
			for (IAttribute a : attributes) {
				result.addColumn(ColumnNodeFactory.getInstance().createAttributeNode(a, null));
			}
			return result;
		} else {
			Row sourceAttributes = source.getAttributes();
			List<IAttribute> selected = new ArrayList<>(sourceAttributes.getColumns().size());
			for (IColumn c : sourceAttributes.getColumns()) {
				IAttribute a = manager.getAttributeByName(c.getName());
				if (a != null) {
					selected.add(a);
				}
			}
			manager.preloadAttributes(selected);
			return sourceAttributes;
		}
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (!initRow()) {
			// init treeprocessor here!
			setSourceProcessor(getTreeProcessor());
		}
		modelView.init(getTreeProcessor().getManager());
	}

	@Override
	public IDimension getManager() throws ComponentRuntimeException {
		return getTreeProcessor().getManager();
	}

	@Override
	protected void cleanUp() {
		modelView = null;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return row;
	}
}
