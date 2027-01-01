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

package com.proclos.etl.core.aliases;

import java.util.ArrayList;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.context.IContext;

public class AliasMapFactory {

	private static final AliasMapFactory instance = new AliasMapFactory();
	private static final Logger log = LogManager.getLogger(AliasMapFactory.class);

	public AliasMapFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return the alias map factory
	 */
	public static final AliasMapFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new object implementing the {@link IAliasMap} interface.
	 * 
	 * @param className the name of the implementing class.
	 * @param parent    the parent of this alias map. Usually an {@link AliasMapManager} or a {@link com.proclos.etl.core.source.ISource Source}
	 * @param context   the {@link com.proclos.etl.core.context.IContext context} to create this alias map in.
	 * @param config    the xml config for this alias map
	 * @return the new alias map.
	 * @throws CreationException
	 */
	public IAliasMap newAliasMap(String className, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> mapClass = Class.forName(className);
			ConfigValidator.getInstance().validate(mapClass, config);
			IAliasMap m = (IAliasMap) mapClass.getDeclaredConstructor().newInstance();
			if (context == null) // use default context
				context = ConfigManager.getInstance().getContext(parent.getLocator().getRootName(), IContext.defaultName);
			m.getConfigurator().addParameter(parent.getParameter());
			m.getConfigurator().setLocator(parent.getLocator(), context);
			m.getConfigurator().setXML(config, new ArrayList<String>());
			m.initialize();
			return m;
		} catch (Exception e) {
			log.debug("Failed to create AliasMap.");
			throw new CreationException(e);
		}
	}

}
