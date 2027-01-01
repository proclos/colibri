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

package com.proclos.etl.components.scriptapi;

import java.util.HashSet;
import java.util.Set;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.scriptapi.BaseAPI;
import com.proclos.etl.core.scriptapi.Scanable;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Enhancements of common Scripting API for usage in scripting functions.
 * 
 * @author Christian Schwarzinger
 *
 */
public class FunctionAPI extends BaseAPI {

	private IFunction function;
	private Set<String> usedSources = new HashSet<String>();

	public boolean isUsable(IComponent component) {
		if (component instanceof IFunction && super.isUsable(component)) {
			function = (IFunction) component;
			return true;
		}
		return false;
	}

	/**
	 * gets the number of times a function has been calculated in the source. a calculation of the function is not necessary for identical input values
	 * 
	 * @return the number of calculations
	 */
	public int getCalculationCount() {
		return function.getCalculationCount();
	}

	public int getRowCount() {
		return function.getRowCount();
	}

	protected IProcessor setupProcessor(String name, String format, int size) throws ComponentRuntimeException {
		IManager manager = function.getManager(ITypes.Any);
		if (manager != null && manager.get(name) == null) {
			log.debug("Function " + function.getName() + " implicitly depends on source " + name + " via script, but does not explicitly declare it.");
		}
		usedSources.add(name);
		IProcessor processor = super.setupProcessor(name, format, size);
		function.getUsedProcessorList().add(processor);
		return processor;
	}

	public Object getConnection(@Scanable(type = ITypes.Managers.connections) String name) throws ComponentRuntimeException {
		try {
			return ((IConnection) function.getContext().getComponent(getContextLocator(ITypes.Connections, name))).open();
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public void close() {
		if (function != null) {
			IManager manager = function.getManager(ITypes.Any);
			if (manager != null) {
				for (IComponent c : manager.getAll()) {
					if (!usedSources.contains(c.getName())) {
						log.debug("Function " + function.getName() + " declares unused dependency on source " + c.getName() + ".");
					}
				}
			}
			usedSources.clear();
			super.close();
			function = null;
		}
	}

}
