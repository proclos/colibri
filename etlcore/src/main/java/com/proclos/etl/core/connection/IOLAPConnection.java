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
import com.proclos.etl.core.source.processor.IProcessor;
import java.util.Set;

import com.proclos.joc.IDatabase;
import com.proclos.joc.JocCapability;

/**
 * Interface for OLAP based Connections to implement
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IOLAPConnection extends IConnection, AutoCloseable {

	/**
	 * gets the OLAP Databases in csv format
	 * 
	 * @param mask a three bit binary mask to include ("1") / exclude ("0") certain types of databases. Bit 1: NormalDatabases, Bit 2: SystemDatabases, Bit3: UserInfoDatabases
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getDatabases(String mask) throws ComponentRuntimeException;

	/**
	 * gets the OLAP-Cubes of a given database in csv format
	 * 
	 * @param database the name of the database
	 * @param mask     a five bit binary mask to include ("1") / exclude ("0") certain types of cubes. Bit 1: NormalCubes, Bit 2: AttributeCubes, Bit 3: UserInfoCubes, Bit4:
	 *                 SystemCubes, Bit 5: GpuCubes
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getCubes(String database, String dimension, String mask) throws ComponentRuntimeException;

	/**
	 * gets the OLAP-Dimensions of a given database in csv format
	 * 
	 * @param database the name of the database
	 * @param mask     a 4 bit binary mask to include ("1") / exclude ("0") certain types of Dimensions. Bit 1: NormalDimensions, Bit 2: AttributeDimensions, Bit 3: SystemDimensions,
	 *                 Bit4: UserInfoDimensions
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getDimensions(String database, String mask) throws ComponentRuntimeException;

	/**
	 * gets the OLAP-Dimensions used in a given cube of a given database in csv format
	 * 
	 * @param database the name of the database
	 * @param cube     thename of the cube
	 * @param mask     a 4 bit binary mask to include ("1") / exclude ("0") certain types of Dimensions. Bit 1: NormalDimensions, Bit 2: AttributeDimensions, Bit 3: SystemDimensions,
	 *                 Bit4: UserInfoDimensions
	 * @return a StringWriter object holding the csv data
	 */
	public IProcessor getCubeDimensions(String database, String cube, String mask) throws ComponentRuntimeException;

	public boolean isOlderVersion(int Major, int Minor, int BuildNumber);

	/**
	 * get the database object
	 * 
	 * @param createIfNotExist          if true database will be created if it does not exists
	 * @param throwExceptionIfNotExists if true, and exception will be thrown if no database exists, make since only when createIfNotExist=false
	 * @return the database object or null if database does not exist and createIfNotExist=false and throwExceptionIfNotExists=false
	 * @throws ComponentRuntimeException
	 */
	public IDatabase getDatabase(boolean createIfNotExist, boolean throwExceptionIfNotExists) throws ComponentRuntimeException;

	public com.proclos.joc.IConnection open() throws ComponentRuntimeException;

	public default boolean supportsSlicing() {
		return false;
	}

	/**
	 * What this connection's driver can offer at most ({@code JocDriver.capabilities()}), known without connecting: for
	 * checks while a project is initialized, such as a load on a read-only connection. Null where it isn't known (no
	 * driver for the connection's URL, a configuration that can't be read): then nothing is refused early, and the
	 * connection reports its own errors when it opens. Once open, ask the connection ({@code open().supports(…)}).
	 */
	public default Set<JocCapability> driverCapabilities() {
		return null;
	}
}
