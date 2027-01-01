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

package com.proclos.etl.core.node;

import com.proclos.etl.core.aliases.IAliasElement;

/**
 * General base implementation class of the {@link IColumn} interface
 * 
 * @author Christian Schwarzinger
 *
 */
public class Column extends NamedValue<Object> implements IColumn {
	private Class<?> type = null;
	private IAliasElement aliasElement = null;

	public Column() {
	}

	public Column(String name) {
		super(name);
	}

	public void setValueType(Class<?> type) {
		this.type = type;
	}

	/**
	 * gets the Value Type if set
	 * 
	 * @return the value type or NULL if no explicit Value Type is set.
	 */
	protected Class<?> getExplicitValueType() {
		return type;
	}

	public Class<?> getValueType() {
		if (type == null)
			return String.class;
		return type;
	}

	public boolean isEmpty() {
		return super.getValue() == null;
	}

	public void mimic(IColumn source) {
		setName(source.getName());
		setValueType(source.getValueType());
		this.aliasElement = source.getAliasElement();
	}

	public void setAliasElement(IAliasElement aliasElement) {
		this.aliasElement = aliasElement;
		if (aliasElement != null && aliasElement.hasName()) {
			setName(aliasElement.getName());
		}
	}

	public IAliasElement getAliasElement() {
		return aliasElement;
	}

	public Object getValue() {
		Object value = super.getValue();
		if (aliasElement != null && ((value == null) || value.toString().trim().isEmpty())) {
			if (aliasElement.getDefaultValue() == null) {
				return value;
			}
			return aliasElement.getDefaultValue();
		}
		return value;
	}

}
