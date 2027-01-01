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

import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.execution.IExecutionDetail;

public class TransientExecutionDetail implements IExecutionDetail {

	private Long id;
	private Long resultId;
	private String locator;
	private String type;
	private ITypes.MainManagers scope;
	private Long runtime = 0l;
	private Long processedInputRows = 0l;
	private Long processedOutputRows = 0l;
	private Integer inputCalls = 0;
	private Integer outputCalls = 0;

	@Override
	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public void setResultId(Long resultId) {
		this.resultId = resultId;
	}

	public Long getResultId() {
		return resultId;
	}

	public void setLocator(String locator) {
		this.locator = locator;
	}

	public String getLocator() {
		return locator;
	}

	public void setRuntime(Long runtime) {
		this.runtime = runtime;
	}

	public Long getRuntime() {
		return runtime;
	}

	public void setProcessedInputRows(Long processedInputRows) {
		this.processedInputRows = processedInputRows;
	}

	public Long getProcessedInputRows() {
		return processedInputRows;
	}

	public void setProcessedOutputRows(Long processedOutputRows) {
		this.processedOutputRows = processedOutputRows;
	}

	public Long getProcessedOutputRows() {
		return processedOutputRows;
	}

	public void setType(String type) {
		this.type = type;
	}

	public String getType() {
		return type;
	}

	public void setScope(ITypes.MainManagers scope) {
		this.scope = scope;
	}

	public ITypes.MainManagers getScope() {
		return scope;
	}

	public void setInputCalls(Integer inputCalls) {
		this.inputCalls = inputCalls;
	}

	public Integer getInputCalls() {
		return inputCalls;
	}

	public void setOutputCalls(Integer outputCalls) {
		this.outputCalls = outputCalls;
	}

	public Integer getOutputCalls() {
		return outputCalls;
	}

}
