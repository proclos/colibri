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

import java.nio.file.Path;

import com.proclos.etl.core.config.Settings;

/** The files of the server's data directory by a path that comes from outside: the ETL file API and the Global Files panel. */
public final class DataFiles {

	private DataFiles() {
	}

	/** The data directory, where file connections read and write. */
	public static Path root() {
		return Path.of(Settings.getInstance().getDataDir()).toAbsolutePath().normalize();
	}

	/** The file below the data directory; IllegalArgumentException for a path that is absolute or leaves it. */
	public static Path resolve(String path) {
		return resolve(root(), path);
	}

	static Path resolve(Path root, String path) {
		if (path == null || path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains("\0")) {
			throw new IllegalArgumentException("A path relative to the data directory is required: " + path);
		}
		Path file = root.resolve(path).normalize();
		if (!file.startsWith(root) || file.equals(root)) {
			throw new IllegalArgumentException("The path leaves the data directory: " + path);
		}
		return file;
	}
}
