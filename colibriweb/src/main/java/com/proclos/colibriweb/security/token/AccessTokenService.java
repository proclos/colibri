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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.system.config.ColibriScope;

import io.quarkus.arc.Arc;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

/**
 * Access tokens: making, listing and revoking them (the KJUB user settings panel, the admin list) and checking a key
 * on each request of the client API ({@link #authenticate}).
 * <p>
 * Who may hold one: KJUB users, i.e. users with the {@value #CLIENT_SCOPE} scope's user role or above (the roles
 * colibri stored at the last login). A key stops working when it expires, is revoked, or its user is deactivated
 * or no longer a KJUB user.
 * <p>
 * All of it is off unless {@value #ENABLED_PROPERTY} is true: then nobody may hold keys, the account panel and the
 * admin list don't show them, and the client API answers 404 (AccessTokenAuthenticationMechanism).
 */
@ApplicationScoped
public class AccessTokenService {

	private static final Logger LOG = Logger.getLogger(AccessTokenService.class);

	/** The scope whose users may hold keys. */
	public static final String CLIENT_SCOPE = "kjub";
	/** The expiries offered, in days; the longest is the maximum. */
	public static final List<Integer> EXPIRY_DAYS = List.of(30, 90, 365);
	public static final int DEFAULT_EXPIRY_DAYS = 90;
	/** Switches access tokens and the client API on (application.properties); off by default. */
	public static final String ENABLED_PROPERTY = "colibri.client-api.enabled";

	/** lastUsedAt is written at most this often per key, not on every request of a recalculation. */
	private static final Duration LAST_USED_INTERVAL = Duration.ofMinutes(1);

	@Inject
	EntityManager entityManager;

	@Inject
	ScopeProvider scopeProvider;

	@ConfigProperty(name = ENABLED_PROPERTY, defaultValue = "false")
	boolean enabled;

	private final Map<Long, Instant> lastUsedWritten = new ConcurrentHashMap<>();

	/** A key that passed the check, with what the request's identity needs. */
	public record Authenticated(long tokenId, long userId, String username, Set<String> roles, List<String> scopes) {
	}

	/** A new key and its stored record; the key is shown once and not kept. */
	public record Created(AccessToken token, String key) {
	}

	public static AccessTokenService getInstance() {
		return Arc.container().instance(AccessTokenService.class).get();
	}

	/** Whether access tokens and the client API are switched on ({@value #ENABLED_PROPERTY}). */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * Whether the user may hold keys: the feature switched on, the user active and a KJUB user (user role or above, not
	 * only the guest role).
	 */
	public boolean mayHoldTokens(ColibriUser user) {
		if (!enabled || user == null || !user.isEnabled()) {
			return false;
		}
		ColibriScope scope = scopeProvider.getScopeByName(CLIENT_SCOPE);
		if (scope == null || !scope.isEnabled()) {
			return false;
		}
		return user.hasRole(scope.getUserRole()) || user.hasRole(scope.getCustomerAdminRole()) || user.hasRole(scope.getAdminRole());
	}

	@Transactional
	public Created create(ColibriUser user, String name, int expiryDays, List<String> scopes) {
		ColibriUser managed = entityManager.find(ColibriUser.class, user.getId());
		if (!mayHoldTokens(managed)) {
			throw new IllegalArgumentException("Only KJUB users can have access tokens");
		}
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("A name is required");
		}
		if (!EXPIRY_DAYS.contains(expiryDays)) {
			throw new IllegalArgumentException("Expiry must be one of " + EXPIRY_DAYS + " days");
		}
		if (scopes == null || scopes.isEmpty() || !scopes.stream().allMatch(AccessToken.SCOPE_OLAP_READ::equals)) {
			throw new IllegalArgumentException("Scopes must be " + AccessToken.SCOPE_OLAP_READ);
		}
		String key = AccessTokens.generate();
		AccessToken token = new AccessToken();
		token.setUser(managed);
		token.setName(name.trim());
		token.setTokenHash(AccessTokens.hash(key));
		token.setPrefix(AccessTokens.displayPrefix(key));
		token.setScopes(String.join(" ", scopes));
		token.setExpiresAt(Instant.now().plus(Duration.ofDays(expiryDays)));
		entityManager.persist(token);
		LOG.infof("Access token %d (%s) created for %s", token.getId(), token.getPrefix(), managed.getUsername());
		return new Created(token, key);
	}

	/** The user's keys, newest first, revoked ones included. */
	@Transactional
	public List<AccessToken> list(ColibriUser user) {
		return entityManager.createQuery("from AccessToken t where t.user.id = :user order by t.creationDate desc", AccessToken.class)
				.setParameter("user", user.getId()).getResultList();
	}

	/** Every user's keys, for admins, with the user loaded. */
	@Transactional
	public List<AccessToken> listAll() {
		return entityManager.createQuery("from AccessToken t join fetch t.user order by t.creationDate desc", AccessToken.class).getResultList();
	}

	/** Revokes a key of the user (or any key, with {@code admin}); false if there is no such key. */
	@Transactional
	public boolean revoke(long tokenId, ColibriUser by, boolean admin) {
		AccessToken token = entityManager.find(AccessToken.class, tokenId);
		if (token == null || (!admin && !token.getUser().getId().equals(by.getId()))) {
			return false;
		}
		if (token.getRevokedAt() == null) {
			token.setRevokedAt(Instant.now());
			LOG.infof("Access token %d (%s) of %s revoked by %s", token.getId(), token.getPrefix(), token.getUser().getUsername(), by.getUsername());
		}
		return true;
	}

	/**
	 * Checks a key: well-formed, known, valid, its user active and a KJUB user. Returns null otherwise, without saying
	 * why (the caller answers 401 either way). Records the use, at most once a minute per key.
	 */
	@Transactional
	public Authenticated authenticate(String key, String remoteAddress) {
		if (!AccessTokens.isWellFormed(key)) {
			return null;
		}
		List<AccessToken> found = entityManager.createQuery("from AccessToken t join fetch t.user where t.tokenHash = :hash", AccessToken.class)
				.setParameter("hash", AccessTokens.hash(key)).getResultList();
		if (found.isEmpty()) {
			return null;
		}
		AccessToken token = found.get(0);
		ColibriUser user = token.getUser();
		if (!token.isValid() || !mayHoldTokens(user)) {
			return null;
		}
		Instant now = Instant.now();
		Instant written = lastUsedWritten.get(token.getId());
		if (written == null || written.plus(LAST_USED_INTERVAL).isBefore(now)) {
			lastUsedWritten.put(token.getId(), now);
			entityManager.createQuery("update AccessToken t set t.lastUsedAt = :now, t.lastUsedFrom = :from where t.id = :id")
					.setParameter("now", now).setParameter("from", remoteAddress).setParameter("id", token.getId()).executeUpdate();
		}
		Set<String> roles = user.getRoles().stream().map(ColibriRole::getName).collect(Collectors.toSet());
		return new Authenticated(token.getId(), user.getId(), user.getUsername(), roles, token.getScopeList());
	}
}
