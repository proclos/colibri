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

package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.proclos.joc.IDatabase;

/**
 * The OLAP API's unload refuses a database that is probably being written (an ETL load): unsaved changes and a write in the last
 * 60 s. Saved databases, older writes and a forced unload go through.
 */
class OlapDatabasesTest {

    private static IDatabase database(boolean dirty, Instant lastWrite) {
        return (IDatabase) Proxy.newProxyInstance(IDatabase.class.getClassLoader(), new Class<?>[] { IDatabase.class }, (proxy, method, args) -> switch (method.getName()) {
            case "isDirty" -> dirty;
            case "getLastModified" -> lastWrite;
            case "getName" -> "Db";
            default -> null;
        });
    }

    @Test
    void aDatabaseWrittenSecondsAgoAndNotSavedIsRefused() {
        String why = OlapDatabases.refusal(database(true, Instant.now().minusSeconds(5)), false);
        assertNotNull(why);
        assertTrue(why.contains("force=true"), why);
    }

    @Test
    void savedOlderOrForcedUnloadsGoThrough() {
        assertNull(OlapDatabases.refusal(database(false, Instant.now()), false), "no unsaved changes");
        assertNull(OlapDatabases.refusal(database(true, Instant.now().minus(OlapDatabases.WRITING).minusSeconds(1)), false), "written long ago");
        assertNull(OlapDatabases.refusal(database(true, Instant.now()), true), "forced");
        assertNull(OlapDatabases.refusal(database(true, null), false), "time unknown");
    }
}
