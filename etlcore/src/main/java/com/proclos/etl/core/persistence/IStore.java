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
import com.proclos.etl.core.persistence.Datastore.ConnectorTypes;
import com.proclos.etl.core.source.processor.IProcessor;

public interface IStore extends IStoreBackend {

	public String escapeName(String name) throws ComponentRuntimeException;

	public IProcessor getFilteredProcessor(String[] names, String[] values, int[] lengths, int lines) throws ComponentRuntimeException;

	public IProcessor getProcessor(String query, int lines) throws ComponentRuntimeException;

	public IProcessor getProcessor(int lines) throws ComponentRuntimeException;

	public String getLocator();

	public String getSchemaName();

	public String getTableName();

	public String getConnector();

	public ConnectorTypes getConnectorType();

	public boolean isWriteable();

	public boolean hasDefinition();

	public void dropData() throws ComponentRuntimeException;

	public default Boolean getDistributed() {
		return false;
	}

	public default String getSqlQuery() {
		return null;
	}

	/**
	 * Ends the write like {@link #commit()}.
	 *
	 * @param complete false when the source broke off or the run was stopped before its last row: a cache is then discarded, a
	 *                 fail-safe table restored
	 */
	public void commit(boolean complete) throws ComponentRuntimeException;

	/** Whether this is a cache whose source broke off: its table is gone and it can't be read. */
	public default boolean isDiscarded() {
		return false;
	}

	/** Why rows given to this store are missing in it (the first reason), null when all were written. */
	public default String getFailure() {
		return null;
	}

}
