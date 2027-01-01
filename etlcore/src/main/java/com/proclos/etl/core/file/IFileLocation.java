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

package com.proclos.etl.core.file;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * Interface for the handling of files in file-based connections for different file locations (FileSystem, URL) independent of the file format
 * 
 * @author Andreas Fröhlich
 *
 */

public interface IFileLocation extends IInputStreamProvider, IOutputStreamProvider, AutoCloseable {

	/**
	 * converts the name of the file
	 * 
	 * @param sslMode
	 * @param filename
	 * @return the converted filename
	 */
	public String convertFilename(SSLModes sslMode, String filename);

	/**
	 * test the connection in runtime and raise an Exception in case of errors e.g. if file is not existing
	 * 
	 * @param filename
	 * @param warnIfNotExist
	 * @param sslMode
	 * @param user
	 * @param password
	 * @throws ComponentRuntimeException
	 */
	public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException;

	/**
	 * get the timestamp of the last change of the file. Returns 0D if the file does not exist or an I/O error occurs
	 * 
	 * @param urlstring
	 * @param sslMode
	 * @param user
	 * @param password
	 * @return
	 */
	public long getResponseLastModified(String urlstring, SSLModes sslMode, String user, String password);

	/**
	 * Whether the file is there. Unlike {@link #test}, a location that can't be asked (no connection, wrong login) is an error, not a
	 * missing file: a load that would create the file must not replace one it just couldn't reach. A location that doesn't implement
	 * this reports a missing file as an error, too.
	 */
	public default boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		test(filename, false, sslMode, user, password);
		return true;
	}

	public boolean isWriteable();

	public void close() throws ComponentRuntimeException;

	public String getName();

	public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user, String password)
			throws ComponentRuntimeException;

	// Short versions for local filesystem
	public default void test(String filename, boolean warnIfNotExist) throws ComponentRuntimeException {
		test(filename, warnIfNotExist, null, null, null);
	}

	public default InputStream getInputStream(String filename) throws ComponentRuntimeException {
		return getInputStream(filename, null, null, null);
	}

	public default OutputStream getOutputStream(String filename) throws ComponentRuntimeException {
		return getOutputStream(filename, null, null, null);
	}

	public default boolean authRequired() {
		return true;
	}

}
