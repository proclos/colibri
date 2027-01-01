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

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Turns a checked access token into the request's identity: the user's name and stored roles, and as attributes the
 * key's id ({@value #TOKEN_ID}), its scopes ({@value #SCOPES}) and the user's id ({@value #USER_ID}). The lookup
 * runs on a worker thread (database).
 */
@ApplicationScoped
public class AccessTokenIdentityProvider implements IdentityProvider<AccessTokenAuthenticationRequest> {

	public static final String TOKEN_ID = "colibri.accesstoken.id";
	public static final String SCOPES = "colibri.accesstoken.scopes";
	public static final String USER_ID = "colibri.user.id";

	@Inject
	AccessTokenService service;

	@Override
	public Class<AccessTokenAuthenticationRequest> getRequestType() {
		return AccessTokenAuthenticationRequest.class;
	}

	@Override
	public Uni<SecurityIdentity> authenticate(AccessTokenAuthenticationRequest request, AuthenticationRequestContext context) {
		return context.runBlocking(() -> {
			AccessTokenService.Authenticated a = service.authenticate(request.getKey(), request.getRemoteAddress());
			if (a == null) {
				throw new AuthenticationFailedException("Access token not accepted");
			}
			return QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal(a.username())).addRoles(a.roles())
					.addAttribute(TOKEN_ID, a.tokenId()).addAttribute(SCOPES, a.scopes()).addAttribute(USER_ID, a.userId()).build();
		});
	}
}
