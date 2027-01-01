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

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ParentChildWeightView extends ParentChildView {

	protected CoordinateNode getWeightCoordinate() {
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameWeight(), null);
		return c;
	}

	protected INamedValue<ElementType> getWeightColumn(IElement node, IElement parent) {
		Double weight = node.getWeight(parent);
		NamedValue<ElementType> column = new NamedValue<ElementType>(String.valueOf(weight));
		return column;
	}

	public Row fillRow(int current) {
		List<IElement> arow = getSourceRows().get(current);
		fillColumn((CoordinateNode) getTargetRow().getColumn(0), arow.get(0));
		fillColumn((CoordinateNode) getTargetRow().getColumn(1), arow.get(1));
		fillColumn((CoordinateNode) getTargetRow().getColumn(2), getWeightColumn(arow.get(1), arow.get(0)));
		return getTargetRow();
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		// get a parent child row
		Row row = super.setupRow(attributeRow);
		// add the weight coordinate
		row.addColumn(getWeightCoordinate());
		return row;
	}

}
