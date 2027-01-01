package com.proclos.colibriweb.system;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.proclos.colibriweb.entity.BaseEntity;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.tags.StarterFavorites;
import com.proclos.colibriweb.security.token.OidcTokenLog;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;

import io.quarkus.arc.Unremovable;
import io.quarkus.oidc.runtime.OidcJwtCallerPrincipal;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Unremovable
@Named("userSessionProvider")
@ApplicationScoped
public class UserSessionProvider {

    private static final Logger log = LogManager.getLogger(UserSessionProvider.class);

    private static final Set<String> NOGROUPS = new HashSet<>(Arrays.asList("uma_authorization", "default-roles-oidc-auth-test", "offline_access"));

    @Inject
    private EntityManager entityManager;

    @Inject
    private ScopeProvider scopeProvider;

    @ConfigProperty(name = "colibri.security.log-tokens", defaultValue = "false")
    boolean logTokens;

    private Set<String> ensureEffectiveRole(SecurityIdentity identity, String... roles) {
        Set<String> addRoles = new HashSet<>();
        for (String r : roles) {
            if (!StringUtils.isAllBlank(r)) {
                if (!identity.hasRole(r)) {
                    addRoles.add(r);
                }
            }
        }
        return addRoles;
    }

    /** The token's roles with those they include. Only the token counts: the flag {@code adminUser} names the user scheduled runs belong to. */
    Set<String> effectiveRoles(SecurityIdentity identity) {
        Set<String> baseRoles = identity.getRoles();
        Set<String> roles = new HashSet<>(baseRoles);
        if (identity != null) {
            for (ColibriScope scope : scopeProvider.getAvailableScopes()) {
                if (baseRoles.contains(scope.getAdminRole())) {
                    roles.addAll(ensureEffectiveRole(identity, scope.getAdminRole(), scope.getCustomerAdminRole(), scope.getUserRole(), scope.getGuestRole()));
                } else if (baseRoles.contains(scope.getCustomerAdminRole())) {
                    roles.addAll(ensureEffectiveRole(identity, scope.getUserRole(), scope.getGuestRole()));
                } else if (baseRoles.contains(scope.getUserRole())) {
                    roles.addAll(ensureEffectiveRole(identity, scope.getGuestRole()));
                }
            }
        }
        return roles;
    }

    /**
     * Activates a deactivated user again whose web login is valid here: its token holds a role of an enabled scope. Only the
     * web login does this ({@link #syncUser}); API, MCP and access token calls never do. Without such a role the user stays deactivated.
     */
    void reactivate(ColibriUser user, SecurityIdentity identity) {
        if (!Boolean.FALSE.equals(user.getActive())) {
            return;
        }
        Set<String> token = identity.getRoles();
        boolean valid = scopeProvider.getAvailableScopes().stream()
                .flatMap(s -> Stream.of(s.getAdminRole(), s.getCustomerAdminRole(), s.getUserRole(), s.getGuestRole()))
                .anyMatch(r -> !StringUtils.isBlank(r) && token.contains(r));
        if (valid) {
            user.setActive(true);
            log.info("User {} was deactivated: active again by a web login", user.getUsername());
        }
    }

    /** The roles an identity has here: its own with those they include; none for a deactivated user. */
    Set<String> rolesOf(ColibriUser user, SecurityIdentity identity) {
        if (Boolean.FALSE.equals(user.getActive())) {
            log.warn("User {} is deactivated: no roles", user.getUsername());
            return Set.of();
        }
        return effectiveRoles(identity);
    }

    private ColibriUser createUser(SecurityIdentity identity) {
        String username = identity.getPrincipal() != null ? identity.getPrincipal().getName() : null;
        if (StringUtils.isBlank(username)) {
            throw new IllegalStateException("Cannot create a user without a username");
        }
        ColibriUser dbUser = new ColibriUser();
        dbUser.setUsername(username);
        dbUser.setEnabled(true);
        dbUser.setUpdateUsers(false); // set no creator/modificator
        entityManager.persist(dbUser);
        entityManager.flush();
        return dbUser;
    }

