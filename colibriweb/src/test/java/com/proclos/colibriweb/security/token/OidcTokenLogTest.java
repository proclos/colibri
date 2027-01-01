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

package com.proclos.colibriweb.security.token;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class OidcTokenLogTest {

    private static String encode(String s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void showsHeaderAndClaimsButNeverTheSignature() {
        String token = encode("{\"alg\":\"RS256\"}") + "." + encode("{\"sub\":\"f4a1\"}") + ".SIGNATURE";
        String text = OidcTokenLog.describe(token);
        assertTrue(text.contains("{\"alg\":\"RS256\"}"), text);
        assertTrue(text.contains("{\"sub\":\"f4a1\"}"), text);
        assertFalse(text.contains("SIGNATURE"), text);
    }

    @Test
    void neverShowsAnythingElse() {
        assertEquals("none", OidcTokenLog.describe(null));
        assertFalse(OidcTokenLog.describe("opaque-secret").contains("secret"));
        assertFalse(OidcTokenLog.describe("not*base64.not*base64.x").contains("not*base64"));
    }
}
