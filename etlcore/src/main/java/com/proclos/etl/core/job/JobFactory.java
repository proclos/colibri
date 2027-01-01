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

package com.proclos.etl.core.job;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.ILocatable;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.config.ConfigValidator;
import com.proclos.etl.core.context.IContext;

/**
 * Factory class for the creation of {@link IJob Jobs}
 * 
 * @author Christian Schwarzinger
 *
 */
public class JobFactory {

	private static final JobFactory instance = new JobFactory();
	private static final Logger log = LogManager.getLogger(JobFactory.class);

	public JobFactory() {
	}

	/**
	 * gets the static singleton instance
	 * 
	 * @return the JobFactory instance
	 */
	public static final JobFactory getInstance() {
		return instance;
	}

	/**
	 * creates a new {@link IJob Job} from a config
	 * 
	 * @param descriptor the descriptor holding static component information from a component.xml
	 * @param parent     the parent object of this connection, usually a {@link JobManager}
	 * @param context    the context to use for job creation
	 * @param config     the XML configuration of the job
	 * @return a newly created job
	 * @throws CreationException, if anything goes wrong in this process
	 */
	public IJob newJob(ComponentDescriptor descriptor, ILocatable parent, IContext context, Element config) throws CreationException {
		try {
			Class<?> jobClass = Class.forName(descriptor.getClassName());
			IJob j = (IJob) jobClass.getDeclaredConstructor().newInstance();
			j.getConfigurator().addParameter(descriptor.getParameters());
			j.getConfigurator().addParameter(parent.getParameter());
			j.getConfigurator().setLocator(parent.getLocator(), context);
			j.getConfigurator().setDescriptor(descriptor);
			ConfigResolver resolver = new ConfigResolver();
			config = resolver.resolve(config, context);
			j.getConfigurator().setXML(config, resolver.getVariables());
			if (context != null && context.isValidating()) {
				ConfigValidator.getInstance().validate(jobClass, config);
				j.initialize();
			} else {
				try {
					j.initialize();
				} catch (Exception e) {
					j.setDirty();
				}
			}
			log.debug("Created job " + j.getName());
			return j;
		} catch (Exception e) {
			log.debug("Failed to create job " + config.getAttributeValue("name", "default") + ".");
			throw new CreationException(e);
		}
	}
}
