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

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.user.ColibriUser;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A personal access token (API key) of a user, for clients of the client API (/api/client). The key itself is shown
 * once when it is made and never stored, only its hash ({@link AccessTokens}). A key acts as its user, with the
 * user's groups and the roles colibri stored at the user's last login.
 */
@Entity
@Table(name = "accesstoken", indexes = { @Index(name = "accesstoken_tokenhash_key", columnList = "tokenHash", unique = true) })
public class AccessToken extends BaseEntity {

	private static final long serialVersionUID = 1L;

	/** Read OLAP data through the client API. */
	public static final String SCOPE_OLAP_READ = "olap:read";

	@ManyToOne(fetch = FetchType.LAZY)
	private ColibriUser user;
	private String name;
	@Column(length = 64, nullable = false)
	private String tokenHash;
	@Column(length = 16)
	private String prefix;
	/** The scopes, separated by spaces. */
	private String scopes;
	private Instant expiresAt;
	private Instant lastUsedAt;
	@Column(length = 64)
	private String lastUsedFrom;
	private Instant revokedAt;

	public ColibriUser getUser() {
		return user;
	}

	public void setUser(ColibriUser user) {
		this.user = user;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getLabel() {
		return name;
	}

	public String getTokenHash() {
		return tokenHash;
	}

	public void setTokenHash(String tokenHash) {
		this.tokenHash = tokenHash;
	}

	public String getPrefix() {
		return prefix;
	}

	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}

	public String getScopes() {
		return scopes;
	}

	public void setScopes(String scopes) {
		this.scopes = scopes;
	}

	@Transient
	public List<String> getScopeList() {
		return scopes == null || scopes.isBlank() ? List.of() : Arrays.asList(scopes.trim().split("\\s+"));
	}

	public boolean hasScope(String scope) {
		return getScopeList().contains(scope);
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public void setExpiresAt(Instant expiresAt) {
		this.expiresAt = expiresAt;
	}

	public Instant getLastUsedAt() {
		return lastUsedAt;
	}

	public void setLastUsedAt(Instant lastUsedAt) {
		this.lastUsedAt = lastUsedAt;
	}

	public String getLastUsedFrom() {
		return lastUsedFrom;
	}

	public void setLastUsedFrom(String lastUsedFrom) {
		this.lastUsedFrom = lastUsedFrom;
	}

	public Instant getRevokedAt() {
		return revokedAt;
	}

	public void setRevokedAt(Instant revokedAt) {
		this.revokedAt = revokedAt;
	}

	@Transient
	public boolean isExpired() {
		return expiresAt != null && !expiresAt.isAfter(Instant.now());
	}

	@Transient
	public boolean isRevoked() {
		return revokedAt != null;
	}

	/** Usable: not revoked, not expired. Whether its user may still use it is checked separately. */
	@Transient
	public boolean isValid() {
		return !isRevoked() && !isExpired();
	}

	@Override
	public void initialize(int level) {
	}
}
