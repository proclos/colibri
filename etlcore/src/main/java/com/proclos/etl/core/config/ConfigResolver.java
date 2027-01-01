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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jdom2.Attribute;
import org.jdom2.Element;
import org.jdom2.Text;

import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.context.IContext;

public class ConfigResolver {

	protected static Pattern variable = Pattern.compile("\\$\\{[^{}<>]{1,}\\}");

	private List<String> variables = new ArrayList<String>();

	private boolean isDefaultContext = true;

	public ConfigResolver() {
	}

	public String resolve(String text, Properties properties) throws CreationException {
		return resolve(text, properties, new LinkedHashSet<String>());
	}

	private String resolve(String text, Properties properties, Set<String> open) throws CreationException {
		if (text != null) {
			Matcher m = variable.matcher(text);
			while (m.find()) {
				String group = m.group();
				String key = group.substring(2, group.length() - 1);
				if (!open.add(key)) {
					throw new CreationException("Variable " + group + " refers to itself: " + String.join(", ", open));
				}
				String value = resolve(properties.getProperty(key, null), properties, open); // resolve recursive
				open.remove(key);
				if (value == null) {
					if (isDefaultContext)
						continue;
					String message = "Variable " + group + " not found in context. Please specify value";
					throw new CreationException(message);
				}
				variables.add(key);
				text = text.replace((CharSequence) group, (CharSequence) value);
			}
		}
		return text;
	}

	protected void resolveElement(Element element, Properties properties) throws CreationException {

		if (element.getName().equals("comment"))
			return;

		element.setName(resolve(element.getName(), properties));
		List<?> content = element.getContent();
		for (Object c : content) {
			if (c instanceof Text) {
				Text t = (Text) c;
				t.setText(resolve(t.getTextTrim(), properties));
			}
		}
		List<Attribute> attributes = element.getAttributes();
		for (Attribute a : attributes) {
			a.setName(resolve(a.getName(), properties));
			a.setValue(resolve(a.getValue(), properties));
		}
	}

	protected void walkTree(Element element, Properties properties) throws CreationException {
		resolveElement(element, properties);
		List<Element> l = element.getChildren();
		for (Element e : l) {
			walkTree(e, properties);
		}
	}

	public Element resolve(Element config, IContext context, Properties extraVars) throws CreationException {
		// the built-in variables, also for a check of a component and when the project does not declare them
		Properties defaults = DefaultVariables.getInstance().getDefaults();
		Properties properties = new Properties();
		properties.putAll(defaults);
		if (extraVars != null) { // will be overridden by context vars
			properties.putAll(extraVars);
		}
		if (context != null) {
			Properties vars = context.getVariables();
			// a declared built-in variable without a value keeps the built-in value
			for (Object key : vars.keySet()) {
				String value = vars.getProperty(key.toString());
				if (value.isEmpty() && defaults.containsKey(key)) {
					properties.put(key, defaults.getProperty(key.toString()));
				} else {
					properties.put(key, value);
				}
			}
			isDefaultContext = IContext.defaultName.equals(context.getName());
		}
		Element element = config.clone();
		walkTree(element, properties);
		return element;
	}

	public Element resolve(Element config, IContext context) throws CreationException {
		return resolve(config, context, new Properties());
	}

	public List<String> getVariables() {
		return variables;
	}
}
