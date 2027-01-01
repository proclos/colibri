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

package com.proclos.colibriweb.rest.client;

import java.util.List;

import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.rest.olap.OlapLookup;
import com.proclos.colibriweb.security.token.AccessToken;
import com.proclos.colibriweb.security.token.AccessTokenIdentityProvider;
import com.proclos.colibriweb.security.token.AccessTokenService;
import com.proclos.colibriweb.system.config.ScopeProvider;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.core.Response.Status;

/**
 * Per-request helper of the client API: the caller is the user of the access token (AccessTokenIdentityProvider), as
 * stored in colibri, never synced from a Keycloak token (there is none). The key's scope is checked here.
 */
@RequestScoped
public class ClientApiSupport {

	@Inject
	SecurityIdentity identity;

	@Inject
	EntityManager entityManager;

	@Inject
	ScopeProvider scopeProvider;

	private ColibriUser user;

	public EntityManager em() {
		return entityManager;
	}

	/** The key's user, with roles and groups loaded. */
	public ColibriUser currentUser() {
		if (user == null) {
			Long id = identity == null ? null : identity.getAttribute(AccessTokenIdentityProvider.USER_ID);
			if (id == null) {
				throw new ClientApiException(Status.UNAUTHORIZED, "unauthorized", "Not authenticated with an access token", null);
			}
			user = entityManager.find(ColibriUser.class, id);
			if (user == null) {
				throw new ClientApiException(Status.UNAUTHORIZED, "unauthorized", "Not authenticated with an access token", null);
			}
			user.initialize(2);
		}
		return user;
	}

	public List<String> scopes() {
		List<String> scopes = identity == null ? null : identity.getAttribute(AccessTokenIdentityProvider.SCOPES);
		return scopes == null ? List.of() : scopes;
	}

	public void requireScope(String scope) {
		if (!scopes().contains(scope)) {
			throw ClientApiException.forbidden("The access token lacks the scope " + scope);
		}
	}

	public void requireOlapRead() {
		requireScope(AccessToken.SCOPE_OLAP_READ);
	}

	/** Connections, Views and the rest by name or id, as the key's user may read them in KJUB. */
	public OlapLookup lookup() {
		return new OlapLookup(entityManager, currentUser(), scopeProvider.getScopeByName(AccessTokenService.CLIENT_SCOPE));
	}

	/** A connection of {@link #lookup()}, ready for a read. */
	public Connection connection(String ref) {
		Connection connection = lookup().connection(ref);
		connection.initialize(2); // the managed dimensions' relations, before other threads walk them
		return connection;
	}
}
