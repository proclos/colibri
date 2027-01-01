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

package com.proclos.etl.components.config.job;

import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.job.JobConfigurator;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class DefaultJobConfigurator extends JobConfigurator {

	private LinkedList<Locator> locators = new LinkedList<Locator>();
	private static final Logger log = LogManager.getLogger(DefaultJobConfigurator.class);

	protected void isRunnable() throws ConfigurationException {
		List<?> executionList = getChildren(getXML(), "execution");
		if (executionList.size() == 0) {
			throw new ConfigurationException("At least one job or load should be included in job " + getName() + ".");
		}
	}

	protected void addLocator(Locator loc, Element executableRef) {
		locators.add(loc);
	}

	protected void setLocators() throws ConfigurationException {
		Element executions = getXML().getChild(ITypes.Executions);
		if (executions != null) {
			List<Element> executableRefList = executions.getChildren();
			HashSet<String> executableRefNames = new HashSet<String>();
			for (int j = 0; j < executableRefList.size(); j++) {
				Element executableRef = executableRefList.get(j);
				String executableRefType = executableRef.getAttributeValue("type");
				String executableRefName = executableRef.getAttributeValue("nameref");
				String combinedName = executableRefType + "." + executableRefName;
				if (executableRefName.equals(this.getName()) && executableRefType.equalsIgnoreCase(ITypes.Components.job.toString())) {
					throw new ConfigurationException("Job " + executableRefName + " can not be included in Job " + this.getName() + ".");
				} else {
					executableRefNames.add(combinedName);
				}
				if ((executableRefName != null)) {
					try {
						ITypes.Managers manager = ITypes.Managers.valueOf(executableRefType + "s");
						Locator loc = getLocator().getRootLocator().add(manager.toString()).add(executableRefName);
						addLocator(loc, executableRef);
					} catch (Exception e) {
						String message = executableRefType + " " + executableRefName + " referenced in Job " + getName() + " depends on a faulty component.";
						log.debug(message);
						throw new ConfigurationException(e);
					}
				}
			}
			executableRefNames.clear();
		}
	}

	public LinkedList<Locator> getLocators() {
		return locators;
	}

	@Override
	public void configure() throws ConfigurationException {
		super.configure();
		isRunnable();
		setLocators();
	}

}
