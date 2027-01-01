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

package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;

import org.junit.jupiter.api.Test;

/** Which JDBC drivers TaskController deregisters on shutdown: only those the application itself loaded. */
class TaskControllerDriverOwnershipTest {

    @Test
    void ownsItsLoaderAndDescendantsOnly() throws Exception {
        ClassLoader base = ClassLoader.getPlatformClassLoader(); // outlives the app, like dev mode's base loader
        try (URLClassLoader application = new URLClassLoader(new URL[0], base);
                URLClassLoader child = new URLClassLoader(new URL[0], application)) {
            assertTrue(TaskController.isLoadedBy(application, application));
            assertTrue(TaskController.isLoadedBy(child, application));
            assertFalse(TaskController.isLoadedBy(base, application));
            assertFalse(TaskController.isLoadedBy(null, application)); // bootstrap-loaded
        }
    }
}
