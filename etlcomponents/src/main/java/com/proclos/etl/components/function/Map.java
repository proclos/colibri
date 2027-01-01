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

package com.proclos.etl.components.function;

import java.util.HashMap;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import com.proclos.etl.components.config.function.MapConfigurator;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.function.Function;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.util.NamingUtil;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Map extends Function {

	private HashMap<String, String> map = new HashMap<String, String>();
	private String defaultValue;
	private Class<?> type;
	private static final Logger log = LogManager.getLogger(Map.class);

	public Map() {
		setConfigurator(new MapConfigurator());
	}

	public MapConfigurator getConfigurator() {
		return (MapConfigurator) super.getConfigurator();
	}

	protected Object transform(Row input) {
		String value = input.getColumn(0).getValueAsString();
		if (value.equals(NamingUtil.spaceValue()))
			// #space is interpreted as ' ' in mapping
			log.warn("In Function " + getName() + ": Mapping cannot be applied for data " + NamingUtil.spaceValue());
		String result = map.get(value);
		if (result == null)
			result = (defaultValue == null) ? value : defaultValue;
		return result;
	}

	public Class<?> getValueType() {
		return type;
	}

	protected void validateParameters() throws ConfigurationException {
		map = getConfigurator().getMap();
		defaultValue = getConfigurator().getDefault();
		try {
			type = Class.forName(getParameter("type", String.class.getCanonicalName()));
		} catch (ClassNotFoundException e) {
			throw new ConfigurationException("Type " + getParameter("type", String.class.getCanonicalName()) + " not found.", e);
		}
	}

	public void validateInputs() throws ConfigurationException {
		checkInputSize(1, false);
	}

	public void close() {
		if (map != null) {
			map.clear();
			map = null;
		}
	}

}
