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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.INamed;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class ParentChildView implements IModelView {

	private IDimension manager;
	private List<List<IElement>> rows = new ArrayList<List<IElement>>();
	private Row row;
	private static final Logger log = LogManager.getLogger(ParentChildView.class);

	/** An element's name, empty for none (elements are not {@code INamed}: the OLAP interfaces don't depend on etlcore). */
	protected void fillColumn(CoordinateNode target, IElement source) {
		target.setValue(source != null ? source.getName() : "");
	}

	protected void fillColumn(CoordinateNode target, INamed source) {
		if (source != null) {
			target.setValue(source.getName());
		} else {
			target.setValue("");
		}
	}

	protected List<List<IElement>> getSourceRows() {
		return rows;
	}

	protected Row getTargetRow() {
		return row;
	}

	protected IDimension getTree() {
		return manager;
	}

	public Row fillRow(int current) {
		List<IElement> arow = rows.get(current);
		for (int i = 0; i < arow.size(); i++) {
			fillColumn((CoordinateNode) row.getColumn(i), arow.get(i));
		}
		return row;
	}

	public Row setupRow(Row attributeRow) throws ComponentRuntimeException {
		row = new Row();
		row.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameParent(), null));
		row.addColumn(ColumnNodeFactory.getInstance().createCoordinateNode(NamingUtil.getElementnameChild(), null));
		return row;
	}

	public void init(IDimension manager) throws ComponentRuntimeException {
		this.manager = manager;
		Set<IElement> visited = new HashSet<IElement>();
		for (IElement child : manager.getDescendants(null, false)) {
			if (!visited.contains(child)) {
				visited.add(child);
				if (child.getParentCount() == 0) {
					List<IElement> arow = new ArrayList<IElement>();
					arow.add(null);
					arow.add(child);
					rows.add(arow);
				} else
					for (IElement parent : child.getParents()) {
						if (!parent.equals(child)) {
							List<IElement> arow = new ArrayList<IElement>();
							arow.add(parent);
							arow.add(child);
							rows.add(arow);
						} else
							log.warn("Found identical parent and child: " + parent.getName() + ". Ignoring it..");
					}
			}
		}
	}

	public int size() {
		return rows.size();
	}
}
