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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

public class ParentChildWeightAttributesTypeView extends ParentChildWeightAttributesView {

	private static final Logger log = LogManager.getLogger(ParentChildWeightAttributesTypeView.class);

	protected CoordinateNode getTypeCoordinate() {
		CoordinateNode c = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameNodeType(), null);
		return c;
	}

	private String reduceTypeString(ElementType type) {
		switch (type) {
			case ELEMENT_CONSOLIDATED:
				return "C";
			case ELEMENT_NUMERIC:
				return "N";
			case ELEMENT_STRING:
				return "S";
			default:
				log.error("Element type " + String.valueOf(type) + " can not be mapped.");
		}
		return null;
	}

	protected INamedValue<ElementType> getTypeColumn(IElement node, ElementType type) {
		NamedValue<ElementType> column = new NamedValue<ElementType>(reduceTypeString(type));
		return column;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		// get a parent child row
		Row row = super.setupRow(attributeRow);
		// add the type coordinate
		row.addColumn(getTypeCoordinate());
		return row;
	}

	public Row fillRow(int current) {
		Row row = super.fillRow(current);
		IElement node = getTree().getElementByName(getTargetRow().getColumn(1).getValueAsString());
		fillColumn((CoordinateNode) getTargetRow().getColumn(NamingUtil.getElementnameNodeType()), getTypeColumn(node, node.getType()));
		return row;
	}

}
