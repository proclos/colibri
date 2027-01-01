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

package com.proclos.etl.core.project;

import java.util.ArrayList;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;

public class ProjectFactory {

	private static ProjectFactory instance = new ProjectFactory();
	private static final Logger log = LogManager.getLogger(ProjectFactory.class);

	public ProjectFactory() {
	}

	/**
	 * gets the static instance
	 * 
	 * @return the ProjectFactoryInstance
	 */
	public static ProjectFactory getInstance() {
		return instance;
	}

	/**
	 * instantiates a new project.
	 * 
	 * @param descriptor the descriptor holding the static configuration from a component.xml
	 * @param parent     the parent object of the project, usually the project manager
	 * @param config     the dynamic configuration of the project given by the defining project xml
	 * @return the newly created project instance.
	 * @throws CreationException
	 */
	public IProject newProject(ComponentDescriptor descriptor, ILocatable parent, Element config) throws CreationException {
		try {
			Class<?> projectClass = Class.forName(descriptor.getClassName());
			// ConfigValidator.getInstance().validate(projectClass, config); //cschw. do not validate here, since broken xml components may cause trouble and we need project for context also
			// if some xml is invalid
			IProject p = (IProject) projectClass.getDeclaredConstructor().newInstance();
			p.getConfigurator().addParameter(descriptor.getParameters());
			p.getConfigurator().setXML(config, new ArrayList<String>());
			p.initialize();
			return p;
		} catch (Exception e) {
			log.debug("Failed to create project " + config.getAttributeValue("name") + ".");
			throw new CreationException(e);
		}
	}

}
