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

package com.proclos.etl.components.config.function;

import com.proclos.etl.core.util.Errors;

import java.util.HashMap;
import java.util.Map;
import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.config.function.FunctionConfigurator;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceFactory;
import com.proclos.etl.core.source.ViewSource;

public class LookupConfigurator extends FunctionConfigurator {

	String[] fromColumns = null;

	public String getSeparator() {
		return ",";
	}

	public String[] getFromColumns() throws ConfigurationException {
		if (fromColumns == null) {
			String froms = getParameter("from", null);
			if (froms != null && !froms.trim().isEmpty()) {
				fromColumns = froms.split(getSeparator());
			}
		}
		return fromColumns;
	}

	public ISource getSource() throws ConfigurationException {
		Element source = getXML().getChild("source");
		if (source == null) {
			// Use parameter notation of functions
			String sourceName = getParameter("source", null);
			if (sourceName == null) {
				throw new ConfigurationException("No source is defined in Lookup.");
			}
			// create source element from parameter
			source = new Element("source");
			source.setAttribute("nameref", sourceName);
		}
		try {
			return SourceFactory.getInstance().newSource(ViewSource.getViewDescriptor(), this, getContext(), source);
		} catch (CreationException e) {
			throw new ConfigurationException(Errors.describe(e), e);
		}
	}

	public String getSourceName() throws ConfigurationException {
		Element s = getXML().getChild("source");
		if (s != null)
			return s.getAttributeValue("nameref");
		return getParameter("source", null);
	}

	public String getDefault() throws ConfigurationException {
		Element mapping = getXML().getChild("mapping");
		if (mapping != null)
			return mapping.getAttributeValue("default");
		return getParameter("default", null);
	}

	public Map<String, String> getMap() throws ConfigurationException {
		HashMap<String, String> map = new HashMap<String, String>();
		Element mapping = getXML().getChild("mapping");
		if (mapping != null) {
			for (Element m : getChildren(mapping, "map")) {
				map.put(m.getAttributeValue("from"), m.getAttributeValue("to"));
			}
			return map;
		} else {
			map.put(getParameter("from", null), getParameter("to", null));
		}
		return map;
	}

	public String getTreeFormat() throws ConfigurationException {
		return getParameter("treeformat", "EA");
	}

}
