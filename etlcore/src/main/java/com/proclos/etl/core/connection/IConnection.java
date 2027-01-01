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

import java.util.Properties;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface which unifies the access to the different types of possible connections like relational databases, olap systems, files, etc.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IConnection extends IComponent {

	/**
	 * Holds the available fetch modes. Not every type of connection does support each mode. Even not every relational database does support each mode. So the mode always servers as a
	 * hint, but it cannot be guaranteed, that this mode is actually used.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum FetchModes {
		/**
		 * All data is fetched in a single attempt, which is usually fast, but may require huge amounts of memory.
		 */
		FULL,
		/**
		 * Data is fetched in small chunks, which is usually slower, but only leafs a small memory footprint. Recommended for large data-set.
		 */
		BUFFERED
	}

	public static enum FileLocation {
		FILESYSTEM, URL, FILEMANAGER, S3, SFTP
	}

	/**
	 * Opens the underlying connection.
	 * 
	 * @return The Connection Object depending on the specific type of connection implemented.
	 */
	public Object open() throws ComponentRuntimeException;

	/**
	 * Closes the underlying connection.
	 */
	public void close();

	/**
	 * Sets the driver responsible for handling the underlying connection.
	 * 
	 * @param driver the driver classname in full qualified format.
	 */
	public void setDriver(String driver);

	/**
	 * Sets the protocol responsible for handling the underlying connection. written by Kais
	 * 
	 * @param jdbc the jdbc name, exmaple: for connection oracle jdbc=oracle:thin
	 */
	public void setProtocol(String jdbc);

	/**
	 * Gets the encoding of the underlying connection. If this encoding if different to UTF8 all data read or written via this connection is converted. ETLServer internally uses only
	 * UTF8.
	 * 
	 * @return the encoding. See <a href="http://java.sun.com/j2se/1.5.0/docs/guide/intl/encoding.doc.html">Supported Encodings</a>
	 */
	public String getEncoding();

	/**
	 * Gets the name of the database accessibly via this connection. Dependent to to type of the underlying connection, this corresponds to different legacy concepts, but always means
	 * an entity, where the data is actually held.
	 * 
	 * @return the name of the database
	 */
	public String getDatabase();

	/**
	 * Gets the name of the server, which actually handles the connection of a given type. Implementation is optional.
	 * 
	 * @return the server name.
	 */
	public String getServerName();

	/**
	 * gets metadata from this connection
	 * 
	 * @param properties the properties specifying which metadata. This is implementation specific.
	 * @return the metadata as string
	 */
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException;

	/**
	 * gets the all selectors with its filters which are available as metadata for this connection
	 * 
	 * @return a list of Metadata criterias for each selector
	 */
	public MetadataCriteria[] getMetadataCriterias();

	public void keep(boolean keepOpen);

	/**
	 * get the Metadata criteria for a specific name
	 * 
	 * @param name name of the selector
	 * @return the Metadata criterias for the selector
	 */
	public default MetadataCriteria getMetadataCriteria(String name) {
		MetadataCriteria[] criterias = getMetadataCriterias();
		if (criterias == null) { // a connection that lists nothing
			return null;
		}
		for (MetadataCriteria c : criterias) {
			if (c.getName().equals(name)) {
				return c;
			}
		}
		return null;
	}

}
