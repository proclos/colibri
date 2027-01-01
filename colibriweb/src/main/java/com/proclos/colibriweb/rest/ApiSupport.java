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
package com.proclos.colibriweb.rest;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.UserSessionProvider;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.core.Response.Status;

/**
 * What the ETL, OLAP and PAD APIs and the MCP servers need of every request: the caller as a colibri user (the token's
 * roles and groups for this request, never stored: {@link UserSessionProvider#apiUser}), entities by id, and
 * creator/modificator on what they write (the user's row, {@link #managedUser}). One
 * request-scoped subclass per API ({@code EtlRestSupport}, {@code OlapRestSupport}, {@code PadRestSupport}) adds its
 * own checks. The resources are {@code @Transactional}, so the login sync joins the request's transaction and the user
 * stays managed (roles, permissions and every lazy relation a DTO mapping walks can load).
 */
public abstract class ApiSupport {

    @Inject
    protected SecurityIdentity securityIdentity;

    @Inject
    protected EntityManager entityManager;

    @Inject
    protected UserSessionProvider userSessionProvider;

    private ColibriUser user;

    /** Runs before the caller or an entity is looked up: an API that may be switched off checks it here. */
    protected void beforeAccess() {
    }

    public EntityManager em() {
        return entityManager;
    }

    public SecurityIdentity identity() {
        return securityIdentity;
    }

    /** The token's user name, empty without one. */
    public String userName() {
        return securityIdentity != null && securityIdentity.getPrincipal() != null ? securityIdentity.getPrincipal().getName() : "";
    }

    /**
     * The caller, once per request; 401 without a user name. Rights come from the token: roles, groups and the access
     * checks on them ({@code AccessUtil.hasAccess}). The object is not managed: to store the caller on an entity
     * (creator, modificator) use {@link #managedUser()}.
     */
    public ColibriUser currentUser() {
        beforeAccess();
        if (user == null) {
            String username = userName();
            if (username.isBlank()) {
                throw new ApiException(Status.UNAUTHORIZED, "Not authenticated");
            }
            user = userSessionProvider.apiUser(securityIdentity);
        }
        return user;
    }

    /** An entity by id: 400 without an id, 404 when there is none. */
    public <T> T find(Class<T> type, Long id, String label) {
        beforeAccess();
        if (id == null) {
            throw new ApiException(Status.BAD_REQUEST, label + " id is required");
        }
        T entity = entityManager.find(type, id);
        if (entity == null) {
            throw new ApiException(Status.NOT_FOUND, label + " " + id + " not found");
        }
        return entity;
    }

    /**
     * Optimistic locking of a write: when the caller gives the version it read ({@code expected}, from the body's
     * {@code version} or the {@code If-Match} header), the entity must still have it; 409 otherwise, so a change made
     * meanwhile (in the UI, by another call) is not overwritten unnoticed. Without a version the write goes through, as
     * before. The version is the entity's JPA {@code @Version}; every answer of such an entity carries it.
     */
    public static void requireVersion(BaseEntity entity, Integer expected, String label) {
        if (expected != null && !expected.equals(entity.getVersion())) {
            throw new ApiException(Status.CONFLICT, label + " was changed in the meantime: it has version " + entity.getVersion() + ", the request expects "
                    + expected + ". Read it again and repeat the change.");
        }
    }

    /**
     * The version a write expects: the body's {@code version}, else the {@code If-Match} header ({@code "12"},
     * {@code W/"12"} or {@code 12}); null for neither. 400 for an If-Match that is not a version, and when both are given
     * and differ.
     */
    public static Integer expectedVersion(Integer bodyVersion, String ifMatch) {
        Integer header = null;
        if (ifMatch != null && !ifMatch.isBlank() && !"*".equals(ifMatch.trim())) {
            String v = ifMatch.trim().replaceFirst("^W/", "").replace("\"", "");
            try {
                header = Integer.valueOf(v);
            } catch (NumberFormatException e) {
                throw new ApiException(Status.BAD_REQUEST, "If-Match: a version number expected, not " + ifMatch);
            }
        }
        if (bodyVersion != null && header != null && !bodyVersion.equals(header)) {
            throw new ApiException(Status.BAD_REQUEST, "version " + bodyVersion + " and If-Match " + header + " differ");
        }
        return bodyVersion != null ? bodyVersion : header;
    }

    /** The caller's row, managed: for references (creator, modificator, executions), never for rights. */
    public ColibriUser managedUser() {
        return entityManager.find(ColibriUser.class, currentUser().getId());
    }

    /**
     * Whether the user holds a permission ({@code view}, {@code edit}, {@code manage}, {@code admin}) in the scope: the
     * RolePermission rows {@code Security.hasPermission(action)} evaluates for JSF, plus the scope's admin role. The REST
     * APIs check their endpoints with it (each its own scope), since their doors admit every role of the scope but its guest.
     */
    public static boolean hasPermission(ColibriUser user, ColibriScope scope, String action) {
        if (user.hasRole(scope.getAdminRole())) {
            return true;
        }
        for (ColibriRole r : user.getRoles()) {
            for (RolePermission p : r.getPermissions()) {
                if (scope.getName().equals(p.getTarget()) && action.equals(p.getAction())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Creator (if unset) and modificator, as the editors set them. */
    public void stamp(BaseEntity entity) {
        ColibriUser managed = managedUser();
        if (entity.getCreator() == null) {
            entity.setCreator(managed);
        }
        entity.setModificator(managed);
    }
}
