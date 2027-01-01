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

import com.proclos.etl.core.util.Errors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.util.SSLUtil.SSLModes;

/**
 * Manager class for {@link IFileLocation FileLocations}
 * 
 * @author Andreas Fröhlich/
 * @author Kais Haddadin
 *
 */
public class FileLocationManager {

	private static final Logger log = LogManager.getLogger(FileLocationManager.class);

	public static IFileLocation fileSystemHandler = new FileSystemHandler();
	public static IFileLocation urlHandler = new URLHandler();
	public static Map<FileLocation, IFileLocationProvider> providerMap = new HashMap<>();

	public static IFileLocationProvider getProvider(FileLocation key) {
		return providerMap.get(key);
	}

	public static void setProvider(FileLocation key, IFileLocationProvider provider) {
		providerMap.put(key, provider);
	}

	public static IFileLocation getHandler(FileLocation location, String username) throws RuntimeException {
		switch (location) {
		case FILESYSTEM: {
			return fileSystemHandler;
		}
		case URL: {
			return urlHandler;
		}
		default: {
			IFileLocationProvider provider = providerMap.get(location);
			if (provider == null) {
				throw new RuntimeException(location.toString() + " location not supported in this setup");
			}
			return provider.provide(username);
		}
		}
	}

	public static List<String> getFileList(FileLocation loc, String username) {
		List<FileDescriptor> descriptors = getFileDescriptorList(loc, username);
		if (descriptors != null) {
			return descriptors.stream().map(d -> d.getName()).collect(Collectors.toList());
		}
		return null;
	}

	public static List<FileDescriptor> getFileDescriptorList(FileLocation loc, String username) {
		if (loc == null)
			return null;
		try (IFileLocation handler = getHandler(loc, username)) {
			if (!handler.authRequired()) { // we want value help here. no auth credentials available
				List<FileDescriptor> descriptors = handler.getFiles(handler.convertFilename(SSLModes.trust, "."), true, null, false,
						SSLModes.trust, null, null);
				return descriptors;
			}
		} catch (Exception e) {
			log.warn("Files not listed: " + Errors.describe(e), e);
		}
		return null;

	}

}
