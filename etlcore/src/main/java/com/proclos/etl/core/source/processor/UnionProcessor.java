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

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.ColumnNodeFactory;
import com.proclos.etl.core.node.CoordinateNode;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;

public class UnionProcessor extends Processor {

	private IProcessorsProvider processors;
	private IProcessor processor = null;
	private Row row;
	boolean typeWarnings = false;
	private Row targetRow;
	private List<String> names; // the names the sources know the union's columns by
	private int firstSize; // the number of columns of the first source
	private int[] positions; // of the union's columns in the current source
	private static Logger log = LogManager.getLogger(UnionProcessor.class);

	public static IProcessor getInstance(IProcessorsProvider processors) throws ComponentRuntimeException {
		return getInstance(processors, true, null);
	}

	public static IProcessor getInstance(IProcessorsProvider processors, boolean typeWarnings, Row targetRow) throws ComponentRuntimeException {
		if (processors.size() == 0)
			throw new ComponentRuntimeException("Nothing to be processed.");
		if (processors.size() == 1)
			return targetRow == null ? processors.next() : new UnionProcessor(processors, targetRow); // just an optimization
		UnionProcessor p = new UnionProcessor(processors, targetRow);
		p.setTypeWarnings(typeWarnings);
		return p;
	}

	protected UnionProcessor(IProcessorsProvider processors, Row targetRow) throws ComponentRuntimeException {
		this.processors = processors;
		this.targetRow = targetRow;
	}

	protected boolean fillRow(Row targetRow) throws Exception {
		Row sourceRow = processor != null ? processor.next() : null;
		while (sourceRow == null) {
			if (processors.hasNext()) {
				processor = processors.next();
				positions = null;
				sourceRow = processor.next();
			} else
				return false;
		}
		if (positions == null) {
			positions = new int[names.size()];
			boolean byPosition = this.targetRow == null && sourceRow.size() == firstSize;
			for (int i = 0; i < positions.length; i++) {
				positions[i] = ColumnMatch.find(sourceRow, names.get(i), i, names, byPosition);
			}
		}
		for (int i = 0; i < targetRow.size(); i++) {
			((CoordinateNode) targetRow.getColumn(i)).setInput(positions[i] < 0 ? null : sourceRow.getColumn(positions[i]));
		}
		return true;
	}

	private void setTypeWarnings(boolean typeWarnings) {
		this.typeWarnings = typeWarnings;
	}

	protected Row getRow() {
		return row;
	}

	@Override
	protected void init() throws ComponentRuntimeException {
		if (targetRow != null) {
			row = targetRow.clone();
		} else {
			processor = processors.next();
			firstSize = processor.current().size();
			// init the internal row with the uniun of all column
			row = new Row();
			for (IProcessor p : processors.getAvailable()) {
				for (IColumn source : p.current().getColumns()) {
					IColumn target = row.getColumn(source.getName());
					if (target == null) { // column is not yet present in internal row
						CoordinateNode cn = ColumnNodeFactory.getInstance().createCoordinateNode(source.getName(), source);
						row.addColumn(cn);
					} else {// Column is present in internal row.
						if (!target.getValueType().equals(source.getValueType()) && typeWarnings)
							log.warn("Column " + source.getName() + " of source " + p.getName() + " is of data type " + source.getValueType() + ". Type "
									+ target.getValueType() + " was set for this union by a previous source.");
					}
				}
			}
		}
		names = row.getColumns().stream().map(c -> ((CoordinateNode) c).getInputName()).toList();
	}

	@Override
	protected void cleanUp() {
		for (IProcessor p : processors.getAvailable()) {
			if (!p.isClosed())
				p.close();
		}
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		if (targetRow != null) {
			return targetRow.clone();
		} else {
			return super.getOutputDescription();
		}
	}

}
