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

public class RelationalNode extends ColumnNode {

	/**
	 * Enumerates the available update modes, when data is written to a persistence back-end. The update modes can be defined on a per column basis.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum UpdateModes {
		/**
		 * columns identified by mode key are used like primary keys to find fitting data vectors to be updated.
		 */
		key,
		/**
		 * the data of columns identified by mode keep is simple kept. The new value is dropped.
		 */
		first,
		/**
		 * the data of columns identified by mode put is written to the persistence and replaces old data.
		 */
		last,
		/**
		 * the data of column identified by mode add is added to the old value found in the persistence. The new value there is the sum of the old and the new data.
		 */
		sum,
		/**
		 * new value is the minimum value.
		 */
		min,
		/**
		 * new value is the maximum value
		 */
		max,
		/**
		 * new value is the number of values.
		 */
		count,
		/**
		 * new value is the average value
		 */
		avg,
		/**
		 * data serving as primary key
		 */
		primary,
		/**
		 * none defined.
		 */
		none
	}

	private UpdateModes role;
	private int scale = 0;

	protected RelationalNode() {
		super();
	}

	protected RelationalNode(String name) {
		super(name);
	}

	public void setRole(UpdateModes role) {
		this.role = role;
	}

	public UpdateModes getRole() {
		return (role != null) ? role : UpdateModes.none;
	}

	public int getScale() {
		return scale;
	}

	public void setScale(int scale) {
		this.scale = scale;
	}

	public void mimic(IColumn source) {
		super.mimic(source);
		if (source instanceof RelationalNode) {
			RelationalNode cn = (RelationalNode) source;
			this.role = cn.role;
			this.scale = cn.scale;
		}
	}

}
