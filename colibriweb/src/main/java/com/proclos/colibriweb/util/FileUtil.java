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

package com.proclos.colibriweb.util;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class FileUtil {

	public static boolean isRelativ(String filename) {
		if (filename != null) {
			if (isURL(filename))
				return false;
			else {
				File f = new File(filename);
				return !f.isAbsolute();
			}
		}
		return true;
	}

	public static boolean isURL(String filename) {
		try {
			URI.create(filename).toURL();
		} catch (Exception e) {
			return false;
		}
		return true;
	}

	public List<String> getFileList(String directory) throws IOException {
		List<String> result = new ArrayList<String>();
		File folder = new File(directory);
		for (final File fileEntry : folder.listFiles()) {
			if (!fileEntry.isDirectory()) {
				result.add(fileEntry.getName());
			}
		}
		Collections.sort(result);
		return result;
	}

	public static String getProperFileName(String name) {
		return name.replaceAll("[<>:\"/\\\\|?*\\x00-\\x1f#%&{}\\$!'@+=~`\\s]", "_");
	}

}
