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

package com.proclos.etl.core.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The registry is read as a whole or not at all: with a broken file, its types would be missing in every project. */
class ComponentRegistryTest {

	private static final String GOOD = "<components xmlns=\"http://schemas.proclos.com/component\"><functions><component name=\"%s\" class=\"x.Y\"/></functions></components>";

	@TempDir
	Path directory;

	private void registry(String path, String content) throws Exception {
		Path file = directory.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

	/** A class loader with classes of its own, so with a factory of its own, that finds the registries of the directory. */
	private URLClassLoader loader() throws Exception {
		List<URL> urls = new ArrayList<>(List.of(directory.toUri().toURL()));
		for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
			urls.add(Path.of(entry).toUri().toURL());
		}
		return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
	}

	private static Object factory(URLClassLoader loader) throws Exception {
		return loader.loadClass(ComponentFactory.class.getName()).getMethod("getInstance").invoke(null);
	}

	private void assertRefused(String... parts) throws Exception {
		try (URLClassLoader loader = loader()) {
			for (int i = 0; i < 2; i++) { // no half-filled factory is kept for the second call
				Throwable e = assertThrows(InvocationTargetException.class, () -> factory(loader)).getCause();
				assertEquals(IllegalStateException.class, e.getClass());
				for (String part : parts) {
					assertTrue(e.getMessage().contains(part), e.getMessage());
				}
			}
		}
	}

	@Test
	void allRegistriesAreRead() throws Exception {
		registry("META-INF/resources/WEB-INF/config/a/component.xml", GOOD.formatted("A"));
		registry("META-INF/resources/WEB-INF/config/b/component.xml", GOOD.formatted("B"));
		registry("META-INF/com.proclos.etl/component.xml", GOOD.formatted("C"));
		try (URLClassLoader loader = loader()) {
			Object factory = factory(loader);
			for (String name : List.of("A", "B", "C")) {
				assertNotNull(factory.getClass().getMethod("getComponentDescriptor", String.class, String.class).invoke(factory, name, ITypes.Functions), name);
			}
		}
	}

	@Test
	void aRegistryThatIsNotWellFormedIsRefused() throws Exception {
		registry("META-INF/resources/WEB-INF/config/a/component.xml", "<components");
		registry("META-INF/resources/WEB-INF/config/b/component.xml", GOOD.formatted("B"));
		assertRefused("config/a/component.xml", "line 1");
	}

	@Test
	void aRegistryAgainstTheSchemaIsRefused() throws Exception {
		registry("META-INF/com.proclos.etl/component.xml", GOOD.formatted("C").replace("class=\"x.Y\"", ""));
		assertRefused("com.proclos.etl/component.xml", "class");
	}
}
