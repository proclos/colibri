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

package com.proclos.etl.core.load;

import com.proclos.etl.core.connection.IConnectable;
import com.proclos.etl.core.execution.IExecutable;

/**
 * Interface of all Loads to implement. A Load is responsible for the task of exporting data calculated by the ETLServer to a target system. An Load is executable and needs to have
 * a {@link com.proclos.etl.core.connection.IConnection Connection}.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface ILoad extends IExecutable, IConnectable {

	/**
	 * Specifies the available load modes. Every load has to implement its own handling for these modes.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum Modes {
		/**
		 * Destroys all structures in the target system before exporting them. Useful if the structures defined in ETLServer have changed and do not correspond to the target structures any
		 * more.
		 */
		CREATE,
		/**
		 * Adds the structures from ETLServer to the structures in the target system. If the data is numeric it is added to the existing data in the target system. In contrast to CREATE,
		 * it leaves structures not existent in ETLServer but existent in the target system untouched.
		 */
		ADD,
		/**
		 * Synchronizes structures in the target system with the structures from ETLServer, so that only data from ETLServer is present in the target system.
		 */
		UPDATE,
		/**
		 * Inserts the structures provided by ETLServer into the structures in the target system. Existing data is replaced.
		 */
		INSERT,
		/**
		 * Inserts the structures provided by ETLServer into the structures in the target system respecting parallel hierarchies. Existing data is replaced.
		 */
		INSERTPARALLEL,
		/**
		 * No load occurs
		 */
		INACTIVE,
		/**
		 * Deletes the structures provided by ETLServer from the target system.
		 */
		DELETE,
		/**
		 * Simply streams out data as is. Intended for internal use only.
		 */
		FILL,
		/**
		 * Performs like FILL, but creates and destroys all needed structures. Intended for internal use only.
		 */
		TEMPORARY
	}

	/**
	 * Gets the export {@link Modes mode} set for this load.
	 * 
	 * @return the export mode.
	 */
	public Modes getMode();

}
