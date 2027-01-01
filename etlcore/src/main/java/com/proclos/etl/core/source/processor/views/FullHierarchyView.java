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
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamed;
import com.proclos.etl.core.node.Row;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class FullHierarchyView implements IModelView {

	private List<List<IElement>> rows;
	private Row row;
	IDimension manager;

	public FullHierarchyView(IDimension manager) {
		this.manager = manager;
	}

	protected Row initRow(int length) {
		Row row = new Row();
		for (int i = 0; i < length; i++) {
			CoordinateNode coordinate = ColumnNodeFactory.getInstance().createCoordinateNode("level" + (i + 1), null);
			row.addColumn(coordinate);
		}
		return row;
	}

	protected List<List<IElement>> getRows(IDimension manager, IElement n, List<IElement> path, List<List<IElement>> rows) {
		IElement[] children = manager.getElementByName(n.getName()).getChildren();
		for (IElement c : children) {
			path.add(n);
			getRows(manager, c, path, rows);
			path.remove(n);
		}
		if (children.length == 0) {
			path.add(n);
			List<IElement> arow = new ArrayList<IElement>(path.size());
			arow.addAll(path);
			rows.add(arow);
			path.remove(n);
		}
		return rows;
	}

	protected void fillColumn(CoordinateNode target, INamed source) {
		target.setValue(source.getName());
	}

	/** An element's name (elements are not {@code INamed}: the OLAP interfaces don't depend on etlcore). */
	protected void fillColumn(CoordinateNode target, IElement source) {
		target.setValue(source.getName());
	}

	public Row fillRow(int current) {
		List<IElement> arow = rows.get(current);
		for (int i = 0; i < arow.size(); i++) {
			fillColumn((CoordinateNode) row.getColumn(i), arow.get(i));
		}
		for (int i = arow.size(); i < row.size(); i++) {
			CoordinateNode c = (CoordinateNode) row.getColumn(i);
			c.setValue("");
		}
		return row;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		rows = new ArrayList<List<IElement>>();
		for (IElement c : manager.getRootElements()) {
			rows = getRows(manager, c, new ArrayList<IElement>(), rows);
		}
		// rows may have different length due to non-symmetric trees - thus determine row with max length
		int maxLength = 1;
		for (List<IElement> arow : rows) {
			if (arow.size() > maxLength) {
				maxLength = arow.size();
			}
		}
		// create internal row based on row with max length
		row = initRow(maxLength);
		return row;
	}

	public void init(IDimension manager) {
		// init has to be done in setupRow since we cannot determine output description otherwise due to asymmetric trees.
	}

	public int size() {
		return rows.size();
	}

	protected List<List<IElement>> getSourceRows() {
		return rows;
	}

	protected Row getTargetRow() {
		return row;
	}

}
