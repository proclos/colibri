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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import com.proclos.etl.core.context.IContext;

import java.util.List;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Manager extends Locatable implements IManager {

	private Properties parameter = new Properties();
	private Map<String, IComponent> lookup = Collections.synchronizedMap(new LinkedHashMap<String, IComponent>());
	private LookupModes mode = LookupModes.Name;

	public void setParameter(Properties properties) {
		if (properties != null)
			parameter.putAll(properties);
	}

	public Properties getParameter() {
		return parameter;
	}

	public void setLocator(Locator locator, IContext locatable) {
		super.setLocator(locator, locatable);
		if (locatable != null)
			setParameter(locatable.getParameter());
	}

	public void setLookupMode(LookupModes mode) {
		this.mode = mode;
	}

	/**
	 * gets the LookupMode of this Manager.
	 * 
	 * @return the LookupMode
	 */
	protected LookupModes getLookupMode() {
		return mode;
	}

	protected void checkDirty(IComponent old, IComponent component) {
		// only set component dirty when in locator mode (which is true for the central repository)
		if ((old != null) && mode.equals(LookupModes.Locator)) {
			old.setDirty();
			fireConfigChanged(old.getLocator(), old.getConfigurator().getXML(), component.getConfigurator().getXML());
		}
	}

	public IComponent add(IComponent component) throws ComponentRuntimeException {
		synchronized (lookup) {
			if (component != null) {
				String name = null;
				switch (mode) {
				case Name:
					name = component.getName();
					break;
				case Locator:
					name = component.getLocator().toString();
					break;
				default:
					name = component.getName();
				}
				IComponent old = lookup.get(name);
				checkDirty(old, component);
				lookup.put(name, component);
				return old;
			}
		}
		return null;
	}

	public IComponent add(String name, IComponent component) throws ComponentRuntimeException {
		synchronized (lookup) {
			if (component != null) {
				IComponent old = lookup.get(name);
				checkDirty(old, component);
				lookup.put(name, component);
				return old;
			}
		}
		return null;
	}

	/**
	 * Bulk-adds a list of components to this manager.
	 * 
	 * @param components the list of components to add.
	 */
	public void addAll(List<IComponent> components) throws ComponentRuntimeException {
		for (IComponent component : components) {
			add(component);
		}
	}

	public IComponent get(String name) {
		IComponent component = null;
		synchronized (lookup) {
			if (name != null) {
				component = lookup.get(name);
			}
		}
		return component;
	}

	public IComponent[] getAll() {
		synchronized (lookup) {
			return lookup.values().toArray(new IComponent[lookup.values().size()]);
		}
	}

	public IComponent getFirst() {
		try {
			synchronized (lookup) {
				return lookup.values().iterator().next();
			}
		} catch (Exception e) {
			return null;
		}
	}

	public void clear() {
		synchronized (lookup) {
			lookup.clear();
		}
	}

	public IComponent remove(String name) {
		synchronized (lookup) {
			IComponent component = lookup.remove(name);
			if (component != null) {
				component.setDirty();
				fireConfigChanged(component.getLocator(), component.getConfigurator().getXML(), null);
			}
			return component;
		}
	}

	public boolean isEmpty() {
		synchronized (lookup) {
			return lookup.keySet().isEmpty();
		}
	}
}
