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

import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.persistence.IPersistable;

public interface IExecutionDetail extends IPersistable {

	public Long getId();

	public void setId(Long id);

	public void setResultId(Long resultId);

	public Long getResultId();

	public void setLocator(String locator);

	public String getLocator();

	public void setRuntime(Long runtime);

	public Long getRuntime();

	public void setProcessedInputRows(Long processedInputRows);

	public Long getProcessedInputRows();

	public void setProcessedOutputRows(Long processedOutputRows);

	public Long getProcessedOutputRows();

	public void setType(String type);

	public String getType();

	public void setScope(ITypes.MainManagers scope);

	public ITypes.MainManagers getScope();

	public void setInputCalls(Integer inputCalls);

	public Integer getInputCalls();

	public void setOutputCalls(Integer outputCalls);

	public Integer getOutputCalls();

}
