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

import java.util.List;

/**
 * Control for results
 * 
 * @author Bernhard Hablesreiter
 * 
 * @param <T>
 */
public interface IResultController<T> {
	/**
	 * Returns all results for the handled entity type.<br>
	 * Use this method with caution, as all results from the database for the
	 * handled type are returned.<br>
	 * In addition, the dirty-flag of this result controller has no effect - this
	 * means that every call to this method hits the database! <br>
	 * To avoid massive querying, you should handle the returned list and its dirty
	 * state by yourself!
	 * 
	 * @return a list of all results for the handled entity type
	 */
	List<T> getAllResults();

	List<T> getMasterData();

	/** How many entities {@link #getMasterData()} holds, counted by the database when they are not loaded: for a page that shows only the number. */
	int getMasterDataCount();

	/**
	 * Returns the first result (index)
	 * 
	 * @return the first result (index)
	 */
	Integer getFirstResult();

	/**
	 * Returns the maximum number of results to be returned.
	 * <p>
	 * Subclasses may overwrite
	 * 
	 * @return the maximum number of results to be returned
	 */
	Integer getMaxResults();

	/**
	 * Returns the number of results found
	 * 
	 * @return the number of results found
	 */
	Long getResultCount();

	/**
	 * Returns a list of results
	 * 
	 * @return a list of results
	 */
	List<T> getResults(int initLevel);

	/**
	 * Attempts to delete an entity for a given id
	 * 
	 * @param id
	 *            the id
	 */
	Boolean delete(Long id);

	/**
	 * Reloads the results
	 */
	void reloadResults();
}