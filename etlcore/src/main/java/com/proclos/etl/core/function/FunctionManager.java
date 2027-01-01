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

package com.proclos.etl.core.function;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Manager Class for {@link IFunction Functions}
 * 
 * @author Christian Schwarzinger
 *
 */
public class FunctionManager extends Manager {

	/**
	 * adds a {@link IFunction Function}
	 * 
	 * @param function the function
	 * @return the function replaced by this function if any.
	 */
	public IFunction add(IComponent function) throws ComponentRuntimeException {
		if (function instanceof IFunction) {
			return (IFunction) super.add(function);
		}
		throw new ComponentRuntimeException("Failed to add non-Function object");
	}

	/**
	 * removes a function from this manager
	 */
	public IFunction remove(String name) {
		return (IFunction) super.remove(name);
	}

	/**
	 * removes all functions from this manager
	 */
	public void removeAll() {
		clear();
	}

	/**
	 * gets a function by name
	 * 
	 * @param name the name of the function as registered
	 * @return the function
	 */
	public IFunction get(String name) {
		return (IFunction) super.get(name);
	}

	/**
	 * gets all functions registered in this manager.
	 */
	public IFunction[] getAll() {
		IComponent[] components = super.getAll();
		IFunction[] transformations = new IFunction[components.length];
		for (int i = 0; i < components.length; i++) {
			transformations[i] = (IFunction) components[i];
		}
		return transformations;
	}

	/**
	 * Adds a Function by receiving its configuration as xml, delegating the creating process to
	 * {@link ComponentFactory#createFunction(String, com.proclos.etl.core.component.ILocatable, com.proclos.etl.core.context.IContext, Element)}
	 */
	public IFunction add(Element config) throws CreationException, ComponentRuntimeException {
		IFunction transformationObject = ComponentFactory.getInstance().createFunction(config.getAttributeValue("type"), this, getContext(), config);
		add(transformationObject);
		return transformationObject;
	}

	public String getName() {
		return ITypes.Functions;
	}

	public FunctionManager cloneManager() throws ComponentRuntimeException {
		FunctionManager manager = new FunctionManager();
		manager.setLocator(this.getLocator(), this.getContext());
		manager.setLookupMode(this.getLookupMode());
		try {
			for (IFunction f : this.getAll()) {
				manager.add(f.getConfigurator().getXML());
			}
		} catch (CreationException e) {
			throw new ComponentRuntimeException("Error cloning functions of manager " + this.getLocator().toString() + ": " + e, e);
		}
		return manager;
	}
}
