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
 * Interface for the basic functionality of a single data column. In ETL-Server all data is stored internally in Columns organized as {@link Row Rows}. Generally null values and
 * empty Strings should be treated equivalently. This data usually is processed with the help of {@link com.proclos.etl.core.source.processor.IProcessor Processors}.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IColumn extends INamedValue<Object> {

	/**
	 * Gets the java data type, the value is internally represented in. The default type is java.lang.String.
	 * 
	 * @return the java data type.
	 */
	public Class<?> getValueType();

	/**
	 * Sets the java data type the internal value should be represented in.
	 * 
	 * @param type the name of the java data type, e.g. java.lang.Double. Default type is java.lang.String.
	 */
	public void setValueType(Class<?> type);

	public void setAliasElement(IAliasElement aliasElement);

	public IAliasElement getAliasElement();

	public boolean isEmpty();

	/**
	 * Configures this column to mimic a other column in all its internal settings.
	 * 
	 * @param source the column to mimic.
	 */
	public void mimic(IColumn source);

}
