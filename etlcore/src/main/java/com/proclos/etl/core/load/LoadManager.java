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

package com.proclos.etl.core.load;

import java.util.ArrayList;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Manager Class for {@link ILoad Loads}
 * 
 * @author Christian Schwarzinger
 *
 */
public class LoadManager extends Manager {

	private ArrayList<ILoad> loads = new ArrayList<ILoad>();

	/**
	 * Adds a load to this manager
	 * 
	 * @param load the load to add
	 */
	public ILoad add(IComponent load) throws ComponentRuntimeException {
		if (load instanceof ILoad) {
			ILoad old = (ILoad) super.add(load);
			loads.remove(old);
			loads.add((ILoad) load);
			return old;
		}
		throw new ComponentRuntimeException("Failed to add non Load object");
	}

	/**
	 * gets a load by name
	 */
	public ILoad get(String name) {
		return (ILoad) super.get(name);
	}

	/**
	 * removes a load from this manager
	 */
	public ILoad remove(String name) {
		ILoad load = (ILoad) super.remove(name);
		if (load != null) {
			loads.remove(load);
		}
		return load;
	}

	/**
	 * gets all loads from this manager
	 */
	public ILoad[] getAll() {
		return loads.toArray(new ILoad[loads.size()]);
	}

	/**
	 * Adds a Load by receiving its configuration as xml, delegating the creating process to
	 * {@link ComponentFactory#createLoad(String, com.proclos.etl.core.component.ILocatable, com.proclos.etl.core.context.IContext, Element)}
	 */
	public ILoad add(Element config) throws CreationException, ComponentRuntimeException {
		String type = config.getAttributeValue("type", getParameter().getProperty("type"));
		ILoad exporterObject = ComponentFactory.getInstance().createLoad(type, this, getContext(), config);
		add(exporterObject);
		return exporterObject;
	}

	public String getName() {
		return ITypes.Loads;
	}

	public void clear() {
		super.clear();
		loads.clear();
	}
}
