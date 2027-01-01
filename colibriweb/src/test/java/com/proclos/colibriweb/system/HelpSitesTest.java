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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** A scope's help site is open where the scope is enabled, read as the modules read colibri.scopes.enabled. */
class HelpSitesTest {

    @Test
    void scopeEnabled() {
        assertTrue(HelpSites.isEnabled("etl,kjub,pad,portal", "pad"));
        assertTrue(HelpSites.isEnabled("etl, PAD", "pad"));
        assertFalse(HelpSites.isEnabled("etl,kjub,portal", "pad"));
        assertFalse(HelpSites.isEnabled("padding", "pad"));
    }

    @Test
    void emptySettingEnablesEveryScope() {
        assertTrue(HelpSites.isEnabled("", "pad"));
        assertTrue(HelpSites.isEnabled(null, "pad"));
    }

    /** A private part names its sites as folder:scope. */
    @Test
    void sitesFromTheSetting() {
        assertEquals(Map.of("x-help", "x"), HelpSites.sites(List.of("x-help:X")));
        assertTrue(HelpSites.sites(List.of()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> HelpSites.sites(List.of("x-help")));
    }
}
