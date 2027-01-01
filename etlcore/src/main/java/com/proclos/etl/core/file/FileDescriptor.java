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

package com.proclos.etl.core.file;

import java.text.DecimalFormat;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/** An entry of a file location's listing, the same for every kind of location: a local folder, SFTP, S3, colibri's user files. */
public class FileDescriptor {

	/** What applies to an entry; a location that doesn't know a trait leaves it out. */
	public enum Trait {
		FOLDER, HIDDEN, READABLE, WRITABLE, EXECUTABLE
	}

	private final String name;
	private final String path;
	private final Instant modificationDate;
	private final Long size;
	private final Set<Trait> traits = EnumSet.noneOf(Trait.class);

	/**
	 * @param path
	 *            identifies the entry within its location
	 * @param size
	 *            in bytes, null if unknown
	 */
	public FileDescriptor(String name, String path, Instant modificationDate, Long size, Collection<Trait> traits) {
		this.name = name;
		this.path = path;
		this.modificationDate = modificationDate;
		this.size = size;
		this.traits.addAll(traits);
	}

	/** A file of a location without permissions of its own: whoever may list it may read and write it. */
	public static FileDescriptor ofFile(String name, String path, Instant modificationDate, Long size) {
		return new FileDescriptor(name, path, modificationDate, size, EnumSet.of(Trait.READABLE, Trait.WRITABLE));
	}

	/** A folder of a location that knows folders only as the common beginning of its files' names. */
	public static FileDescriptor ofFolder(String name, String path) {
		return new FileDescriptor(name, path, Instant.EPOCH, 0L, EnumSet.of(Trait.FOLDER, Trait.READABLE, Trait.WRITABLE));
	}

	public boolean is(Trait trait) {
		return traits.contains(trait);
	}

	/** The identifier for lists in the user interface. */
	public String getId() {
		return path;
	}

	public String getPath() {
		return path;
	}

	public String getName() {
		return name;
	}

	public Instant getModificationDate() {
		return modificationDate;
	}

	public Long getSize() {
		return size;
	}

	public String getSizeString() {

		if (size != null) {
			Double ret = 1.0 * size;
			int exp = 0;

			while (ret >= 1024) {
				ret /= 1024;
				exp++;
			}

			String prefix[] = { "B", "kB", "MB", "GB", "TB", "PB", "EB" };
			DecimalFormat df = new DecimalFormat("#,###.00");

			return df.format(ret) + " " + prefix[exp];
		}
		return "0 B";
	}

}
