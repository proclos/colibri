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

package com.proclos.etl.core.context;

import java.util.ArrayList;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.util.NamingUtil;

/**
 * Factory class for the creation of {@link IContext Contexts}
 * 
 * @author Christian Schwarzinger
 *
 */

public class ContextFactory {

	private static final ContextFactory instance = new ContextFactory();
	private static final Logger log = LogManager.getLogger(ContextFactory.class);

	public ContextFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return the ContextFactory instance
	 */
	public static final ContextFactory getInstance() {
		return instance;
	}

	private void addExecutionParameters(IConfigurator c) {
		Settings settings = Settings.getInstance();
		c.getParameter().setProperty(NamingUtil.internal("syncMode"), settings.getSyncMode());
		c.getParameter().setProperty(NamingUtil.internal("forceEval"), String.valueOf(settings.getForceEval()));
		c.getParameter().setProperty(NamingUtil.internal("cacheReuse"), settings.getCacheReuse());
	}

	/**
	 * creates a new context from its xml-definition
	 * 
	 * @param className the class name of the context to create
	 * @param parent    the parent manager to hold the context
	 * @param config    the xml config
	 * @return the newly created context
	 * @throws CreationException
	 */
	public IContext newContext(String className, ILocatable parent, Element config) throws CreationException {
		try {
			Class<?> contextClass = Class.forName(className);
			IContext c = (IContext) contextClass.getDeclaredConstructor().newInstance();
			addExecutionParameters(c.getConfigurator());
			c.getConfigurator().addParameter(parent.getParameter());
			c.getConfigurator().setLocator(parent.getLocator(), null);
			c.getConfigurator().setXML(config, new ArrayList<String>());
			c.initialize();
			if (config == null)
				c.setName(IContext.defaultName);
			log.debug("Created Context " + c.getName());
			return c;
		} catch (Exception e) {
			throw new CreationException(e);
		}
	}

	/**
	 * creates a context as a child context of an existing context inheriting the parent's variables
	 * 
	 * @param className the class name of the context to create
	 * @param parent    the parent context to inherit from
	 * @param name      the name of the new context
	 * @return the newly created context.
	 * @throws CreationException
	 */
	public IContext newContext(String className, ILocatable parent, String name) throws CreationException {
		try {
			Class<?> contextClass = Class.forName(className);
			IContext c = (IContext) contextClass.getDeclaredConstructor().newInstance();
			// add runtime settable execution parameters.
			addExecutionParameters(c.getConfigurator());
			c.getConfigurator().addParameter(parent.getParameter());
			c.getConfigurator().setLocator(parent.getLocator().clone().reduce(), null);
			c.initialize();
			c.setName(name);
			log.debug("Created Context " + c.getName());
			return c;
		} catch (Exception e) {
			throw new CreationException(e);
		}
	}

}
