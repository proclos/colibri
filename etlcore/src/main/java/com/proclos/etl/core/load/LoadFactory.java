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
 * Factory class for the creation of {@link ILoad Loads}
 * 
 * @author Christian Schwarzinger
 *
 */
public class LoadFactory {

	private static final LoadFactory instance = new LoadFactory();
	private static final Logger log = LogManager.getLogger(LoadFactory.class);

	public LoadFactory() {
	}

	/**
	 * gets the singleton factory instance
	 * 
	 * @return the LoadFactory instance
	 */
	public static final LoadFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new {@link ILoad Load} from a config
	 * 
	 * @param descriptor the descriptor holding static component information from a component.xml
	 * @param parent     the parent object of this connection, usually a {@link LoadManager}
	 * @param context    the context to use for load creation
	 * @param config     the XML configuration of the load
	 * @return a newly created load
	 * @throws CreationException, if anything goes wrong in this process
	 */
	public ILoad newLoad(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> exporterClass = ComponentFactory.loadClass(descriptor.getClassName());
			ILoad e = (ILoad) exporterClass.getDeclaredConstructor().newInstance();
			e.getConfigurator().addParameter(descriptor.getParameters());
			e.getConfigurator().addParameter(parent.getParameter());
			e.getConfigurator().setLocator(parent.getLocator(), context);
			e.getConfigurator().setDescriptor(descriptor);
			ConfigResolver resolver = new ConfigResolver();
			config = resolver.resolve(config, context);
			e.getConfigurator().setXML(config, resolver.getVariables());
			if (context != null && context.isValidating()) {
				ConfigValidator.getInstance().validate(exporterClass, config);
				e.initialize();
			} else {
				try {
					e.initialize();
				} catch (Exception ex) {
					e.setDirty();
				}
			}
			log.debug("Created Load " + e.getName());
			return e;
		} catch (Exception e) {
			log.debug("Failed to create load " + config.getAttributeValue("name") + ".");
			if (e instanceof ClassNotFoundException)
				throw new CreationException("Class " + descriptor.getClassName() + " not found for load of type " + descriptor.getName() + ". Please check component.xml.", e);
			throw new CreationException(e);
		}
	}

}
