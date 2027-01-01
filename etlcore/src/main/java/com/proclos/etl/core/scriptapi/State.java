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

package com.proclos.etl.core.scriptapi;

import java.time.Instant;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.execution.ResultCodes.Codes;

public class State {

	private ExecutionState executionState;
	private Codes code;

	public State(ExecutionState executionState, boolean substate, int initialErrors, int initialWarnings) {
		this.executionState = executionState;
		code = executionState.getStatus();
		if (substate) { // calculate state information for executable subcomponents, which is necessary, since main job is still running
			if (code.equals(Codes.statusRunning)) { // execution is not already stopped.
				code = Codes.statusOK;
				if (getWarnings() - initialWarnings > 0)
					code = Codes.statusWarnings;
				if (getErrors() - initialErrors > 0)
					code = Codes.statusErrors;
			}
		}
	}

	public boolean isOK() {
		return code.equals(ResultCodes.Codes.statusOK) || code.equals(ResultCodes.Codes.statusWarnings);
	}

	public String getName() {
		return executionState.getName();
	}

	public String getType() {
		return executionState.getType().substring(0, executionState.getType().length() - 1);
	}

	public String getStatus() {
		return ResultCodes.getString(code);
	}

	public int getWarnings() {
		return executionState.getWarnings();
	}

	public int getErrors() {
		return executionState.getErrors();
	}

	public String getLog() {
		try {
			return StateManager.getInstance().getMessagesText(executionState, null, null, 0, 0);
		} catch (ComponentRuntimeException e) {
			// error in persistence. Ignore
			return "Error " + e.getMessage();
		}
	}

	public String getLog(String logLevel) {
		try {
			return StateManager.getInstance().getMessagesText(executionState, logLevel, null, 0, 0);
		} catch (ComponentRuntimeException e) {
			// error in persistence. Ignore
			return "Error " + e.getMessage();
		}
	}

	public Instant getStartDate() {
		return executionState.getStartDate();
	}

	public Instant getStopDate() {
		return executionState.getStopDate();
	}

	public String getData() {
		return executionState.getData();
	}

	public IExecutionDetail getOwnDetails() {
		return executionState.getDetails()
				.get(new Locator().add(executionState.getProject()).add(executionState.getType()).add(executionState.getName()).toString());
	}

	public IExecutionDetail getDetail(String locator) {
		return executionState.getDetails().get(locator);
	}

}
