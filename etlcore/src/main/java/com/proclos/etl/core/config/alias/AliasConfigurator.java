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

package com.proclos.etl.core.config.alias;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.aliases.AliasMapElement;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.BasicConfigurator;

/**
 * Configurator class for AliasMaps
 * 
 * @author Christian Schwarzinger
 *
 */
public class AliasConfigurator extends BasicConfigurator {

	/**
	 * gets the Elements of an AliasMap from XML
	 * 
	 * @return the Alias-Elements
	 * @throws ConfigurationException
	 */
	public List<AliasMapElement> getElements() throws ConfigurationException {
		ArrayList<AliasMapElement> result = new ArrayList<AliasMapElement>();
		List<Element> a = getXML().getChildren("alias");
		for (int i = 0; i < a.size(); i++) {
			Element alias = a.get(i);
			AliasMapElement element = new AliasMapElement();
			element.setName(alias.getAttributeValue("name"));
			element.setColumn(alias.getTextTrim());
			element.setDefaultValue(alias.getAttributeValue("default"));
			element.setOrigin(alias.getAttributeValue("origin"));
			result.add(element);
		}
		return result;
	}

}
