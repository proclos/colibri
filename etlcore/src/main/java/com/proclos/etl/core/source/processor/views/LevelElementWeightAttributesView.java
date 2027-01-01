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

import java.util.HashMap;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamedValue;
import com.proclos.etl.core.node.NamedValue;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.Attribute;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement.ElementType;

public class LevelElementWeightAttributesView extends LevelElementWeightView {

	private static final Logger log = LogManager.getLogger(LevelElementWeightAttributesView.class);

	private AttributesUtil attributes;
	private Map<String, IAttribute> attributeMap = new HashMap<>();

	protected Row getTargetRow() {
		return row;
	}

	private IAttribute getAttribute(String name) {
		if (attributeMap.containsKey(name)) {
			return attributeMap.get(name);
		}
		IAttribute att = new Attribute(name, ElementType.ELEMENT_STRING);
		attributeMap.put(name, att);
		return att;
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

	protected INamedValue<ElementType> getTypeColumn(ITreeElement node, ElementType type) {
		NamedValue<ElementType> column = new NamedValue<ElementType>(reduceTypeString(type));
		return column;
	}

	public Row fillRow(int current) {
		super.fillRow(current);
		CoordinateNode type = row.getColumn(3, CoordinateNode.class);
		type.setValue(reduceTypeString(elements.get(current).getType()));
		for (int i = 4; i < row.size(); i++) {
			row.getColumn(i).setValue(elements.get(current).getAttributeValue(getAttribute(row.getColumn(i).getName())));
		}

		return row;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		super.setupRow(attributeRow);
		CoordinateNode type = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameNodeType(), null);
		row.addColumn(type);
		attributes = new AttributesUtil(attributeRow);
		row.addColumns(attributes.getAttributes());
		return row;
	}

	@Override
	public int size() {
		return elements.size();
	}

}
