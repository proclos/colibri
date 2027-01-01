/*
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

package com.proclos.etl.components.config.load;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.IllegalNameException;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.config.XSDColumnConfiguration;
import com.proclos.etl.core.util.NamingUtil;

public class XMLConfigurator extends FileConfigurator {

	public String getRootName() throws ConfigurationException {
		Element e = getXML().getChild("root");
		if (e != null && !e.getTextTrim().isEmpty()) {
			String[] pathElements = e.getTextTrim().split("/");
			if (pathElements.length == 0)
				return null;
			for (int i = 0; i < pathElements.length - 1; i++) {
				String pathElement = pathElements[i];
				if (!pathElement.isEmpty()) {
					try {
						new Element(pathElement);
					} catch (IllegalNameException ine) {
						throw new ConfigurationException(e.getTextTrim() + " is illigal value for xml element name.", ine);
					}
				}
			}
			return e.getTextTrim();
		}
		return null;
	}

	public List<XSDColumnConfiguration> getColumns() throws ConfigurationException {
		List<XSDColumnConfiguration> result = new ArrayList<XSDColumnConfiguration>();
		Element e = getXML().getChild("columns");
		if (e != null) {
			List<Element> columns = getChildren(e, "column");
			boolean alwaysGenerate = Boolean.parseBoolean(getParameter("alwaysGenerate", "false"));
			boolean skipNull = Boolean.parseBoolean(getParameter("skipNull", "false"));
			for (Element c : columns) {
				XSDColumnConfiguration ccfg = new XSDColumnConfiguration();
				ccfg.setName(c.getAttributeValue("name"));
				ccfg.setType(c.getAttributeValue("type"));
				ccfg.setAttribute(c.getAttributeValue("attribute"));
				ccfg.setXpath(c.getAttributeValue("xpath"));
				Element input = c.getChild("input");
				String nameref = input.getAttributeValue("nameref");
				String constant = input.getAttributeValue("constant", "");
				// temporary workaround to enable empty input
				if (constant.equals(NamingUtil.spaceValue())) {
					constant = "";
				}
				ccfg.setInput(nameref != null ? nameref : constant);
				ccfg.setConstantInput(nameref != null ? false : true);
				ccfg.setSkipEmpty(skipNull);
				ccfg.setAlwaysGenerate(alwaysGenerate);
				if (ccfg.getXpath() == null && (ccfg.getName() == null || ccfg.getType() == null)) {
					throw new ConfigurationException("Either xpath or type and name attributes have to be set for a XML column definition.");
				}
				result.add(ccfg);
			}
		}
		return result;
	}

	public void configure() throws ConfigurationException {
		super.configure();
	}

	public String getDefaultNamespace() {
		Element e = getXML().getChild("defaultNamespace");
		if (e != null && !e.getTextTrim().isEmpty()) {
			return e.getTextTrim();
		}
		return null;
	}
}
