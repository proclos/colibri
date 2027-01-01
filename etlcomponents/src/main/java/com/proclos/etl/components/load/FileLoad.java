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

import java.nio.file.StandardCopyOption;
import java.nio.file.Path;
import java.nio.file.Files;
import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.poi.util.IOUtils;

import com.proclos.etl.components.config.load.FileConfigurator;
import com.proclos.etl.components.connection.FileConnection;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IFileConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.load.Load;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.writer.IFileWriter;

public class FileLoad extends Load {

	private static final Logger log = LogManager.getLogger(FileLoad.class);
	private boolean ignoreEmpty;
	private int skipLines;
	private int bufferSizeInKB = 0;

	public FileLoad() {
		setConfigurator(new FileConfigurator());
	}

	public FileConfigurator getConfigurator() {
		return (FileConfigurator) super.getConfigurator();
	}

	// get connection for writing.
	public IFileConnection getConnection() throws ComponentRuntimeException {
		IConnection connection = super.getConnection();
		if ((connection != null) && (connection instanceof IFileConnection)) {
			IFileConnection c = (IFileConnection) connection;
			return c;
		}
		throw new ComponentRuntimeException("File connection is needed for load " + getName() + ".");
	}

	private void writeFromProcessor(IFileWriter writer, boolean deleteEmpty) throws ComponentRuntimeException {
		writer.writeEmptyLines(skipLines);
		writer.write(getProcessor());
		if (deleteEmpty && writer.getLinesOut() == 0) {
			if (getConnection().delete()) {
				log.info("File " + getConnection().getDatabase() + " is not created. Source is empty.");
			}
		} else {
			log.info("Lines written to file " + getConnection().getDatabase() + ": " + writer.getLinesOut());
		}
	}

	private boolean isFileSystem() throws ComponentRuntimeException {
		return FileLocation.FILESYSTEM.equals(getConnection().getFileConnectionDescriptor().getLocation());
	}

