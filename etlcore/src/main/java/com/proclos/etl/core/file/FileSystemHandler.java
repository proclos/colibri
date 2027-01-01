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

import com.proclos.etl.core.file.FileDescriptor.Trait;
import java.util.Set;
import java.util.EnumSet;
import java.time.Instant;
import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.FileFilter;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * Handling access to files available on the local file system for different file based connections
 * 
 * @author Andreas Fröhlich
 *
 */
public class FileSystemHandler implements IFileLocation {

	private static final Logger log = LogManager.getLogger(FileSystemHandler.class);

	private class Filter implements FileFilter {

		private Pattern pattern;

		public Filter(String regexp) {
			pattern = Pattern.compile(regexp);
		}

		@Override
		public boolean accept(File pathname) {
			Matcher m = pattern.matcher(pathname.getName());
			boolean accept = ((pathname.isDirectory() || m.find()));
			return accept;
		}
	}

	@Override
	public String convertFilename(SSLModes sslMode, String filename) {
		if (FileUtil.isRelativ(filename)) {
			return FileUtil.convertPath(Settings.getInstance().getDataDir() + "/" + filename);
		} else {
			return filename;
		}
	}

	@Override
	public void test(String filename, boolean warnIfNotExist, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {

		if (FileUtil.isURL(filename)) {
			throw new ComponentRuntimeException("The file " + filename + " is URL but the location is Filesystem.");
		} else {
			if (!(new File(filename).exists())) {
				if (warnIfNotExist) {
					log.warn("File " + filename + " does not exist. If this file is created in a Load, the warning can be ignored.");
				} else {
					throw new ComponentRuntimeException("File does not exist: " + filename);
				}
			}
		}
	}

	@Override
	public boolean exists(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		return new File(filename).exists();
	}

	@Override
	public InputStream getInputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		InputStream s = null;
		if (FileUtil.isURL(filename)) {
			throw new ComponentRuntimeException("The file " + filename + " is URL but the location is Filesystem.");
		} else {
			try {
				s = new File(filename).toURI().toURL().openStream();
			} catch (Exception e) {
				String absolutePath = new File(filename).getAbsolutePath();
				Throwable cause = e;
				while (cause.getCause() != null) {
					cause = cause.getCause();
				}
				if (cause instanceof FileNotFoundException) {
					throw new ComponentRuntimeException("File " + absolutePath + " not found", e);
				} else {
					throw new ComponentRuntimeException("Failed to read file " + absolutePath + ": " + Errors.describe(e), e);
				}
			}

		}
		return s;
	}

	@Override
	public long getResponseLastModified(String urlstring, SSLModes sslMode, String user, String password) {
		File file = new File(urlstring);
		return file.lastModified();
	}

	@Override
	public OutputStream getOutputStream(String filename, SSLModes sslMode, String user, String password) throws ComponentRuntimeException {
		OutputStream s = null;
		if (FileUtil.isURL(filename)) {
			throw new ComponentRuntimeException("The file " + filename + " is URL but the location is Filesystem.");
		} else {
			File f = new File(filename);
			try {
				s = new FileOutputStream(f);
			} catch (FileNotFoundException e) {
				throw new ComponentRuntimeException(e);
			}
		}
		return s;
	}

	@Override
	public void close() throws ComponentRuntimeException {
	}

	@Override
	public boolean isWriteable() {
		return true;
	}

	@Override
	public String getName() {
		return FileLocation.FILESYSTEM.toString();
	}

	private static FileDescriptor describe(File file) {
		Set<Trait> traits = EnumSet.noneOf(Trait.class);
		if (file.isDirectory()) {
			traits.add(Trait.FOLDER);
		}
		if (file.isHidden()) {
			traits.add(Trait.HIDDEN);
		}
		if (file.canRead()) {
			traits.add(Trait.READABLE);
		}
		if (file.canWrite()) {
			traits.add(Trait.WRITABLE);
		}
		if (file.canExecute()) {
			traits.add(Trait.EXECUTABLE);
		}
		return new FileDescriptor(file.getName(), file.getAbsolutePath(), Instant.ofEpochMilli(file.lastModified()), file.length(), traits);
	}

	private List<FileDescriptor> getSubFiles(File dir, String regexp, boolean excludeDir, boolean recursive) throws ComponentRuntimeException {
		List<FileDescriptor> allFiles = new ArrayList<>();
		File[] files = regexp != null ? dir.listFiles(new Filter(regexp)) : dir.listFiles();
		if (files == null) {
			throw new ComponentRuntimeException(dir.isDirectory() ? "Directory can't be read: " + dir : "Not a directory: " + dir);
		}
		Arrays.sort(files, new Comparator<File>() {
			@Override
			public int compare(File f1, File f2) {
				return f1.getName().compareTo(f2.getName());
			}
		});

		for (File file : files) {
			if (file.isFile() || (file.isDirectory() && !excludeDir)) {
				allFiles.add(describe(file));
			}
			if (file.isDirectory() && recursive) {
				allFiles.addAll(getSubFiles(file, regexp, excludeDir, recursive));
			}
		}
		return allFiles;
	}

	@Override
	public List<FileDescriptor> getFiles(String dirname, boolean excludeDir, String regexp, boolean recursive, SSLModes sslMode, String user, String password)
			throws ComponentRuntimeException {
		List<FileDescriptor> files = new ArrayList<>();
		if (FileUtil.isURL(dirname)) {
			throw new ComponentRuntimeException("Directory connection is not possible for URLs");
		}
		File dir = new File(dirname);
		if (dir.exists()) {
			files = getSubFiles(dir, regexp, excludeDir, recursive);
		} else {
			throw new ComponentRuntimeException("Directory does not exist: " + dirname);
		}
		if (files.isEmpty()) {
			log.warn("No matching files for pattern '" + regexp + "' exist in directory " + dirname);
		}
		return files;
	}

	@Override
	public boolean authRequired() {
		return false;
	}

}
