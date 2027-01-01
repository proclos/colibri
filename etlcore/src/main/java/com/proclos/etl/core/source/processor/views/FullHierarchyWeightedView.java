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

import java.util.List;

import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class FullHierarchyWeightedView extends FullHierarchyView {

	public FullHierarchyWeightedView(IDimension manager) {
		super(manager);
	}

	protected Row initRow(int length) {
		Row row = super.initRow(length);
		// now create weight columns
		for (int i = 1; i < length; i++) {
			CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode("weight" + i, null);
			row.addColumn((i * 2) - 1, c);
		}
		// merge columns
		return row;
	}

	protected INamedValue<ElementType> getWeightColumn(IElement node, IElement parent) {
		Double weight = node.getWeight(parent);
		NamedValue<ElementType> column = new NamedValue<ElementType>(String.valueOf(weight));
		return column;
	}

	public Row fillRow(int current) {
		List<IElement> arow = getSourceRows().get(current);
		fillColumn((CoordinateNode) getTargetRow().getColumn(0), arow.get(0));
		for (int i = 1; i < arow.size(); i++) {
			fillColumn((CoordinateNode) getTargetRow().getColumn((i * 2) - 1), getWeightColumn(arow.get(i), arow.get(i - 1)));
			fillColumn((CoordinateNode) getTargetRow().getColumn((i * 2)), arow.get(i));
		}
		for (int i = (arow.size() * 2) - 1; i < getTargetRow().size(); i++) {
			CoordinateNode c = (CoordinateNode) getTargetRow().getColumn(i);
			c.setValue("");
		}
		return getTargetRow();
	}

}
