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

package com.proclos.etl.components.load;

import com.proclos.etl.core.util.Errors;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.util.IOUtils;

import com.proclos.etl.components.config.load.JsonConfigurator;
import com.proclos.etl.components.connection.JsonFileConnection;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IJsonConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.writer.JsonWriter;

public class JsonLoad extends Load {

	private static final Logger log = LogManager.getLogger(JsonLoad.class);
	private String customRoot = null;
	private int bufferSizeInKB = 0;

	public JsonLoad() {
		setConfigurator(new JsonConfigurator());
	}

	public JsonConfigurator getConfigurator() {
		return (JsonConfigurator) super.getConfigurator();
	}

	protected String getEncoding() throws ComponentRuntimeException {
		if (getConnection() != null) {
			return getConnection().getEncoding();
		}
		return null;
	}

	// get connection for writing.
	public IJsonConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IJsonConnection) && connection.getClass().equals(JsonFileConnection.class)) {
			IJsonConnection c = (IJsonConnection) connection;
			return c;
		}
		throw new ComponentRuntimeException("Json File connection is needed for load " + getName() + ".");
	}

	@Override
	public void executeLoad() {

		try {
			log.info("Starting Json load " + getName());
			switch (getMode()) {
			case CREATE: {
				writeFromProcessorAsString(false);
				break;
			}
			case ADD: {
				writeFromProcessorAsString(true);
				break;
			}

			default: {
				getContext().fail(log, "Unsupported mode " + getMode().toString() + " in load " + getName() + " of type JSON.", null);
			}
			}
		} catch (Exception e) {
			getContext().fail(log, "Failed to write to file: " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		}
		log.info("Finished load " + getName());

	}

	private void writeFromProcessorAsString(boolean insert) throws ComponentRuntimeException, IOException, ConfigurationException {
		JsonWriter writer = null;

		if (!insert || !getConnection().exists()) {
			try (OutputStream out = getConnection().getLocation().getOutputStream(getConnection().getDatabase(), getConnection().getSslMode(),
					getConnection().getUser(), getConnection().getPassword())) {
				BufferedWriter bufferedWriter = FileUtil.getBufferredWriter(out, getConnection().getFileEncoding(), bufferSizeInKB);
				writer = new JsonWriter(bufferedWriter);
				writer.setCustomRoot(this.customRoot);
				writer.write(getProcessor());
			}
		} else {
			try (FormerContent former = new FormerContent(getConnection(), getConnection().getDatabase(), getConnection().getSslMode(), getConnection().getUser(),
					getConnection().getPassword())) {
				try (OutputStream out = getConnection().getLocation().getOutputStream(getConnection().getDatabase(), getConnection().getSslMode(),
						getConnection().getUser(), getConnection().getPassword())) {
					BufferedWriter bufferedWriter = FileUtil.getBufferredWriter(out, getConnection().getFileEncoding(), bufferSizeInKB);
					writer = new JsonWriter(bufferedWriter, former.getFilename(), getConnection().getFileEncoding());
					writer.setCustomRoot(this.customRoot);
					writer.write(getProcessor());
				} catch (Exception e) {
					former.restore();
					throw new ComponentRuntimeException(Errors.describe(e), e);
				}
			}
		}
		if (writer.getLinesOut() == 0)
			log.info("No lines are written to file " + getConnection().getDatabase() + ". Source is empty.");
		else
			log.info("Lines written to file " + getConnection().getDatabase() + ": " + writer.getLinesOut());
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (hasConnection())
			getConnection().test();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			if (!getConnection().isWriteable()) {
				throw new InitializationException(
						"Connection " + getConnection().getName() + " with location " + getConnection().getLocation().getName() + " is not writeable.");
			}
			customRoot = getConfigurator().getRootName();
			bufferSizeInKB = 1024 * Integer.parseInt(getConfigurator().getParameter("bufferSizeInKB", "0"));
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
