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

package com.proclos.etl.core.config;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Properties;
import java.util.function.Function;

import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locatable;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Abstract base class for configurators, which provides the framework functionality common to all configurators.
 * 
 * @author Christian Schwarzinger
 *
 */
public class BasicConfigurator extends Locatable implements IConfigurator {

	private ComponentDescriptor descriptor;
	private Properties parameters = new Properties();
	private Properties variables = new Properties();
	private List<String> resolvedVariables;
	private Element root;
	private Function<Element, Element> xmlConverter;

	public BasicConfigurator() {

	}

	public void setLocator(Locator locator, IContext context) {
		super.setLocator(locator, context);
		if (context != null) {
			addParameter(context.getParameter());
			variables.putAll(context.getVariables());
		}
	}

	public void configure() throws ConfigurationException {
		try {
			setName();
			// process all parameters
			parameters.putAll(getOwnParameters());
			variables.putAll(getOwnVariables());
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
	}

	public void addParameter(Properties properties) {
		parameters.putAll(properties);
	}

	public void setXML(Element element, List<String> resolvedVariables) {
		root = convertXml(element);
		this.resolvedVariables = resolvedVariables;
	}

	public List<String> getResolvedVariables() {
		return resolvedVariables;
	}

	public Element getXML() {
		return root;
	}

	public Properties getParameter() {
		return parameters;
	}

	// EXPERIMENTAL AND TO BE DISCUSSED
	@SuppressWarnings("unchecked")
	public <T extends Object> T getConfigValue(String childName, String attName, Class<?> className, boolean paramterFallBack, T defaultValue)
			throws ConfigurationException {
		String value = null;
		if (attName == null)
			value = getXML().getChildTextTrim(childName);
		else {
			Element child = getXML().getChild(childName);
			if (child != null)
				value = child.getAttributeValue(attName);
		}

		// try to get the value from the parameters list
		if (paramterFallBack) {
			if (value == null && getXML().getChild("parameters") != null) {
				value = getXML().getChild("parameters").getChildTextTrim(childName);
			}
			// try to get from a parameter field
			if (value == null)
				value = getParameter().getProperty(childName);
		}

		if (value != null) {
			if (String.class == className)
				return (T) String.valueOf(value);
			if (Boolean.class == className)
				return (T) Boolean.valueOf(value);
			if (Integer.class == className)
				return (T) Integer.valueOf(value);
			if (Long.class == className)
				return (T) Long.valueOf(value);
			if (Float.class == className)
				return (T) Float.valueOf(value);
			if (Double.class == className)
				return (T) Double.valueOf(value);
			if (Short.class == className)
				return (T) Short.valueOf(value);
			throw new ConfigurationException("no supported type.");
		}

		return defaultValue;
	}

	public String getParameter(String name, String defaultValue) throws ConfigurationException {
		// use this method for backwards compatibility reason!!
		// try to get from a tag with an according name
		String result = null;
		Element xml = getXML();
		if (xml != null) {
			result = xml.getChildTextTrim(name);

			// in case of the functions
			if (result == null && xml.getChild("parameters") != null) {
				result = xml.getChild("parameters").getChildTextTrim(name);
			}
		}
		// try to get from a parameter field
		if (result == null)
			result = getParameter().getProperty(name);
		// finally take default value.
		if (result == null)
			result = defaultValue;
		return result;
	}

	/**
	 * gets an attribute value from the root XML-tag.
	 * 
	 * @param name         the name of the attribute
	 * @param defaultValue the default value to used, if the attribute is not set.
	 * @return the value of the attribute.
	 * @throws ConfigurationException
	 */
	protected String getAttribute(String name, String defaultValue) throws ConfigurationException {
		return getXML().getAttributeValue(name, defaultValue);
	}

	/**
	 * gets all parameters set within this configuration. Inherited parameters (e.g. from the parent or the context) are ignored.
	 * 
	 * @return the parameters of this configuration.
	 * @throws ConfigurationException
	 */
	public Properties getOwnParameters() throws ConfigurationException {
		Properties parameters = new Properties();
		if (getXML() != null) {
			// process static parameters
			parameters.putAll(XMLUtil.parseProperties(getChildren(getXML(), "parameter")));
		}
		return parameters;
	}

	public Properties getVariables() {
		return variables;
	}

	public Properties getOwnVariables() throws ConfigurationException {
		Properties variables = new Properties();
		if (getXML() != null) {
			Properties prop = XMLUtil.parseProperties(getChildren(getXML(), "variable"));
			if (!prop.isEmpty()) {
				// Check name for variables
				Iterator<Object> i = prop.keySet().iterator();
				while (i.hasNext()) {
					String key = i.next().toString();
					if (key.startsWith(NamingUtil.internalPrefix())) {
						// allow for execution parameters to be set as variables;
						if (!Settings.getInstance().isKnownExecutionParameter(key))
							throw new ConfigurationException(
									"Variable name " + key + " is not correct. Variables must not start with " + NamingUtil.internalPrefix());
					}
					// it is allowed now, the only thing now it should be displayed with *** in log
					/*
					 * if (key.startsWith(NamingUtil.hiddenInternalPrefix())) { throw new
					 * ConfigurationException("Variable name "+key+" is not correct. Variables must not start with "+NamingUtil.hiddenInternalPrefix()); }
					 */
				}
				variables.putAll(prop);
			}
		}
		return variables;
	}

	protected void setName() throws ConfigurationException {
		if (getXML() != null) {
			String name = getXML().getAttributeValue("name");
			if (name != null) {
				// Check for not allowed charachters
				if (name.matches(".*\\..*")) {
					throw new ConfigurationException("Invalid name " + name + ": The character . is not allowed");
				}
				setName(name.trim());
			} else
				setName("");
		}
	}

	protected String escapeName(String name) {
		return NamingUtil.escape(name);
	}

	protected List<Element> getChildren(Element element, String name) {
		return getChildren(element, name, name + "s");
	}

	protected List<Element> getChildren(Element element, String name, String manager) {
		ArrayList<Element> result = new ArrayList<Element>();
		if (element != null) {
			Element m = element.getChild(manager);
			if (m != null) {
				List<Element> l = m.getChildren(name);
				for (int i = 0; i < l.size(); i++) {
					Element e = l.get(i);
					result.add(e);
				}
			} else {
				// fallback to parent element, since in 1.0 for some elements no managers where specified
				List<Element> l = element.getChildren(name);
				for (int i = 0; i < l.size(); i++) {
					Element e = l.get(i);
					result.add(e);
				}
			}
		}
		return result;
	}

	@Override
	public <T> T getRootClass(Class<T> clazz) throws ConfigurationException {
		throw new ConfigurationException("Not supported by " + this.getClass().getCanonicalName());
	}

	@Override
	public ComponentDescriptor getDescriptor() {
		return descriptor;
	}

	@Override
	public void setDescriptor(ComponentDescriptor descriptor) {
		this.descriptor = descriptor;
	}

	@Override
	public Function<Element, Element> getXmlConverter() {
		return xmlConverter;
	}

	public void setXmlConverter(Function<Element, Element> xmlConverter) {
		this.xmlConverter = xmlConverter;
	}

}
