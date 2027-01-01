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

import io.quarkus.security.identity.request.BaseAuthenticationRequest;

/** An access token from the Authorization header, with the client's address (recorded as the key's last use). */
public class AccessTokenAuthenticationRequest extends BaseAuthenticationRequest {

	private final String key;
	private final String remoteAddress;

	public AccessTokenAuthenticationRequest(String key, String remoteAddress) {
		this.key = key;
		this.remoteAddress = remoteAddress;
	}

	public String getKey() {
		return key;
	}

	public String getRemoteAddress() {
		return remoteAddress;
	}

	@Override
	public String toString() {
		return "AccessTokenAuthenticationRequest[" + AccessTokens.mask(key) + "]";
	}
}
