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

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.util.Errors;

import java.util.Properties;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.config.auth.Authenticator;
import com.proclos.etl.core.config.auth.Authenticator.Permission;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.util.NamingUtil;

/**
 * Factory Class for instantiating connection objects
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConnectionFactory {

	private static final ConnectionFactory instance = new ConnectionFactory();

	/**
	 * gets the static instance
	 * 
	 * @return
	 */
	public static final ConnectionFactory getInstance() {
		return instance;
	}

	private void checkPermissions(Locator locator, IContext context) throws ConfigurationException {
		Properties properties = new Properties();
		if (context.getState() != null) { // we are actually executing
			String username = context.getState().getUserName();
			properties.setProperty(NamingUtil.username, username);
			if (!Authenticator.getInstance().authenticate(Permission.EXECUTE, locator, context.getState().getUserName())) {
				throw new ConfigurationException("Access denied to " + locator + ". Contact your adminstrator to recieve access.");
			}
		}
	}

	public Element resolveExternalConnection(IContext context, Element config) throws ConfigurationException {
		if (Boolean.parseBoolean(config.getAttributeValue("external"))) {
			try {
				Element external = config.getChild("external");
				Element project = external.getChild("project");
				Element connection = external.getChild("connection");
				Locator locator = new Locator().add(project.getText()).add(ITypes.Connections).add(connection.getAttributeValue("nameref"));
				checkPermissions(locator, context);
				Element element = ConfigManager.getInstance().get(locator);
				element.setAttribute("name", config.getAttributeValue("name")); // we have an element clone already and want to set local name on it
				return element;
			} catch (Exception e) {
				throw new ConfigurationException("External connection " + config.getAttributeValue("name") + " cannot be resolved: " + Errors.describe(e), e);
			}
		} else {
			return config;
		}
	}

	private Properties getExternalVariables(Element config) throws ConfigurationException {
		Properties vars = new Properties();
		if (Boolean.parseBoolean(config.getAttributeValue("external"))) {
			try {
				Element external = config.getChild("external");
				IContext context = ConfigManager.getInstance().getContext(external.getChildText("project"), IContext.defaultName);
				vars.putAll(context.getVariables());
			} catch (Exception e) {
				throw new ConfigurationException("External connection " + config.getAttributeValue("name") + " cannot be resolved: " + Errors.describe(e), e);
			}
		}
		return vars;
	}

	/**
	 * Creates a new connection
	 * 
	 * @param descriptor
	 *            the descriptor holding static component information from a component.xml
	 * @param parent
	 *            the parent object of this connection, usually a {@link ConnectionManager}
	 * @param context
	 *            the context to use for connection creation
	 * @param config
	 *            the XML configuration of the connection
	 * @return a newly created connection
	 */
	public IConnection newConnection(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> connectionClass = ComponentFactory.loadClass(descriptor.getClassName());
			ConfigResolver resolver = new ConfigResolver();
			config = resolver.resolve(config, context);
			Properties externalVars = getExternalVariables(config);
			config = resolveExternalConnection(context, config);
			IConnection c = (IConnection) connectionClass.getDeclaredConstructor().newInstance();
			String mode = config.getChildText("mode");
			c.setDriver(descriptor.getDriver(mode));
			c.setProtocol(descriptor.getJDBC(mode));
			c.getConfigurator().getVariables().putAll(externalVars);
			c.getConfigurator().addParameter(descriptor.getParameters());
			c.getConfigurator().addParameter(parent.getParameter());
			c.getConfigurator().setLocator(parent.getLocator(), context);
			c.getConfigurator().setDescriptor(descriptor);
			resolver = new ConfigResolver();
			config = resolver.resolve(config, context, externalVars);
			c.getConfigurator().setXML(config, resolver.getVariables());
			if (context != null && context.isValidating()) {
				ConfigValidator.getInstance().validate(connectionClass, config);
				c.initialize();
			} else {
				try {
					c.initialize();
				} catch (Exception e) {
					c.setDirty();
				}
			}
			return c;
		} catch (Exception e) {
			if (e instanceof ClassNotFoundException)
				throw new CreationException("Class " + descriptor.getClassName() + " not found for connection of type " + descriptor.getName() + ". Please check component.xml.", e);
			throw new CreationException(e);
		}
	}
}
