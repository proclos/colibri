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

import java.io.Serializable;
import java.util.List;

import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;

import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * Every user's access tokens in the administration (adminEditor.xhtml, KJUB and ETL), with revoke: for a lost
 * computer or a user who leaves. For the ETL admin and the KJUB admin role.
 */
@Named("accessTokenAdmin")
@ViewScoped
public class AccessTokenAdmin implements Serializable {

	private static final long serialVersionUID = 1L;
	private static final String ETL_ADMIN_ROLE = "etladmin";

	@Inject
	AccessTokenService service;

	@Inject
	UserSession userSession;

	@Inject
	ScopeProvider scopeProvider;

	private List<AccessToken> tokens;

	public boolean isAvailable() {
		ColibriUser user = userSession.getCurrentUser();
		if (user == null || !service.isEnabled()) {
			return false;
		}
		ColibriScope kjub = scopeProvider.getScopeByName(AccessTokenService.CLIENT_SCOPE);
		return user.hasRole(ETL_ADMIN_ROLE) || (kjub != null && user.hasRole(kjub.getAdminRole()));
	}

	public List<AccessToken> getTokens() {
		if (tokens == null) {
			tokens = isAvailable() ? service.listAll() : List.of();
		}
		return tokens;
	}

	public void revoke(AccessToken token) {
		if (isAvailable()) {
			service.revoke(token.getId(), userSession.getCurrentUser(), true);
		}
		tokens = null;
	}

	public String state(AccessToken token) {
		return token.isRevoked() ? "revoked" : token.isExpired() ? "expired" : "valid";
	}
}