    private void synRoles(Set<String> roles, ColibriUser user) {
        List<ColibriRole> target = new ArrayList<>();
        for (String role : roles) {
            // ColibriRole r = entityManager.createQuery("from ColibriRole where name =
            // :name",ColibriRole.class).setParameter("name", role).getSingleResult();
            ColibriRole r = ColibriRole.find("name", role).firstResult();
            if (r != null) {
                target.add(r);
            }
        }
        replaceIfChanged(user.getRoles(), target);
    }

    private void syncGroups(Set<String> groups, ColibriUser user) {
        List<ColibriGroup> target = new ArrayList<>();
        for (String group : groups) {
            if (!NOGROUPS.contains(group)) {
                // ColibriGroup g = entityManager.createQuery("from ColibriGroup where name =
                // :name",ColibriGroup.class).setParameter("name", group).getSingleResult();
                ColibriGroup g = ColibriGroup.find("name", group).firstResult();
                if (g == null) {
                    g = new ColibriGroup();
                    g.setName(group);
                    g.setLabel(group);
                    entityManager.persist(g);
                    entityManager.flush();
                }
                if (g != null && g.getActive()) {
                    target.add(g);
                }
            }
        }
        replaceIfChanged(user.getGroups(), target);
    }

    /**
     * Touches the collection only when its content really differs. Roles/groups are bags: clearing
     * and re-adding marks them dirty, and Hibernate then deletes and re-inserts every join row --
     * on every sync, i.e. on every REST request.
     */
    private static <T extends BaseEntity> void replaceIfChanged(List<T> current, List<T> target) {
        Set<Long> currentIds = current.stream().map(BaseEntity::getId).collect(Collectors.toSet());
        Set<Long> targetIds = target.stream().map(BaseEntity::getId).collect(Collectors.toSet());
        if (!currentIds.equals(targetIds) || current.size() != target.size()) {
            current.clear();
            current.addAll(target);
        }
    }

    /**
     * The caller of an API or MCP request (ETL, OLAP and PAD APIs, /mcp; plan ai-mcp-integration §5, 2026-11-28).
     * Only the web login syncs a user's groups and roles into the database ({@link #syncUser}); an API or MCP token,
     * often from another Keycloak realm (the API realm), must not overwrite what the web login stored under the same
     * name. So: the user's row by name, created with the token's profile only when missing (creator, modificator,
     * history and execution logs refer to it), and returned is a copy that is never persisted, with the row's id,
     * version, name and profile and the token's effective roles and groups (existing active groups the token names;
     * unknown names are logged, not created). Rights checks read that copy ({@link ColibriUser#isInAnyGroup}); what a
     * request stores as creator or modificator is the row ({@code ApiSupport.managedUser}). Until 2026-11-30 every API
     * call synced the token into the row as a login does.
     */
    @Transactional
    public ColibriUser apiUser(SecurityIdentity identity) {
        if (logTokens) {
            OidcTokenLog.log(identity);
        }
        String username = identity.getPrincipal() != null ? identity.getPrincipal().getName() : null;
        if (StringUtils.isBlank(username)) {
            throw new IllegalStateException("Cannot identify a caller without a username");
        }
        OidcJwtCallerPrincipal principal = identity.getPrincipal(OidcJwtCallerPrincipal.class);
        ColibriUser row = ColibriUser.findByUsername(entityManager, username);
        if (row == null) {
            row = createUser(identity);
            if (principal != null) {
                applyProfile(principal, row);
            }
            entityManager.flush();
        }
        ColibriUser user = new ColibriUser(); // never persisted: the request's view of the caller
        user.setId(row.getId());
        user.setVersion(row.getVersion());
        user.setUsername(row.getUsername());
        user.setTitle(row.getTitle());
        user.setFirstname(row.getFirstname());
        user.setLastname(row.getLastname());
        user.setEmail(row.getEmail());
        user.setJobtitle(row.getJobtitle());
        user.setActive(row.getActive());
        user.setEnabled(row.isEnabled());
        user.setAdminUser(row.getAdminUser());
        if (principal != null) {
            user.getGroups().addAll(tokenGroups(principal.getGroups(), username));
        }
        for (String role : rolesOf(row, identity)) {
            ColibriRole r = ColibriRole.find("name", role).firstResult();
            if (r != null) {
                user.getRoles().add(r);
            }
        }
        user.initialize(2);
        return user;
    }

