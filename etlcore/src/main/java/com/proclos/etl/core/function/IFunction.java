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

package com.proclos.etl.core.function;

import java.util.ArrayList;
import java.util.List;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface for Transformers o implement. A Transformer is a Sub-Component of a {@link com.proclos.etl.core.transform.ITransform Pipeline}, which is able to accept one or more
 * columns of data as input and delivers one output based on the implemented transformation.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IFunction extends IColumn, IComponent {

	/**
	 * Gets the input Columns of this Transformer as a Row.
	 * 
	 * @return the Row holding the input columns.
	 */
	public Row getInputs();

	/**
	 * Gets the number of actual dispatches to a calculation. This number may be less than the number of input rows processed due to internal caching
	 * 
	 * @return the number of calculations done.
	 */
	public int getCalculationCount();

	/**
	 * Allows to set an external row count column of an input processor, making the row count of this processor accessible.
	 * 
	 * @param rowCountColumn the column holding the row count. Has to be of ValueType Integer.
	 */
	public void setRowCountColumn(IColumn rowCountColumn);

	/**
	 * gets the row count of the input processor for this function.
	 * 
	 * @return
	 */
	public int getRowCount();

	/**
	 * closes and frees all resources used by this function
	 */
	public void close();

	public boolean isForceEval();

	public boolean isCached();

	public List<IProcessor> getUsedProcessorList();

	public default boolean isSerial() {
		if (!isCached()) { // assume non cached functions always serial, since they typically depend on internal state
			return true;
		}
		List<IComponent> deps = getDependencies(new ArrayList<IComponent>(), false); // has any dependencies, calculate non recursive
		for (IComponent d : deps) {
			if (!(d instanceof IOLAPConnection)) { // we can use OLAPConnection in parallel. All others we have to assume we cannot.
				return true;
			}
		}
		return false;
	}

	public default void shareStaticResources(IFunction cloneFunction) throws ComponentRuntimeException {
	}

}
