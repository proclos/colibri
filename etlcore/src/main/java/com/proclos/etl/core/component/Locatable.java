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

import com.proclos.etl.core.context.IContext;

/**
 * Abstract base class for all {@link IComponent components} and {@link IManager managers}, which implements the ILocatable interface and allows for unique identification of
 * objects.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Locatable extends EventSender implements ILocatable {
	private String name = "default";
	private Locator locator = new Locator();
	private IContext context = null;

	public IContext getContext() {
		return context;
	}

	public String getName() {
		return name;
	}

	/**
	 * sets the name of this {@link ILocatable locatable}
	 * 
	 * @param name the name
	 */
	public void setName(String name) {
		this.name = name;
	}

	public void setLocator(Locator locator, IContext context) {
		this.locator = locator;
		this.context = context;
		locator.setContext(getContextName());
	}

	public Locator getLocator() {
		return locator;
	}

	public String getContextName() {
		if (getContext() == null)
			return IContext.defaultName;
		return getContext().getName();
	}

	protected String getExecutionUserName() {
		if (getContext() != null && getContext().getState() != null) {
			return getContext().getState().getUserName();
		}
		return null;
	}
}
