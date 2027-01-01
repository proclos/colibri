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

package com.proclos.colibriweb.entity.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

/**
 * A user backup is restored by matching the username. Without it in the XML every restore created each user
 * anew, with no username.
 */
class ColibriUserTransferTest {

    @Test
    void usernameSurvivesExportAndImport() throws Exception {
        ColibriUser user = new ColibriUser();
        user.setUsername("jdoe");
        user.setFirstname("Jane");
        user.setLastname("Doe");
        user.setActive(true);

        Element xml = user.toXml();
        assertEquals("jdoe", xml.getAttributeValue("username"));

        ColibriUser restored = new ColibriUser();
        restored.fromXml(xml, null); // no roles or groups: the entity manager is not touched
        assertEquals("jdoe", restored.getUsername());
        assertEquals("Jane Doe", restored.getCompleteName());
    }
}
