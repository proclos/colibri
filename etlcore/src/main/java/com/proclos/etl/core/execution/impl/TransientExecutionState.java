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

import java.time.Instant;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ResultCodes.Codes;

public class TransientExecutionState extends ExecutionState {

	private Long id;
	private int errors = 0;
	private int warnings = 0;
	private Instant startDate;
	private Instant stopDate;
	private Codes status = Codes.statusQueued;
	private String project;
	private String type;
	private String name;
	private String firstErrorMessage;
	private ExecutionTypes executionType;
	private Long parentId;

	public TransientExecutionState(Locator locator) {
		setProject(locator.getRootName());
		setType(locator.getManager());
		setName(locator.getName());
		setStartDate(Instant.now());
	}

	/**
	 * gets the number of errors, which occurred while executing.
	 * 
	 * @return the number of errors.
	 */
	public int getErrors() {
		return errors;
	}

	/**
	 * adds a number of errors to the error count.
	 * 
	 * @param errors the number of errors to add.
	 */
	public synchronized void addErrors(int errors) {
		this.errors += errors;
	}

	/**
	 * gets the number of warnings, which occurred while executing
	 * 
	 * @return the number of warnings
	 */
	public int getWarnings() {
		return warnings;
	}

	/**
	 * adds a number of warnings to the warning count
	 * 
	 * @param warnings the number of warnings to add
	 */
	public synchronized void addWarnings(int warnings) {
		this.warnings += warnings;
	}

	/**
	 * gets the start date.
	 * 
	 * @return the start date
	 */
	public Instant getStartDate() {
		return startDate;
	}

	public void setStartDate(Instant startDate) {
		this.startDate = startDate;
	}

	public void setStopDate(Instant stopDate) {
		this.stopDate = stopDate;
	}

	public Instant getStopDate() {
		return stopDate;
	}

	/**
	 * gets the status code
	 * 
	 * @return the status code
	 */
	public Codes getStatus() {
		return status;
	}

	/**
	 * sets the status code
	 * 
	 * @param status the status code
	 */
	public void setStatus(Codes status) {
		this.status = status;
	}

	/**
	 * gets the unique id of this state
	 * 
	 * @return the unique id
	 */
	public Long getId() {
		return id;
	}

	/**
	 * sets the unique id of this state
	 * 
	 * @param id the unique id
	 */
	public void setId(Long id) {
		this.id = id;
	}

	/**
	 * gets the name of the project
	 * 
	 * @return the project name
	 */
	public String getProject() {
		return project;
	}

	/**
	 * sets the name of the project
	 * 
	 * @param project the project name
	 */
	public void setProject(String project) {
		this.project = project;
	}

	/**
	 * gets the type of the executable of this state
	 * 
	 * @return the executable type (e.g. "job")
	 */
	public String getType() {
		return type;
	}

	/**
	 * sets the type of the executable of this state
	 * 
	 * @param type the executable type
	 */
	public void setType(String type) {
		this.type = type;
	}

	/**
	 * gets the name of the executable
	 * 
	 * @return the name of the executable
	 */
	public String getName() {
		return name;
	}

	/**
	 * sets the name of the executable
	 * 
	 * @param name the name of the executable
	 */
	public void setName(String name) {
		this.name = name;
	}

	/**
	 * return the first error message of the log (if any is present)
	 * 
	 * @return the first error message
	 */
	public String getFirstErrorMessage() {
		return firstErrorMessage;
	}

	/**
	 * sets the first error message
	 * 
	 * @param error the message
	 */
	public void setFirstErrorMessage(String error) {
		this.firstErrorMessage = error;
	}

	public void setExecutionType(ExecutionTypes executionType) {
		this.executionType = executionType;
	}

	public ExecutionTypes getExecutionType() {
		return executionType;
	}

	@Override
	public Long getParentId() {
		return parentId;
	}

	@Override
	public void setParentId(Long parentId) {
		this.parentId = parentId;
	}

	@Override
	public boolean isTransientState() {
		return true;
	}

	@Override
	public void setTransientState(boolean transientState) {
		// ignore
	}

}
