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

package com.proclos.etl.core.source;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.context.IContext;

/**
 * Factory Class for generic DataSource Creation from a set of properties
 * 
 * @author Christian Schwarzinger
 *
 */
public class SourceFactory {

	private static final SourceFactory instance = new SourceFactory();
	private static final Logger log = LogManager.getLogger(SourceFactory.class);

	public SourceFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return
	 */
	public static SourceFactory getInstance() {
		return instance;
	}

	/**
	 * instantiates a new source.
	 * 
	 * @param descriptor the descriptor holding the static configuration from a component.xml
	 * @param parent     the parent object of the project, usually a source manager of some kind
	 * @param config     the dynamic configuration of the source given by the defining project xml
	 * @return the newly created source instance.
	 * @throws CreationException
	 */
	public ISource newSource(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> datasourceClass = ComponentFactory.loadClass(descriptor.getClassName());
			ISource ds = (ISource) datasourceClass.getDeclaredConstructor().newInstance();
			ds.getConfigurator().addParameter(descriptor.getParameters());
			ds.getConfigurator().addParameter(parent.getParameter());
			ds.getConfigurator().setLocator(parent.getLocator(), context);
			ds.getConfigurator().setDescriptor(descriptor);
			ConfigResolver resolver = new ConfigResolver();
			config = resolver.resolve(config, context);
			ds.getConfigurator().setXML(config, resolver.getVariables());
			if (context != null && context.isValidating()) {
				ConfigValidator.getInstance().validate(datasourceClass, config);
				ds.initialize();
			} else {
				try {
					ds.initialize();
				} catch (Exception e) {
					ds.setDirty();
				}
			}
			log.debug("Created source " + ds.getName() + " in context " + context.getName());
			return ds;
		} catch (Exception e) {
			log.debug("Failed to create source " + config.getAttributeValue("name") + ".");
			if (e instanceof ClassNotFoundException)
				throw new CreationException("Class " + descriptor.getClassName() + " not found for source of type " + descriptor.getName() + ". Please check component.xml.", e);
			throw new CreationException(e);
		}
	}

}
