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

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.jboss.logging.Logger;

import io.quarkus.oidc.AccessTokenCredential;
import io.quarkus.oidc.IdTokenCredential;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Writes what the identity provider delivered at a login to the log, for finding out what a misconfigured Keycloak sends
 * ({@code colibri.security.log-tokens}, off by default). A token is logged as its decoded header and claims, never its
 * signature: the log then holds personal data, but no credential.
 */
public final class OidcTokenLog {

    private static final Logger log = Logger.getLogger(OidcTokenLog.class);

    private OidcTokenLog() {
    }

    public static void log(SecurityIdentity identity) {
        try {
            IdTokenCredential id = identity.getCredential(IdTokenCredential.class);
            AccessTokenCredential access = identity.getCredential(AccessTokenCredential.class);
            String name = identity.getPrincipal() != null ? identity.getPrincipal().getName() : null;
            log.warnf("OIDC login of %s: roles %s", name, identity.getRoles());
            if (id != null) {
                log.warnf("OIDC ID token of %s: %s", name, describe(id.getToken()));
            }
            if (access != null) {
                log.warnf("OIDC access token of %s: %s", name, describe(access.getToken()));
            }
        } catch (RuntimeException e) {
            log.warnf("OIDC token not logged: %s", e.toString()); // a login must not fail over this
        }
    }

    /** The token's decoded header and claims; the signature, the third part, is left out. */
    static String describe(String token) {
        if (token == null) {
            return "none";
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return "not a signed JWT (" + parts.length + " parts, " + token.length() + " characters), not shown";
        }
        try {
            return "header " + decode(parts[0]) + ", claims " + decode(parts[1]);
        } catch (IllegalArgumentException e) {
            return "not decodable (" + token.length() + " characters), not shown";
        }
    }

    private static String decode(String part) {
        return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
    }
}
