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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.file.FileDescriptor.Trait;
import com.proclos.etl.core.util.Errors;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IFileLocationHolder;
import com.proclos.etl.core.connection.IStreamReadable;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.file.IFileLocation;
import com.proclos.etl.core.source.processor.AliasProcessor;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.StringListProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.SSLUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

public class DirectoryConnection extends Connection implements IStreamReadable, IFileLocationHolder, AutoCloseable {

	private String regexp;
	private boolean recursive = false;
	private static final Logger log = LogManager.getLogger(DirectoryConnection.class);
	private static final DateTimeFormatter dateformat = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm:ss");
	protected IFileLocation location;
	private SSLModes sslMode;

	public enum IncludeFilter {
		files, directories, filesAndDirectories
	}

	public void close() {
		try {
			location.close();
		} catch (Exception e) {
			log.warn("Failed to close location handler: " + Errors.describe(e), Errors.internal(e));
		}
	}

	protected String getDirectory() {
		return super.getDatabase();
	}

	@Override
	public String getDatabase() {
		return location.convertFilename(sslMode, getDirectory());
	}

	public void test() throws ComponentRuntimeException {
		location.getFiles(getDatabase(), true, regexp, recursive, sslMode, getUser(), getPassword());
	}

	public void init() throws InitializationException {
		super.init();
		try {
			sslMode = SSLModes.valueOf(getParameter("ssl", SSLUtil.SSLModes.off.toString()));
			location = FileLocationManager.getHandler(FileLocation.valueOf(getParameter("location", FileLocation.FILESYSTEM.toString()).toUpperCase()),
					getExecutionUserName()); // TODO NPE
			regexp = getParameter("pattern", null);
			recursive = getParameter("recursive", "false").equalsIgnoreCase("true");
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	private IProcessor getFilesWriter(IncludeFilter filter) throws ComponentRuntimeException {
		try (DirectoryConnection _ = this) {
			String header[] = { "Filename", "isDirectory", "lastModified", "Hidden", "canRead", "canWrite", "canExecute", "absolutePath" };
			StringListProcessor p = new StringListProcessor(Arrays.asList(header));
			List<FileDescriptor> files = location.getFiles(getDatabase(), false, regexp, recursive, sslMode, getUser(), getPassword());
			for (FileDescriptor file : files) {
				if (filter.equals(IncludeFilter.filesAndDirectories) || (!file.is(Trait.FOLDER) && filter.equals(IncludeFilter.files))
						|| (file.is(Trait.FOLDER) && filter.equals(IncludeFilter.directories))) {
					List<String> fields = new ArrayList<>();
					fields.add(file.getName());
					fields.add(String.valueOf(file.is(Trait.FOLDER)));
					fields.add(dateformat.format(file.getModificationDate().atZone(ZoneId.systemDefault())));
					fields.add(String.valueOf(file.is(Trait.HIDDEN)));
					fields.add(String.valueOf(file.is(Trait.READABLE)));
					fields.add(String.valueOf(file.is(Trait.WRITABLE)));
					fields.add(String.valueOf(file.is(Trait.EXECUTABLE)));
					fields.add(file.getPath());
					p.addData(fields);
				}
			}
			return initProcessor(p, Facets.OUTPUT);
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to get files for " + getDirectory() + ": " + Errors.describe(e), e);
		}
	}

	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		String selector = properties.getProperty("selector");
		IncludeFilter includeFilter;
		try {
			includeFilter = IncludeFilter.valueOf(selector);
		} catch (IllegalArgumentException e) {
			throw new ComponentRuntimeException("Invalid selector " + selector, e);
		}
		switch (includeFilter) {
		case files:
			return getFilesWriter(IncludeFilter.files);
		case directories:
			return getFilesWriter(IncludeFilter.directories);
		case filesAndDirectories:
			return getFilesWriter(IncludeFilter.filesAndDirectories);
		default:
			return null;
		}
	}

	public MetadataCriteria[] getMetadataCriterias() {
		MetadataCriteria[] crit = new MetadataCriteria[3];
		crit[0] = new MetadataCriteria(IncludeFilter.files.toString());
		crit[1] = new MetadataCriteria(IncludeFilter.directories.toString());
		crit[2] = new MetadataCriteria(IncludeFilter.filesAndDirectories.toString());
		return crit;
	}

	public boolean isWriteable() {
		return false;
	}

	@Override
	public IFileLocation open() throws ComponentRuntimeException {
		return getLocation();
	}

	@Override
	public IFileLocation getLocation() {
		return location;
	}

	@Override
	public IProcessor getProcessor(IAliasMap map, int size, long timeout) throws ComponentRuntimeException {
		Properties properties = new Properties();
		properties.setProperty("selector", IncludeFilter.files.toString());
		IProcessor p = new AliasProcessor(getMetadata(properties), map);
		p.setLastRow(size);
		return initProcessor(p, Facets.OUTPUT);
	}

}
