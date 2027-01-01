/*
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

package com.proclos.etl.core.persistence;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

public interface IStoreBackend {

	/**
	 * writes the data held by the current row to the Datastore using the settings defined by {@link #setDefinition(PersistorDefinition)}
	 * 
	 * @throws ComponentRuntimeException
	 */
	public void write() throws ComponentRuntimeException;

	/**
	 * commits the changes written in the Store
	 * 
	 * @throws ComponentRuntimeException
	 */
	public void commit() throws ComponentRuntimeException;

	/**
	 * get the current number of rows in the datastore
	 * 
	 * @throws ComponentRuntimeException
	 * @return number of rows in the current table
	 */
	public long getCurrentRowCount() throws ComponentRuntimeException;

	public void close() throws ComponentRuntimeException;

	public String getKey();

	public void setDefinition(PersistorDefinition definition) throws ComponentRuntimeException;

	public PersistorDefinition getDefinition() throws ComponentRuntimeException;

	public void setWriteable() throws ComponentRuntimeException;

	public void populate(IProcessor processor) throws ComponentRuntimeException;

	public IPersistence getPersistence() throws ComponentRuntimeException;

	/** Why rows given to this store are missing in it (the first reason), null when all were written. */
	public default String getFailure() {
		return null;
	}

}
