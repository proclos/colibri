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

package com.proclos.colibriweb.olap;

/**
 * A filter dimension has no element to query with: the dimension is empty, missing in the database, or an access
 * rule leaves the user none. A cell query needs one coordinate per dimension, so there is nothing to calculate.
 */
public class EmptyDimensionException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final String dimensionName;

	public EmptyDimensionException(String dimensionName) {
		super("Dimension " + dimensionName + " has no elements to query with (empty, missing, or none the user may see)");
		this.dimensionName = dimensionName;
	}

	public String getDimensionName() {
		return dimensionName;
	}
}
