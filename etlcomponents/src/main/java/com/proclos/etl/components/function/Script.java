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

package com.proclos.etl.components.function;

import com.proclos.etl.core.util.Errors;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.function.FunctionException;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.scriptapi.ScriptExecutor;
import com.proclos.etl.core.util.TypeConversionUtil;

public abstract class Script extends Function {

	private ScriptExecutor executor;

	protected abstract String getScriptingName();

	protected abstract String getMessageText(ComponentRuntimeException e);

	protected Object transform(Row values) throws FunctionException {
		try {
			int count = 1;
			for (IColumn column : values.getColumns()) {
				Object columnconvert = convert(column);
				executor.getBindings().put(column.getName(), columnconvert);
				// Generic aliases for inputs in Script: _input1, _input2,...
				executor.getBindings().put("_input" + Integer.toString(count), columnconvert);
				count = count + 1;
			}

			Object result = executor.execute();
			// if (result == null)
			// result = executor.getBindings().get(getName());

			IColumn convertColumn = getOutputColumn();
			convertColumn.setValue(result);
			return TypeConversionUtil.convert(convertColumn);
		} catch (ComponentRuntimeException e) {
			throw new FunctionException("Unable to execute " + getScriptingName() + " function: " + getMessageText(e));
		}
	}

	protected String getScript() throws ConfigurationException {
		return getParameter("script", "");
	}

	protected void validateParameters() throws ConfigurationException {
		try {
			// make API available
			executor = new ScriptExecutor(this, getScript(), getScriptingName());
		} catch (Exception e) {
			throw new ConfigurationException(Errors.describe(e), e);
		}
		IManager manager = APIExtender.getInstance().getGuessedDependencies(this, getScript());
		addManager(manager);
		String sources = getParameter("sources", null);
		if (sources != null) {
			for (String sourceName : sources.split(",")) {
				try {
					manager.add(getContext().getComponent(new Locator().add(getLocator().getRootName()).add(ITypes.Sources).add(sourceName.trim())));
				} catch (Exception e) {
					throw new ConfigurationException("Source " + sourceName.trim() + " is not a valid dependency: " + Errors.describe(e), e);
				}
			}
		}
	}

	public void close() {
		super.close();
		if (executor != null) {
			executor.close();
			executor = null;
		}
	}

}
