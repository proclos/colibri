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

import java.util.Iterator;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.tree.TreeColumn;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

public class TreeManagerProcessor extends Processor implements ITreeProcessor {

	private Row row = new Row();
	private int currentElement = 0;
	private IDimension dimension;
	private Iterator<? extends IElement> elementsIterator;

	public TreeManagerProcessor(ITreeProcessor sourceProcessor) throws ComponentRuntimeException {
		this.dimension = sourceProcessor.getManager();
		setSourceProcessor(sourceProcessor);
	}

	public TreeManagerProcessor(IDimension dimension) {
		this.dimension = dimension;
	}

	@Override
	protected boolean fillRow(Row row) throws Exception {
		if (elementsIterator.hasNext()) {
			currentElement++;
			TreeColumn c = row.getColumn(0, TreeColumn.class);
			c.setElement(elementsIterator.next());
			return true;
		}
		return false;
	}

	@Override
	protected Row getRow() throws ComponentRuntimeException {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		TreeColumn treeColumn = new TreeColumn();
		row.addColumn(treeColumn);
		elementsIterator = dimension.getElementsSet().iterator();
	}

	@Override
	public IDimension getManager() {
		return dimension;
	}

	public int getRowsAccepted() {
		return currentElement;
	}

	@Override
	protected void cleanUp() {

	}

}
