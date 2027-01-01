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

package com.proclos.etl.core.connection;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import com.proclos.etl.core.util.Errors;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;

/**
 * Manager Class for Connection Management
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConnectionManager extends Manager {

	private static final Logger log = LogManager.getLogger(ConnectionManager.class);

	/**
	 * adds a connection
	 */
	public IConnection add(IComponent connection) throws ComponentRuntimeException {
		if (connection instanceof IConnection) {
			return (IConnection) super.add(connection);
		}
		throw new ComponentRuntimeException("Failed to add non-Connection object.");
	}

	/**
	 * gets a connection by its name
	 */
	public IConnection get(String name) {
		return (IConnection) super.get(name);
	}

	/**
	 * gets all connections of this manager
	 */
	public IConnection[] getAll() {
		IComponent[] components = super.getAll();
		IConnection[] connections = new IConnection[components.length];
		for (int i = 0; i < components.length; i++) {
			connections[i] = (IConnection) components[i];
		}
		return connections;
	}

	/**
	 * removes a connection from this manager
	 */
	public IConnection remove(String name) {
		return (IConnection) super.remove(name);
	}

	/**
	 * closes all open connections.
	 *
	 */
	public void disconnect() {
		// disconnect from internal connection
		// Persistence.getInstance().disconnect();
		// disconnect from sitemap connections
		// each on its own: before, one connection that failed to close left the ones after it open
		for (IConnection connection : getAll()) {
			try {
				connection.close();
			} catch (Exception e) {
				log.warn("Connection " + connection.getName() + " not closed: " + Errors.describe(e), e);
			}
		}
		clear();
	}

	/**
	 * delegates the creation of a connection from an XML config to the {@link com.proclos.etl.core.component.ComponentFactory ComponentFactory}
	 */
	public IConnection add(Element config) throws CreationException, ComponentRuntimeException {
		IConnection connection = ComponentFactory.getInstance().createConnection(config.getAttributeValue("type"), this, getContext(), config);
		add(connection);
		return connection;
	}

	public String getName() {
		return ITypes.Connections;
	}
}
