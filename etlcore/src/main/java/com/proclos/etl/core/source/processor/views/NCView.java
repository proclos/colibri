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

package com.proclos.etl.core.source.processor.views;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class NCView implements IModelView {
	private List<String> types = new ArrayList<String>();
	private List<IElement> elements = new ArrayList<IElement>();
	private IElement lastParent = null;
	private Row row = new Row();
	private IDimension manager;

	protected CoordinateNode fillType(int currentRow) {
		CoordinateNode type = (CoordinateNode) getTargetRow().getColumn(0);
		// set constant input depending on type
		type.setValue(types.get(currentRow));
		return type;
	}

	protected List<IElement> getElements() {
		return elements;
	}

	protected Row getTargetRow() {
		return row;
	}

	protected IDimension getTree() {
		return manager;
	}

	protected CoordinateNode fillElement(int currentRow) {
		IElement node = getElements().get(currentRow);
		// get element node as the first column
		CoordinateNode element = (CoordinateNode) getTargetRow().getColumn(1);
		element.setValue(node.getName());
		return element;
	}

	protected CoordinateNode fillWeight(int currentRow, String type) {
		IElement node = getElements().get(currentRow);
		CoordinateNode weight = (CoordinateNode) getTargetRow().getColumn(2);
		if (!(type.length() == 0)) { // N Rows have no weight.
			weight.setValue("");
			lastParent = node;
		} else {// set weight column as input
			weight.setValue(node.getWeight(lastParent));
		}
		return weight;
	}

	public Row fillRow(int current) {
		fillType(current);
		fillElement(current);
		fillWeight(current, types.get(current));
		return getTargetRow();
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		CoordinateNode type = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameType(), null);
		CoordinateNode element = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameElement(), null);
		CoordinateNode weight = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameWeight(), null);
		getTargetRow().addColumn(type);
		getTargetRow().addColumn(element);
		getTargetRow().addColumn(weight);
		return getTargetRow();
	}

	public void init(IDimension manager) throws ComponentRuntimeException {
		this.manager = manager;
		for (IElement node : manager.getElements()) {
			if (node.getChildCount() == 0)
				elements.add(node);
		}
		// Add N / S types for the leaf nodes
		for (IElement element : elements) {
			ElementType e = element.getType();
			switch (e) {
				case ELEMENT_NUMERIC:
					types.add("N");
					break;
				case ELEMENT_STRING:
					types.add("S");
					break;
				default:
					types.add("N");
					break;
			}
		}
		// process unique branch nodes in reverse order (so that root comes last)
		Set<IElement> visited = new HashSet<IElement>();
		List<? extends IElement> branches = manager.getDescendants(null, false);
		for (int i = branches.size() - 1; i >= 0; i--) {
			IElement t = branches.get(i);
			if (t.getChildCount() > 0 && !visited.contains(t)) {
				visited.add(t);
				elements.add(t);
				// Add a C type for the consolidation definition
				types.add("C");
				// get the consolidated children
				IElement[] children = t.getChildren();
				// Add empty types of children enumeration
				for (int j = 0; j < children.length; j++) {
					elements.add(children[j]);
					types.add("");
				}
			}
		}
	}

	public int size() {
		return getElements().size();
	}

}
