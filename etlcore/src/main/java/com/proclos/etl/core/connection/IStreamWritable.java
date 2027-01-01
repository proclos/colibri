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

package com.proclos.etl.core.connection;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.writer.IWriter;

public interface IStreamWritable extends IConnection {

	/**
	 * gets the writer to write data to the file based backend
	 * 
	 * @param filename the name of the file to write to
	 * @param append   true if data should be appended, false if a new file is to be created
	 * @return
	 */
	public IWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException;

	public boolean isWriteable();

}
