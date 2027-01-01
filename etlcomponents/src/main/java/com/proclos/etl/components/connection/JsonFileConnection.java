/*
 * Copyright (C) 2008-2016 Jedox AG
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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IJsonConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class JsonFileConnection extends Connection implements IJsonConnection {

	private static final Logger log = LogManager.getLogger(JsonFileConnection.class);
	private String filename;
	private SSLModes sslMode;
	private FileLocation fileLocation;
	private IFileLocation location;

	protected void setFilename(String filename) {
		this.filename = filename;
	}

	protected String getFilename() {
		return filename;
	}

	@Override
	public String getDatabase() {
		String database = super.getDatabase();
		return location.convertFilename(sslMode, database);
	}

	protected String getDatabaseString() {
		return super.getDatabase();
	}

	/**
	 * initialize the connection by setting the file name
	 */
	@Override
	public void init() throws InitializationException {
		try {
			super.init();
			fileLocation = FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase());
			location = FileLocationManager.getHandler(fileLocation, getExecutionUserName());
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString()));
			setFilename(getDatabase()); // Relative();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	@Override
	public String getEncoding() {
		// Data is internally stored in utf8 database no matter what the original file encoding was.
		return Recoder.internalCoding;
	}

	@Override
	public String getFileEncoding() {
		return super.getEncoding();
	}

	/**
	 * open a connection to the XML file and parse it using DOM
	 * 
	 * @return parsed XML document
	 */
	@Override
	public InputStream open() throws ComponentRuntimeException {
		return location.getInputStream(getFilename(), sslMode, getUser(), getPassword());
	}

	@Override
	public void test() throws ComponentRuntimeException {
		location.test(getFilename(), true, sslMode, getUser(), getPassword());
	}

	@Override
	public void close() {
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	@Override
	public IFileLocation getLocation() {
		return location;
	}

	@Override
	public boolean isWriteable() {
		return getLocation().isWriteable();
	}

	@Override
	public boolean exists() throws ComponentRuntimeException {
		return getLocation().exists(getFilename(), sslMode, getUser(), getPassword());
	}

	@Override
	public SSLModes getSslMode() {
		return sslMode;
	}

}
