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

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Authenticates the client API ({@value #PATH}) by access token: {@code Authorization: Bearer colibri_pat_…}. The
 * path policy selects it by its scheme name {@value #SCHEME} (application.properties), as the other APIs select
 * {@code bearer}; on any other path it does nothing, so the web app's and the APIs' OIDC login are untouched.
 * <ul>
 * <li>Off unless {@value AccessTokenService#ENABLED_PROPERTY} is true: then no key is looked up and the path answers
 * 404, as if there were no client API.</li>
 * <li>HTTPS only: a key over plain HTTP is refused before it is looked up, unless the request comes from the local
 * machine. Behind the TLS-terminating proxy the scheme is the client's, since proxy address forwarding is on.</li>
 * <li>Failed attempts are counted per client address; after {@value #MAX_FAILURES_PER_MINUTE} in a minute the address
 * gets 429 without a lookup. Successful requests are not limited.</li>
 * </ul>
 */
@ApplicationScoped
public class AccessTokenAuthenticationMechanism implements HttpAuthenticationMechanism {

	public static final String PATH = "/api/client";
	/** The name application.properties uses in {@code auth-mechanism}. */
	public static final String SCHEME = "colibri-key";

	static final int MAX_FAILURES_PER_MINUTE = 20;
	private static final String THROTTLED = "colibri.accesstoken.throttled";
	private static final String BEARER = "bearer ";

	@Inject
	AccessTokenService service;

	private final ConcurrentHashMap<String, Window> failures = new ConcurrentHashMap<>();

	private static final class Window {
		final long minute;
		final AtomicInteger count = new AtomicInteger();

		Window(long minute) {
			this.minute = minute;
		}
	}

	@Override
	public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviderManager) {
		String path = context.normalizedPath();
		if (path == null || !(path.equals(PATH) || path.startsWith(PATH + "/")) || !service.isEnabled()) {
			return Uni.createFrom().nullItem();
		}
		String header = context.request().getHeader(HttpHeaderNames.AUTHORIZATION);
		if (header == null || header.length() <= BEARER.length() || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			return Uni.createFrom().nullItem();
		}
		String address = clientAddress(context);
		if (!"https".equalsIgnoreCase(context.request().scheme()) && !isLocal(address)) {
			return Uni.createFrom().failure(new AuthenticationFailedException("Access tokens are accepted over HTTPS only"));
		}
		if (isThrottled(address)) {
			context.put(THROTTLED, Boolean.TRUE);
			return Uni.createFrom().failure(new AuthenticationFailedException("Too many failed attempts"));
		}
		AccessTokenAuthenticationRequest request = new AccessTokenAuthenticationRequest(header.substring(BEARER.length()).trim(), address);
		HttpSecurityUtils.setRoutingContextAttribute(request, context);
		return identityProviderManager.authenticate(request).onFailure(AuthenticationFailedException.class).invoke(() -> countFailure(address));
	}

	@Override
	public Uni<ChallengeData> getChallenge(RoutingContext context) {
		if (!service.isEnabled()) {
			return Uni.createFrom().item(new ChallengeData(HttpResponseStatus.NOT_FOUND.code(), null, null));
		}
		if (Boolean.TRUE.equals(context.get(THROTTLED))) {
			return Uni.createFrom().item(new ChallengeData(HttpResponseStatus.TOO_MANY_REQUESTS.code(), null, null));
		}
		return Uni.createFrom().item(new ChallengeData(HttpResponseStatus.UNAUTHORIZED.code(), HttpHeaderNames.WWW_AUTHENTICATE, "Bearer realm=\"colibri\""));
	}

	@Override
	public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
		return Set.of(AccessTokenAuthenticationRequest.class);
	}

	@Override
	public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
		return Uni.createFrom().item(new HttpCredentialTransport(HttpCredentialTransport.Type.AUTHORIZATION, SCHEME));
	}

	private static String clientAddress(RoutingContext context) {
		return context.request().remoteAddress() != null ? context.request().remoteAddress().hostAddress() : "";
	}

	static boolean isLocal(String address) {
		try {
			return address != null && !address.isEmpty() && InetAddress.getByName(address).isLoopbackAddress();
		} catch (UnknownHostException e) {
			return false;
		}
	}

	private boolean isThrottled(String address) {
		Window w = failures.get(address);
		return w != null && w.minute == currentMinute() && w.count.get() >= MAX_FAILURES_PER_MINUTE;
	}

	private void countFailure(String address) {
		long minute = currentMinute();
		failures.compute(address, (a, w) -> w == null || w.minute != minute ? new Window(minute) : w).count.incrementAndGet();
		if (failures.size() > 10_000) { // addresses of earlier minutes
			failures.entrySet().removeIf(e -> e.getValue().minute != minute);
		}
	}

	private static long currentMinute() {
		return System.currentTimeMillis() / 60_000;
	}
}
