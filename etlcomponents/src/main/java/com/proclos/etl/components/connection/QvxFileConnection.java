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

import java.io.BufferedOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IStreamWritable;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.util.SSLUtil.SSLModes;
import com.proclos.etl.core.writer.QvxDefaultWriter;

public class QvxFileConnection extends Connection implements IStreamWritable {

	private static final Logger log = LogManager.getLogger(QvxFileConnection.class);
	private String filename;
	private SSLModes sslMode = SSLModes.off;
	private IFileLocation location;

	protected void setFilename(String filename) {
		this.filename = filename;
	}

	protected String getFilename() {
		return filename;
	}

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
	public void init() throws InitializationException {
		try {
			super.init();
			location = FileLocationManager.getHandler(FileLocation.FILESYSTEM, getExecutionUserName());
			setFilename(getDatabase()); // Relative();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public String getEncoding() {
		// Data is internally stored in utf8 database no matter what the original file encoding was.
		return Recoder.internalCoding;
	}

	public String getFileEncoding() {
		return super.getEncoding();
	}

	/**
	 * open a connection to the XML file and parse it using DOM
	 * 
	 * @return parsed XML document
	 */
	public InputStream open() throws ComponentRuntimeException {
		return location.getInputStream(getFilename(), sslMode, getUser(), getPassword());
	}

	@Override
	public void close() {
		super.close();
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	public MetadataCriteria[] getMetadataCriterias() {
		return null;
	}

	@Override
	public QvxDefaultWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException {
		OutputStreamWriter w = new OutputStreamWriter(new BufferedOutputStream(location.getOutputStream(getDatabase(), sslMode, null, null)),
				StandardCharsets.UTF_8); // the format's own encoding, named in its header
		return new QvxDefaultWriter(w, getDatabase());
	}

	@Override
	public boolean isWriteable() {
		return location.isWriteable();
	}

}
