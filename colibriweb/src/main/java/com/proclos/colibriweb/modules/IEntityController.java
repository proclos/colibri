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

package com.proclos.colibriweb.modules;

import java.util.function.Consumer;

/**
 * Control for entities
 * 
 * @author Bernhard Hablesreiter
 * 
 * @param <T>
 */
public interface IEntityController<T> {
	void create();

	/**
	 * Creates a new instance
	 */
	T createNewInstance(Consumer<T> entityInitializer);

	Long getId();

	T getInstance();

	boolean isManaged();

	String persist();

	/**
	 * Selects an entity for a specified id
	 * 
	 * @param id
	 *            the id
	 * @return the outcome of the operation
	 */
	String select(Long id);

	void setId(Long id);

	void setInstance(T instance);

	public void clear();
}