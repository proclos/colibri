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

import com.proclos.etl.core.config.IChangeListener;

/**
 * Interface, which supports a notification mechanism, where all registered listener objects get notified on a change in configuration and may react properly. Listeners have to
 * implement the {@link com.proclos.etl.core.config.IChangeListener} interface.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IEventSender {

	/**
	 * Adds a listener to be notified on config change
	 * 
	 * @param listener any object implementing the IConfigurationChangeListener interface
	 */
	public void addChangeListener(IChangeListener listener);

	/**
	 * Adds multiple IConfigurationChangeListeners
	 * 
	 * @param listeners an array of IConfigurationChangeListener
	 */
	public void addChangeListeners(IChangeListener[] listeners);

	/**
	 * Removes a ConfigurationChangeListener
	 * 
	 * @param l the listener to remove
	 */
	public void removeChangeListener(IChangeListener l);

	/**
	 * Gets all ConfigurationChangeListeners
	 * 
	 * @return an array of registered Listeners
	 */
	public IChangeListener[] getChangeListeners();

}
