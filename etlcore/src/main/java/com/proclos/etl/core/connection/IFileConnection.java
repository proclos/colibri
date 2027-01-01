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

package com.proclos.etl.core.connection;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.connection.CSVDataDescriptor;
import com.proclos.etl.core.writer.IFileWriter;

/**
 * Interface for file based connections to implement
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IFileConnection extends IStreamWritable, IStreamReadable, IRelationalConnection, IFileLocationHolder {

	/**
	 * gets the writer to write data to the file based backend
	 * 
	 * @param filename       the name of the file to write to
	 * @param append         true if data should be appended, false if a new file is to be created
	 * @param bufferSizeInKB the size of the buffer in KB, 0 means only FileOutputStream
	 * @return
	 */
	public IFileWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException;

	/**
	 * gets the descriptor of the file (in order to change settings from an extract or a load)
	 * 
	 * @return the File Descriptor
	 */
	public CSVDataDescriptor getFileConnectionDescriptor();

	/**
	 * check whether a file exists
	 * 
	 * @return true if the file exists in the given file system
	 * @throws ComponentRuntimeException if the location can't be asked (no connection, wrong login)
	 */
	public boolean exists() throws ComponentRuntimeException;

	/**
	 * delete the file if it exists
	 * 
	 * @return true if the file was actually deleted.
	 * @throws ComponentRuntimeException
	 */
	public boolean delete() throws ComponentRuntimeException;

}
