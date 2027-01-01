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

package com.proclos.etl.core.execution.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.execution.IStateManager;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;

public class TransientStateManager implements IStateManager {

	long stateIdcount = 0;
	private HashMap<Long, ExecutionState> lookup = new HashMap<Long, ExecutionState>();
	private LinkedList<Long> fifo = new LinkedList<Long>();
	private int cacheSize = 10;

	@Override
	public ExecutionState provideState(ExecutionTypes type, Locator locator) throws ComponentRuntimeException {
		TransientExecutionState state = new TransientExecutionState(locator);
		state.setId(stateIdcount++);
		state.setExecutionType(type);
		state.init();
		return state;
	}

	@Override
	public boolean save(ExecutionState state) {
		synchronized (lookup) {
			boolean found = lookup.containsKey(state.getId());
			if (!found) {
				if (fifo.size() >= cacheSize) {
					Long removeKey = fifo.removeLast();
					lookup.remove(removeKey);
				}
				Long key = state.getId();
				fifo.addFirst(key);
				lookup.put(key, state);
			}
			return !found;
		}
	}

	@Override
	public void remove(ExecutionState state) {
		synchronized (lookup) {
			lookup.remove(state.getId());
			fifo.remove(state.getId());
		}
	}

	@Override
	public ExecutionState getResult(Long id) {
		return lookup.get(id);
	}

	@Override
	public String getMessagesText(ExecutionState state, String type, Long timestamp, int start, int pagesize) throws ComponentRuntimeException {
		// we do not store messages in runtime mode
		return "";
	}

	@Override
	public List<IExecutionDetail> getExecutionDetails(long stateId) throws ComponentRuntimeException {
		List<IExecutionDetail> result = new ArrayList<IExecutionDetail>();
		ExecutionState state = getResult(stateId);
		if (state != null) {
			result.addAll(state.getDetails().values());
		}
		return result;
	}

	@Override
	public IExecutionDetail provideDetail() {
		return new TransientExecutionDetail();
	}

	public void setCacheSize(int cacheSize) {
		this.cacheSize = cacheSize;
	}

	public void clear() {
		lookup.clear();
	}

}
