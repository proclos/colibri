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

import java.util.Properties;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;

public class ExternalJobConfigurator extends DefaultJobConfigurator {

	protected void setLocators() throws ConfigurationException {
		Locator locator = new Locator();
		locator.add(getXML().getChildTextTrim("project"));
		Element executableRef = getXML().getChild(ITypes.Executions).getChild(ITypes.getComponentName(ITypes.Executions));
		locator.add(executableRef.getAttributeValue("type") + "s");
		locator.add(executableRef.getAttributeValue("nameref"));
		this.addLocator(locator, null);
	}

	public Properties getOwnVariables() throws ConfigurationException {
		Properties variables = new Properties();
		return variables;
	}

	public Properties getExternalVariables() throws ConfigurationException {
		return super.getOwnVariables();
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}

}
