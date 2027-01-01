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

import com.proclos.etl.core.file.FileDescriptor.Trait;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.Map;
import java.util.List;
import java.time.Instant;
import java.nio.file.attribute.FileTime;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.proclos.etl.core.component.ComponentRuntimeException;

class LocalFilesTest {

	@Test
	void aFileGivenAsDirectory(@TempDir Path dir) throws Exception {
		Path file = Files.writeString(dir.resolve("data.csv"), "x");
		FileSystemHandler handler = new FileSystemHandler();
		assertEquals(1, handler.getFiles(dir.toString(), true, null, false, null, null, null).size());
		ComponentRuntimeException e = assertThrows(ComponentRuntimeException.class,
				() -> handler.getFiles(file.toString(), true, null, false, null, null, null));
		assertTrue(e.getMessage().contains("Not a directory"), e.getMessage());
	}

	@Test
	void whatAListingTells(@TempDir Path dir) throws Exception {
		Path file = Files.writeString(dir.resolve("data.csv"), "abc");
		Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2026-12-31T10:00:00Z")));
		Files.createDirectory(dir.resolve("sub"));
		Files.writeString(dir.resolve(".secret"), "");
		List<FileDescriptor> listing = new FileSystemHandler().getFiles(dir.toString(), false, null, false, null, null, null);
		Map<String, FileDescriptor> entries = listing.stream().collect(Collectors.toMap(FileDescriptor::getName, d -> d));
		assertEquals(Set.of("data.csv", "sub", ".secret"), entries.keySet());
		FileDescriptor data = entries.get("data.csv");
		assertEquals(3L, data.getSize());
		assertEquals(Instant.parse("2026-12-31T10:00:00Z"), data.getModificationDate());
		assertEquals(file.toFile().getAbsolutePath(), data.getPath());
		assertTrue(data.is(Trait.READABLE) && data.is(Trait.WRITABLE));
		assertFalse(data.is(Trait.FOLDER) || data.is(Trait.HIDDEN) || data.is(Trait.EXECUTABLE));
		assertTrue(entries.get("sub").is(Trait.FOLDER));
		assertTrue(entries.get(".secret").is(Trait.HIDDEN));
	}

	@Test
	void sizesOfAnyLength() {
		long size = 5;
		for (String unit : new String[] { "B", "kB", "MB", "GB", "TB", "PB" }) {
			String text = FileDescriptor.ofFile("n", "p", Instant.EPOCH, size).getSizeString();
			assertTrue(text.startsWith("5") && text.endsWith(" " + unit), text);
			size *= 1024;
		}
	}
}
