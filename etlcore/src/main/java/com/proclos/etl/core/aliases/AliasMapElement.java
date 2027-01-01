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

package com.proclos.etl.core.aliases;

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.util.NamingUtil;

import org.apache.logging.log4j.LogManager;

/**
 * Data class used in {@link IAliasMap} to map column numbers to name and provide extra information such as default values.
 * 
 * @author Christian Schwarzinger
 *
 */
public class AliasMapElement implements Cloneable, Comparable<AliasMapElement>, IAliasElement {
	private static final Logger log = LogManager.getLogger(AliasMapElement.class);

	private String name;
	private int column = 0;
	private String defaultValue = null;
	private String origin;

	public AliasMapElement() {
	}

	public AliasMapElement(String name, int column) {
		this.name = name;
		this.column = column;
	}

	/**
	 * gets the column number of this mapping
	 * 
	 * @return the column number
	 */
	public int getColumn() {
		return column;
	}

	/**
	 * sets the column number of this mapping
	 * 
	 * @param column the column number
	 */
	public void setColumn(int column) {
		this.column = column;
	}

	/**
	 * sets the column number of this mapping from a string. convenience function.
	 * 
	 * @param column the column number as string.
	 */
	public void setColumn(String column) {
		try {
			int i = Integer.parseInt(column);
			setColumn(i);
		} catch (Exception e) {
			log.error("Failed to map alias " + getName() + " to column " + column + ": " + Errors.describe(e), Errors.internal(e));
			log.debug(e);
		}
	}

	/**
	 * gets the default value for this mapping which is used when no value is defined in the mapped column.
	 * 
	 * @return the default value
	 */
	public String getDefaultValue() {
		return defaultValue;
	}

	/**
	 * gets the default value for this mapping which is used when no value is defined in the mapped column.
	 * 
	 * @param defaultValue the default value
	 */
	public void setDefaultValue(String defaultValue) {
		if (defaultValue != null)
			this.defaultValue = defaultValue;
	}

	private String getInternalDefaultName() {
		return NamingUtil.internal(String.valueOf(getColumn()));
	}

	/**
	 * gets the name set for this mapping. This name serves as alias for the column number.
	 * 
	 * @return the name
	 */
	public String getName() {
		if (name == null || name.isEmpty()) {
			return getInternalDefaultName();
		}
		return name;
	}

	/**
	 * Sets the name set for this mapping. This name serves as alias for the column number.
	 * 
	 * @param name the name
	 */
	public void setName(String name) {
		this.name = name;
	}

	/**
	 * delivers an exact clone of this mapping.
	 */
	public AliasMapElement clone() {
		AliasMapElement element = new AliasMapElement();
		// Todo: Check the name logic as getName() may return value if name is null
		if (hasName())
			element.setName(getName());
		element.setColumn(getColumn());
		element.setDefaultValue(getDefaultValue());
		element.setOrigin(getOrigin());
		return element;
	}

	/**
	 * compares this mapping to with the mapping provided using the column number for comparison.
	 */
	public int compareTo(AliasMapElement element) {
		return getColumn() - element.getColumn();
	}

	public void setOrigin(String origin) {
		this.origin = origin;
	}

	public String getOrigin() {
		return origin;
	}

	public boolean hasName() {
		return !(name == null || name.isEmpty());
	}

}
