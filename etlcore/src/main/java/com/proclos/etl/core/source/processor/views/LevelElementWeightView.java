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
import java.util.HashMap;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class LevelElementWeightView implements IModelView {

	protected List<IElement> elements;
	protected List<Integer> levels;
	protected Row row = new Row();
	private int currentLevel;
	protected HashMap<Integer, Double> weightsMap;
	private double defaultWeight = 1;
	private int index = 0;

	protected Row getTargetRow() {
		return row;
	}

	public Row fillRow(int current) {
		CoordinateNode level = row.getColumn(0, CoordinateNode.class);
		level.setValue(levels.get(current));
		CoordinateNode element = row.getColumn(1, CoordinateNode.class);
		element.setValue(elements.get(current).getName());
		CoordinateNode weight = row.getColumn(2, CoordinateNode.class);
		Double weightValue = weightsMap.get(current);
		weight.setValue(weightValue != null ? weightValue : defaultWeight);
		return row;
	}

	private void addRows(IDimension manager) throws ComponentRuntimeException {
		elements = new ArrayList<IElement>();
		levels = new ArrayList<Integer>();
		weightsMap = new HashMap<Integer, Double>();
		currentLevel = 1;
		for (IElement c : manager.getRootElements()) {
			addRows(manager, c, null);
		}
	}

	private void addRows(IDimension manager, IElement child, IElement parent) {

		elements.add(child);

		if (parent != null) {
			Double weightValue = child.getWeight(parent);
			if (weightValue != 1)
				weightsMap.put(index, weightValue);
		}

		index++;

		levels.add(currentLevel++);

		IElement[] children = manager.getElementByName(child.getName()).getChildren();
		for (IElement c : children) {
			addRows(manager, c, child);
		}
		currentLevel--;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		currentLevel = 1;
		CoordinateNode level = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameLevel(), null);
		CoordinateNode element = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameElement(), null);
		CoordinateNode weight = ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameWeight(), null);
		// now build the row
		row.addColumn(level);
		row.addColumn(element);
		row.addColumn(weight);
		// get root nodes
		return row;
	}

	public void init(IDimension manager) throws ComponentRuntimeException {
		addRows(manager);
		currentLevel = 1;
	}

	@Override
	public int size() {
		return elements.size();
	}

}
