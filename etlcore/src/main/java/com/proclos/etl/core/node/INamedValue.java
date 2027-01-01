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

package com.proclos.etl.core.node;

public interface INamedValue<T extends Object> extends INamed {

	/**
	 * Gets the name of this column.
	 * 
	 * @return the name of this column
	 */
	public String getName();

	/**
	 * Set the name of this column
	 * 
	 * @param name
	 *            the name of this column
	 */
	public void setName(String name);

	/**
	 * Return the value of this column as an Object. How this value is calculated, is left to the implementation.
	 * 
	 * @return the value of this column.
	 */
	public T getValue();

	/**
	 * Sets the value of this column externally.
	 * 
	 * @param value
	 *            the value of this column.
	 */
	public void setValue(T value);

	/**
	 * Return the value of this column as a String. Useful convenience method.
	 * 
	 * @return the value of this column as String. If the value is null, null is returned.
	 */
	public String getValueAsString();

}
