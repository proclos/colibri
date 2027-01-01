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

package com.proclos.etl.core.function;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.context.IContext;

/**
 * Factory class for the creation of {@link IFunction Functions}
 * 
 * @author Christian Schwarzinger
 *
 */
public class FunctionFactory {

	private static FunctionFactory instance = new FunctionFactory();
	private static final Logger log = LogManager.getLogger(FunctionFactory.class);

	public FunctionFactory() {
	}

	/**
	 * gets the singleton factory instance
	 * 
	 * @return the FunctionFactory
	 */
	public static FunctionFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new {@link IFunction Function} from a config
	 * 
	 * @param descriptorthe descriptor holding static component information from a component.xml
	 * @param parent        the parent object of this connection, usually a {@link FunctionManager}
	 * @param context       the context to use for function creation
	 * @param config        the XML configuration of the function
	 * @return a newly created function
	 * @throws CreationException, if anything goes wrong in this process
	 */
	public IFunction newFunction(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> transformClass = ComponentFactory.loadClass(descriptor.getClassName());
			IFunction t = (IFunction) transformClass.getDeclaredConstructor().newInstance();
			t.getConfigurator().addParameter(descriptor.getParameters());
			t.getConfigurator().addParameter(parent.getParameter());
			t.getConfigurator().setLocator(parent.getLocator(), context);
			t.getConfigurator().setDescriptor(descriptor);
			ConfigResolver resolver = new ConfigResolver();
			config = resolver.resolve(config, context);
			if (context != null && context.isValidating()) {
				ConfigValidator.getInstance().validate(transformClass, config);
			}
			t.getConfigurator().setXML(config, resolver.getVariables());
			t.initialize();
			return t;
		} catch (Exception e) {
			log.debug("Failed to create function " + config.getAttributeValue("name") + ".");
			if (e instanceof ClassNotFoundException)
				throw new CreationException("Class " + descriptor.getClassName() + " not found for function of type " + descriptor.getName() + ". Please check component.xml.", e);
			throw new CreationException(e);
		}
	}
}
