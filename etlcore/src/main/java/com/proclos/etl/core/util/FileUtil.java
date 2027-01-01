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

package com.proclos.etl.core.util;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UnsupportedEncodingException;
import java.math.BigInteger;
import java.net.URI;

import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ComponentRuntimeException;

import org.apache.logging.log4j.LogManager;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class FileUtil {

	@SuppressWarnings("unused")
	private static final Logger log = LogManager.getLogger(FileUtil.class);

	public static boolean isURL(String filename) {
		try {
			URI.create(filename).toURL();
		} catch (Exception e) {
			return false;
		}
		return true;
	}

	public static boolean isRelativ(String filename) {
		if (filename != null) {
			if (isURL(filename)) {
				return false;
			} else {
				File f = new File(filename);
				return !f.isAbsolute();
			}
		}
		return true;
		// Does not handle Network drives on Windows.
	}

	public static boolean isAbsolute(String filename) {
		return !isRelativ(filename);
	}

	public static boolean fileExists(String path) {
		return new File(path).exists();
	}

	public static String getSimpleFilename(String path) {
		return new File(path).getName();
	}

	public static String convertPath(String path) {
		return path.replace('/', File.separatorChar).replace("\\", File.separator);
	}

	public static void checkNotExcel(String filename) throws ComponentRuntimeException {
		if (filename.endsWith(".xls") || filename.endsWith(".xlsx")) {
			throw new ComponentRuntimeException("File name " + filename
					+ " ends with \".xls\" or \".xlsx\" and is probably an excel file, this should be used in an excel connection instead.");
		}
	}

	static public boolean deleteDirectory(File path) {
		if (path.exists()) {
			File[] files = path.listFiles();
			for (int i = 0; i < files.length; i++) {
				if (files[i].isDirectory()) {
					deleteDirectory(files[i]);
				} else {
					files[i].delete();
				}
			}
		}
		return (path.delete());
	}

	static public boolean deleteInDirectory(File path, String filesExp) {
		if (path.exists()) {
			File[] files = path.listFiles();
			for (int i = 0; i < files.length; i++) {
				if (files[i].getName().matches(filesExp)) {
					if (files[i].isDirectory()) {
						deleteDirectory(files[i]);
					} else {
						files[i].delete();
					}
				}
			}
		}
		return true;
	}

	public static boolean rename(String oldFilename, String newFilename) {
		File file = new File(oldFilename);
		return file.renameTo(new File(newFilename));
	}

	public static boolean delete(String filename) {
		return new File(filename).delete();
	}

	public static BufferedReader getBufferedReader(String filename, String encoding) throws FileNotFoundException, UnsupportedEncodingException {
		return new BufferedReader(new InputStreamReader(new FileInputStream(filename), encoding));
	}

	public static BufferedWriter getBufferredWriter(OutputStream out, String encoding, int bufferSizeInKB)
			throws FileNotFoundException, UnsupportedEncodingException, ComponentRuntimeException {
		BufferedWriter bufferedWriter = null;
		if (bufferSizeInKB != 0) {
			bufferedWriter = new BufferedWriter(new OutputStreamWriter(out, encoding), bufferSizeInKB);
		} else {
			bufferedWriter = new BufferedWriter(new OutputStreamWriter(out, encoding));
		}
		return bufferedWriter;
	}

	public static char convertUniCodeToChar(String delimiterStr) {
		String numberStr = delimiterStr.substring(2);
		return (char) new BigInteger(numberStr, 16).intValue();
	}

	public static boolean fileExistsInSystemPath(String filename) throws IOException {

		String filenameCanonical;
		filenameCanonical = new File(filename).getCanonicalPath();
		String systemPath = System.getenv("PATH");
		if (systemPath == null)
			return false;

		for (String path : systemPath.split(";")) {
			if (new File(path).getCanonicalPath().equals(filenameCanonical)) {
				return true;
			}
		}
		return false;
	}

	/** A new temporary file. The caller deletes it: {@code deleteOnExit} would keep every path in memory until the server stops. */
	public static File getTempFile(String prefix) throws ComponentRuntimeException {
		try {
			return File.createTempFile(prefix.length() < 3 ? prefix + "___" : prefix, "tmp" + System.currentTimeMillis()); // 3 characters at least
		} catch (IOException e) {
			throw new ComponentRuntimeException(e);
		}
	}

}
