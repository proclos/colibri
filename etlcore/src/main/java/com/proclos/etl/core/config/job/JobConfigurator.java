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

package com.proclos.etl.core.config.job;

import java.util.List;

import org.apache.logging.log4j.Level;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.config.BasicConfigurator;

/**
 * 
 * @author Andreas Fröhlich
 *
 */
public class JobConfigurator extends BasicConfigurator {

	public String getName() {
		return (super.getName() == null) ? "default" : super.getName();
	}

	public Level getLogLevel() {
		if (getXML().getChildTextNormalize("logLevel") != null) {
			return Level.toLevel(getXML().getChildTextNormalize("logLevel"));
		}
		return null;
	}

	@Override
	public void configure() throws ConfigurationException {
		super.configure();
		if (getName() == null)
			setName("default");
	}

	public Element convertXml(Element xml) {
		List<Element> variables = xml.getChildren(ITypes.getComponentName(ITypes.Variables));
		List<Element> executions = xml.getChildren(ITypes.getComponentName(ITypes.Executions));
		if (!variables.isEmpty()) {
			Element groupElement = new Element(ITypes.Variables);
			xml.addContent(groupElement);
			for (Element var : variables) {
				groupElement.addContent(var.clone());
			}
			xml.removeChildren(ITypes.getComponentName(ITypes.Variables));
		}
		if (!executions.isEmpty()) {
			Element groupElement = new Element(ITypes.Executions);
			xml.addContent(groupElement);
			for (Element ex : executions) {
				groupElement.addContent(ex.clone());
			}
			xml.removeChildren(ITypes.getComponentName(ITypes.Executions));
		}
		return xml;
	}

}
