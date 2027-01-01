/*
 * Copyright (C) 2008-2016 Jedox AG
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

import com.proclos.etl.core.util.Errors;

import java.util.LinkedList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.IManager.LookupModes;
import com.proclos.etl.core.config.job.JobConfigurator;
import com.proclos.etl.core.scriptapi.MixedManager;

public class ScriptJobConfigurator extends JobConfigurator {

	private LinkedList<String> scripts = new LinkedList<String>();

	private void setScripts() throws ConfigurationException {
		List<Element> scriptList = getChildren(getXML(), "jobscript");
		if (scriptList.size() == 0)
			throw new ConfigurationException("A script should be included in job " + getName() + ".");

		for (Element e : scriptList) {
			String script = e.getTextTrim();
			if (script.trim().isEmpty())
				throw new ConfigurationException("The script in job " + getName() + " is empty.");
			scripts.add(e.getTextTrim());
		}
	}

	public List<String> getScripts() {
		return scripts;
	}

	public IManager getDeclaredDependencies() throws ConfigurationException {
		IManager manager = new MixedManager();
		Element uses = getXML().getChild("uses");
		if (uses != null) {
			List<Element> depList = uses.getChildren();
			manager.setLookupMode(LookupModes.Locator);
			for (Element element : depList) {
				try {
					manager.add(getContext().getComponent(
							new Locator().add(getLocator().getRootName()).add(element.getName() + "s").add(element.getAttributeValue("nameref"))));
				} catch (Exception e) {
					throw new ConfigurationException(element.getName() + " " + element.getAttributeValue("nameref") + " is not a valid dependency: " + Errors.describe(e), e);
				}
			}
		}
		return manager;
	}

	@Override
	public void configure() throws ConfigurationException {
		super.configure();
		if (getOwnVariables().size() > 0)
			throw new ConfigurationException(
					"The definition of static variables in script job " + getName() + " is no longer supported. Use method setProperty() in script instead.");
		setScripts();
	}

}
