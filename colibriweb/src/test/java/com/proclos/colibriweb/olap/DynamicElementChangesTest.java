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

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A cache entry stamped before a change is stale; one stamped after it isn't; other dimensions are unaffected. */
class DynamicElementChangesTest {

    @Test
    void entriesOlderThanTheLastChangeAreStale() {
        String dim = "test:" + System.nanoTime();
        long before = DynamicElementChanges.now();
        assertFalse(DynamicElementChanges.changedSince(dim, before), "never changed");

        DynamicElementChanges.touch(dim);
        assertTrue(DynamicElementChanges.changedSince(dim, before), "entry built before the change");
        long after = DynamicElementChanges.now();
        assertFalse(DynamicElementChanges.changedSince(dim, after), "entry built after the change");
        assertFalse(DynamicElementChanges.changedSince("other:" + System.nanoTime(), before), "other dimension");
    }
}
