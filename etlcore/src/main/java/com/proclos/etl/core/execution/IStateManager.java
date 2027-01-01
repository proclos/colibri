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

package com.proclos.etl.core.execution;

import java.util.List;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;

public interface IStateManager {

	public ExecutionState provideState(ExecutionTypes type, Locator locator) throws ComponentRuntimeException;

	public boolean save(ExecutionState state) throws ComponentRuntimeException;

	public void remove(ExecutionState state) throws ComponentRuntimeException;

	public ExecutionState getResult(Long id) throws ComponentRuntimeException;

	/**
	 * Brings the error and warning counts of the running executions up to date, where log messages are counted
	 * with a delay. Called before the status of an execution is derived from its counts.
	 */
	public default void flushLog() {
	}

	public String getMessagesText(ExecutionState state, String type, Long timestamp, int start, int pagesize) throws ComponentRuntimeException;

	public List<? extends IExecutionDetail> getExecutionDetails(long stateId) throws ComponentRuntimeException;

	public IExecutionDetail provideDetail();
}