	/** Only the file system can append: elsewhere the file is written anew, its former content first. */
	private void addToRemoteFile() throws ComponentRuntimeException, ConfigurationException, IOException {
		IFileConnection connection = getConnection();
		try (FormerContent former = new FormerContent(connection, connection.getDatabase(), connection.getFileConnectionDescriptor().getSslMode(),
				connection.getUser(), connection.getPassword())) {
			try {
				IFileWriter writer = connection.getWriter(true, bufferSizeInKB);
				try {
					writer.setAutoClose(false);
					writer.writeFromReader(FileUtil.getBufferedReader(former.getFilename(), ((FileConnection) connection).getFileEncoding()), 1, Integer.MAX_VALUE);
					writeFromProcessor(writer, false);
				} finally {
					writer.close();
				}
			} catch (Exception e) {
				former.restore();
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
		}
	}

	private void writeInExistingFile(boolean insert) throws ComponentRuntimeException, ConfigurationException, IOException {
		IFileWriter writer = null;
		boolean copied = false;
		boolean written = false;
		File file = new File(getConnection().getDatabase());
		String tmpfile = Settings.getInstance().getTempDir() + file.getName() + "_temp" + Instant.now().toEpochMilli();
		try {
			log.info((insert ? "Inserting" : "Updating") + " data in file " + getConnection().getDatabase() + " at line " + skipLines);
			log.debug("Creating temporary file " + tmpfile);

			if (FileLocation.FILESYSTEM.equals(getConnection().getFileConnectionDescriptor().getLocation())) {
				// not renamed: another file system (a mounted directory) would need a copy anyway, and the file is there until it is
				Files.copy(file.toPath(), Path.of(tmpfile), StandardCopyOption.REPLACE_EXISTING);
			} else {
				try (InputStream is = getConnection().getLocation().getInputStream(getConnection().getDatabase(),
						getConnection().getFileConnectionDescriptor().getSslMode(), getConnection().getUser(), getConnection().getPassword());
						OutputStream os = new FileOutputStream(tmpfile);) {
					IOUtils.copy(is, os);
				}
			}

			copied = true;
			writer = getConnection().getWriter(false, bufferSizeInKB);
			writer.setAutoClose(false);
			String encoding = ((FileConnection) getConnection()).getFileEncoding();
			// Write first part of existing file
			int lines = writer.writeFromReader(FileUtil.getBufferedReader(tmpfile, encoding), 1, skipLines);
			// Add empty rows if necessary
			if (lines <= skipLines)
				writer.writeEmptyLines(skipLines - lines + 1);
			// Write data from processor
			writer.write(getProcessor());
			log.info("Lines written to file " + getConnection().getDatabase() + ": " + writer.getLinesOut());
			// Append remaining part of existing file
			if (insert) {
				writer.writeFromReader(FileUtil.getBufferedReader(tmpfile, encoding), skipLines + 1, Integer.MAX_VALUE);
			}
			written = true;
		} finally {
			if (writer != null)
				writer.close();
			if (copied && !written && FileLocation.FILESYSTEM.equals(getConnection().getFileConnectionDescriptor().getLocation())) {
				Files.copy(Path.of(tmpfile), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
				log.info("File " + getConnection().getDatabase() + " has its former content again.");
			} else if (copied && !written) {
				log.error("The former content of " + getConnection().getDatabase() + " is in " + tmpfile + ".");
				return;
			}
			FileUtil.delete(tmpfile);
			log.debug("Deleted temporary file " + tmpfile);
		}
	}

	@Override
	public void executeLoad() {
		IFileWriter writer = null;
		try {
			log.info("Starting File load " + getName());
			// only a file of the file system can be deleted again: other locations aren't asked, a login that may only write is enough
			boolean deleteEmpty = ignoreEmpty && isFileSystem() && !getConnection().exists();
			switch (getMode()) {
			case CREATE: {
				writer = getConnection().getWriter(false, bufferSizeInKB);
				writeFromProcessor(writer, deleteEmpty);
				break;
			}
			case ADD: {
				boolean exists = getConnection().exists();
				if (exists && !isFileSystem()) {
					addToRemoteFile();
				} else {
					writer = getConnection().getWriter(exists, bufferSizeInKB);
					writeFromProcessor(writer, deleteEmpty);
				}
				break;
			}
			case INSERT: {
				if (getConnection().exists())
					writeInExistingFile(true);
				else {
					writer = getConnection().getWriter(false, bufferSizeInKB);
					writeFromProcessor(writer, deleteEmpty);
				}
				break;
			}
			case UPDATE: {
				if (getConnection().exists())
					writeInExistingFile(false);
				else {
					writer = getConnection().getWriter(false, bufferSizeInKB);
					writeFromProcessor(writer, deleteEmpty);
				}
				break;
			}
			default: {
				getContext().fail(log, "Unsupported mode " + getMode().toString() + " in load " + getName() + " of type File.", null);
			}
			}
		} catch (Exception e) {
			getContext().fail(log, "Failed to write to file: " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		} finally {
			if (writer != null)
				writer.close();
		}
		log.info("Finished load " + getName());
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (hasConnection())
			getConnection().test();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			ignoreEmpty = getConfigurator().getIgnoreEmpty();
			skipLines = getConfigurator().getSkipLines();
			IFileConnection conn = getConnection();
			if (!conn.isWriteable()) {
				throw new InitializationException(
						"Connections with location " + conn.getFileConnectionDescriptor().getLocation().toString() + " is not writeable.");
			}
			if (conn.getClass().getSimpleName().equals("HdfsConnection") && skipLines != 0)
				throw new InitializationException("skip line can't be used with Hdfs Connection");
			if (conn.getClass().getSimpleName().equals("HdfsConnection") && !(getMode().equals(Modes.CREATE) || getMode().equals(Modes.ADD)))
				throw new InitializationException("Hdfs Connections can only be used with mode Create or Add.");
			bufferSizeInKB = 1024 * Integer.parseInt(getConfigurator().getParameter("bufferSizeInKB", "0"));
		} catch (Exception e) {
			throw new InitializationException(Errors.describe(e), e);
		}
	}

}
