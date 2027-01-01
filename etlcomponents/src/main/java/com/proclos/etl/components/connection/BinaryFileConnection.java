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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.util.Properties;

import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IFileLocationHolder;
import com.proclos.etl.core.connection.IStreamReadable;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class BinaryFileConnection extends Connection implements IStreamReadable, IFileLocationHolder {

	private static final Logger log = LogManager.getLogger(BinaryFileConnection.class);
	private SSLModes sslMode = null;
	private IFileLocation location = null;
	private FileLocation fileLocation;

	private class BinaryProcessor extends Processor {

		private Row row;
		private boolean done = false;

		public BinaryProcessor() {
			row = new Row();
			row.addColumn(new Column("path"));
			Column binary = new Column("binary");
			binary.setValueType(byte[].class);
			row.addColumn(binary);
		}

		@Override
		protected boolean fillRow(Row row) throws Exception {
			if (!done) { // only single line
				row.getColumn(0).setValue(getDatabase());
				try (InputStream is = open()) {
					row.getColumn(1).setValue(IOUtils.toByteArray(is));
				}
				done = true;
				return true;
			}
			return false;
		}

		@Override
		protected Row getRow() throws ComponentRuntimeException {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
		}

		@Override
		protected void cleanUp() {
		}

	}

	@Override
	public InputStream open() throws ComponentRuntimeException {
		return location.getInputStream(getDatabase(), sslMode, getUser(), getPassword());
	}

	@Override
	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return new MetadataCriteria[0];
	}

	public IFileLocation getLocation() {
		return location;
	}

	public boolean isWriteable() {
		return location.isWriteable();
	}

	public SSLModes getSSLMode() {
		return sslMode;
	}

	@Override
	public String getDatabase() {
		return location.convertFilename(getSSLMode(), super.getDatabase());
	}

	public void close() {
		super.close();
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public void init() throws InitializationException {
		try {
			super.init();
			fileLocation = FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase());
			location = FileLocationManager.getHandler(fileLocation, getExecutionUserName());
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString()));
		} catch (ConfigurationException e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

	@Override
	public IProcessor getProcessor(IAliasMap map, int size, long timeout) throws ComponentRuntimeException {
		IProcessor processor = initProcessor(new BinaryProcessor(), Facets.CONNECTION);
		if (map != null) {
			processor.current().setAliases(map);
		}
		return processor;
	}

}