    /** The existing active groups a token names; names without a group are logged, not created (that is the web login's). */
    private List<ColibriGroup> tokenGroups(Set<String> names, String username) {
        List<ColibriGroup> result = new ArrayList<>();
        if (names == null) {
            return result;
        }
        for (String name : names) {
            if (NOGROUPS.contains(name)) {
                continue;
            }
            ColibriGroup g = ColibriGroup.find("name", name).firstResult();
            if (g == null) {
                log.info("API/MCP caller {}: the token's group {} does not exist here, ignored", username, name);
            } else if (Boolean.TRUE.equals(g.getActive())) {
                result.add(g);
            }
        }
        return result;
    }

    private static void applyProfile(OidcJwtCallerPrincipal principal, ColibriUser user) {
        // a token without these claims says nothing about them (a client without the scope profile or email)
        String email = principal.getClaim("email");
        String givenName = principal.getClaim("given_name");
        String familyName = principal.getClaim("family_name");
        if (email != null) {
            user.setEmail(email);
        }
        if (givenName != null) {
            user.setFirstname(givenName);
        }
        if (familyName != null) {
            user.setLastname(familyName);
        }
    }

    /**
     * Brings the user's profile, groups and effective roles in line with the identity. Writes only
     * what actually changed. The returned user is managed when the caller runs a transaction, and
     * fully initialized ({@code initialize(2)}) either way, so a caller without a transaction still
     * gets a usable (detached) user instead of one whose lazy roles/permissions throw.
     */
    @Transactional
    public ColibriUser syncUser(ColibriUser dbUser, SecurityIdentity identity) {
        if (logTokens) {
            OidcTokenLog.log(identity);
        }
        if (dbUser == null) {
            dbUser = createUser(identity);
        } else if (!entityManager.contains(dbUser)) {
            // loaded by the caller outside this transaction: changes to that copy would never be flushed
            ColibriUser managed = entityManager.find(ColibriUser.class, dbUser.getId());
            dbUser = managed != null ? managed : createUser(identity);
        }
        OidcJwtCallerPrincipal oicdPrincipal = identity.getPrincipal(OidcJwtCallerPrincipal.class);
        if (oicdPrincipal != null) {
            Set<String> groups = oicdPrincipal.getGroups();
            String givenName = oicdPrincipal.getClaim("given_name");
            String familiyName = oicdPrincipal.getClaim("family_name");
            String email = oicdPrincipal.getClaim("email");
            // a token without these claims says nothing about them (a client without the scope profile or email)
            if (email != null) {
                dbUser.setEmail(email);
            }
            if (givenName != null) {
                dbUser.setFirstname(givenName);
            }
            if (familiyName != null) {
                dbUser.setLastname(familiyName);
            }
            syncGroups(groups, dbUser);
        }
        reactivate(dbUser, identity);
        Set<String> roles = rolesOf(dbUser, identity);
        synRoles(roles, dbUser);
        int starters = StarterFavorites.giveOnce(entityManager, dbUser);
        if (starters > 0) {
            log.info("User {}: {} starter favourites at the first web login (tag '{}')", dbUser.getUsername(), starters, StarterFavorites.TAG);
        }
        entityManager.flush();
        dbUser.initialize(2);
        return dbUser;
    }

}
