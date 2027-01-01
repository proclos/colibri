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

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Properties;

import org.jdom2.Document;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.XMLReader;
import com.proclos.etl.core.config.persistence.ConfigPersistor;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.project.IProject;

/**
 * The Internal Connection Manager handles all relational connections which are used internally
 */

public class InternalConnectionManager {

	private static final Logger log = LogManager.getLogger(InternalConnectionManager.class);

	private static InternalConnectionManager instance = null;
	public static final String temporaryConnection = "Temporary";
	public static final String drillthroughConnection = "Drillthrough";
	private ConnectionManager globalConnections;
	private ConfigManager configManager;

	private InternalConnectionManager() {
	}

	/**
	 * gets the singleton instance of this ConfigManager
	 * 
	 * @return the productive instance
	 */
	public synchronized static final InternalConnectionManager getInstance() throws ConfigurationException {
		if (instance == null) {
			Properties properties = new Properties();
			properties.put("colibri.pgw.host", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.host"));
			properties.put("colibri.pgw.user", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.user"));
			properties.put("colibri.pgw.password", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.password"));
			properties.put("colibri.pgw.port", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.port"));
			properties.put("colibri.pgw.drill", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.drill"));
			properties.put("colibri.pgw.store", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.store"));
			properties.put("colibri.pgw.timeout", Settings.getInstance().getExternalProperties().getProperty("colibri.pgw.timeout"));
			instance = new InternalConnectionManager();
			// read global persistence connections
			XMLReader reader = new XMLReader();
			Document document = reader.readDocument("META-INF/resources/WEB-INF/config/connections.xml");
			Element root = (Element) document.getRootElement().clone();
			instance.configManager = new ConfigManager(new ConfigPersistor());
			String projectName = root.getAttributeValue("name");
			Locator loc = Locator.parse(projectName);
			instance.configManager.add(loc, root);
			IProject project = (IProject) instance.configManager.getProject(projectName);
			for (Object key : properties.keySet()) { // only add variables present as defaults
				if (project.getContext().getVariables().containsKey(key)) {
					project.getContext().getVariables().setProperty(key.toString(), properties.getProperty(key.toString()));
				}
			}
			instance.globalConnections = new ConnectionManager();
			try {
				project.invalidate(); // force new init with changed vars
				for (IComponent c : project.getContext().getManager(ITypes.Connections).getAll()) {

					instance.globalConnections.add(c.getName(), (IConnection) c);
				}
			} catch (Exception e) {
				log.error("Internal connections not loaded: " + Errors.describe(e), e);
			}

		}
		return instance;
	}

	public IRelationalConnection getDrillthroughConnection() throws ConfigurationException {
		return getGlobalConnection(drillthroughConnection);
	}

	public IRelationalConnection getGlobalConnection(String name) throws ConfigurationException {
		if (name.isEmpty()) // fallback for compatibility with old persistent definitions.
			name = drillthroughConnection;
		IComponent connection = globalConnections.get(name);
		if (connection instanceof IRelationalConnection) {
			return (IRelationalConnection) connection;
		} else
			throw new ConfigurationException("Error in connections.xml. Connection '" + name + "' is not of type relational.");
	}

	/**
	 * Shuts this manager down and does cleanup operations.
	 */
	public void shutDown() {
		for (IConnection c : globalConnections.getAll()) {
			c.keep(false);
		}
		globalConnections.disconnect();
		configManager.invalidate();
		Executor.getInstance().shutdown();
	}

	public IRelationalConnection getGlobalConnectionInstance(IRelationalConnection connection) throws ComponentRuntimeException {
		try {
			Element conElement = connection.getConfigurator().getXML().clone();
			ConnectionManager m = new ConnectionManager();
			IRelationalConnection c = (IRelationalConnection) m.add(conElement);
			m.clear();
			return c;
		} catch (CreationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public IRelationalConnection getInternalConnectionInstance(ExecutionState state) throws ComponentRuntimeException {
		try {
			if (state == null) {
				return getGlobalConnection(temporaryConnection);
			} else {
				IRelationalConnection global = getGlobalConnection(temporaryConnection);
				Element conElement = global.getConfigurator().getXML().clone();
				ConnectionManager m = new ConnectionManager();
				IRelationalConnection c = (IRelationalConnection) m.add(conElement);
				m.clear();
				return c;
			}
		} catch (ConfigurationException | CreationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public IRelationalConnection getDrillthroughConnectionInstance() throws ComponentRuntimeException {
		try {
			IRelationalConnection global = getGlobalConnection(drillthroughConnection);
			ConnectionManager m = new ConnectionManager();
			IRelationalConnection temporary = (IRelationalConnection) m.add(global.getConfigurator().getXML());
			temporary.keep(false); // do not keep open, we want to manually close after usage
			m.clear();
			return temporary;
		} catch (ConfigurationException | CreationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

}
