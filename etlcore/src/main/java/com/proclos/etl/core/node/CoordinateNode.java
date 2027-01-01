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

/**
 * A {@link ColumnNode}, which acts as a coordinate proxy in a vector data format (e.g. for a cube, where each coordinate addresses one cube dimension)
 * 
 * @author Christian Schwarzinger
 *
 */
public class CoordinateNode extends ColumnNode {

	public enum Orders {
		NONE, ASC, DESC;
	}

	private Orders order = Orders.NONE;

	protected CoordinateNode() {
		super();
	}

	protected CoordinateNode(String name) {
		super(name);
	}

	/**
	 * Determines if this Column has an aggregate function name set.
	 * 
	 * @return true, if so
	 */

	public void mimic(IColumn source) {
		super.mimic(source);
		if (source instanceof CoordinateNode) {
			this.order = ((CoordinateNode) source).getOrder();
		}
	}

	public Orders getOrder() {
		return order;
	}

	public void setOrder(Orders order) {
		this.order = order;
	}

}
