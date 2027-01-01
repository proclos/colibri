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

package com.proclos.etl.core.component;

import java.util.Properties;

import com.proclos.etl.core.context.IContext;

/**
 * Interface for the basic common localization functionality of {@link IComponent components} and {@link IManager managers}. Each Locatable thus has a unique address in project
 * space reflecting the component-manager hierarchy. These address is called a {@link Locator} and serves as unique ID suitable for searching for and identifying Locatables.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface ILocatable {
	/**
	 * Gets the name of the Locatable, which is the last part of its Locator.
	 * 
	 * @return the name
	 */
	public String getName();

	/**
	 * Gets all parameters / properties set for this Locatable
	 * 
	 * @return a Properties object holding the parameters.
	 */
	public Properties getParameter();

	/**
	 * Gets the {@link com.proclos.etl.core.context.IContext Context} object, describing the context this Locatable was created in.
	 * 
	 * @return the Locatable representing the context.
	 */
	public IContext getContext();

	/**
	 * Gets the name of the {@link com.proclos.etl.core.context.IContext Context} this Locatable. Serves as convenience method.
	 * 
	 * @return The name of the context. When no context is set "default" is returned.
	 */
	public String getContextName();

	/**
	 * Sets the Locator and Context of this locatable.
	 * 
	 * @param locator   the locator object
	 * @param locatable the context object
	 */
	public void setLocator(Locator locator, IContext locatable);

	/**
	 * Gets the Locator of the Locatable describing its absolute address in the component project space. e.g "myProject.jobs.myJob" for a job with name "myJob" in the project
	 * "myProject"
	 * 
	 * @return the Locator
	 */
	public Locator getLocator();
}
