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

import java.util.Arrays;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class ElementAttributesView implements IModelView {

	private List<IElement> elements;
	private Row row = new Row();
	private IDimension manager;
	private AttributesUtil attributes;

	/*
	 * protected ColumnNodeManager getColumns() { return columns; }
	 */

	protected List<IElement> getElements() {
		return elements;
	}

	protected Row getTargetRow() {
		return row;
	}

	protected CoordinateNode fillElement(int currentRow) {
		IElement node = elements.get(currentRow);
		// get element node as the first column
		CoordinateNode element = row.getColumn(0, CoordinateNode.class);
		element.setValue(node.getName());
		return element;
	}

	public Row fillRow(int current) {
		fillElement(current);
		for (int i = 0; i < attributes.getAttributes().size(); i++) {
			attributes.fillAttribute(elements.get(current), i, manager);
		}
		return row;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		attributes = new AttributesUtil(attributeRow);
		// add a coordinate node for the dimension element
		CoordinateNode element = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameElement(), null);
		// now build the row
		row.addColumn(element);
		row.addColumns(attributes.getAttributes());
		return row;
	}

	public void init(IDimension manager) throws ComponentRuntimeException {
		this.manager = manager;
		// get all nodes
		elements = Arrays.asList(manager.getElements());
	}

	public int size() {
		return elements.size();
	}

}
