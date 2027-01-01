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

package com.proclos.colibriweb.system;

import java.io.Serializable;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.jboss.logging.Logger;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.olap.IGroupAccessible;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.IPortalRole;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.persistence.IPersistable;
import com.proclos.etl.core.source.filter.RegexEvaluator;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.Unremovable;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Inject;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Unremovable
@SessionScoped
@Named("security")
public class Security implements Serializable {

	private static final long serialVersionUID = -4444213423755346376L;

	private static final Logger log = Logger.getLogger(Security.class);
	// ACTIONS...
	public static final String VIEW = "view";
	public static final String EDIT = "edit";
	public static final String MANAGE = "manage";
	public static final String ADMIN = "admin";
	/** Write plan figures into cube views (OLAP planning); the role {@code planner} has it in the KJUB scope. */
	public static final String PLAN = "plan";

	@Inject
	UserSession userProvider;

	@Inject
	ScopeProvider scopeProvider;

	@Inject
	EntityManager entityManager;

	private List<ColibriGroup> groups;

	private List<ColibriGroup> getGroups() {
		if (groups == null) {
			groups = entityManager.createQuery("select g from ColibriGroup g where g.active=true", ColibriGroup.class).getResultList();
			groups.forEach(g -> g.initialize(2));
		}
		return groups;
	}

	/** The groups the entity's group resolver names; resolved only for the portal ({@code portal} false: none). */
	private List<ColibriGroup> getDynamicGroups(IGroupAccessible entity, List<ColibriGroup> allGroups, boolean portal) {
		List<ColibriGroup> dynamicAccessGroups = new java.util.ArrayList<>();
		if (portal) {
			RegexEvaluator eval = new RegexEvaluator(entity.getGroupResolver(), true);
			for (ColibriGroup g : allGroups) {
				if (eval.evaluate(g.getName())) {
					dynamicAccessGroups.add(g);
				}
			}
		}
		return dynamicAccessGroups;
	}

	/** The request is in the portal scope (before 2026-11-12: "a portal role is set on the user", which was per session). */
	private boolean isPortalScope() {
		ColibriScope scope = userProvider.getCurrentScope();
		return scope != null && Integer.valueOf(ScopeProvider.PORTAL).equals(scope.getId());
	}

	public synchronized static Security instance() {
		InstanceHandle<Security> beanHandle = Arc.container().instance(Security.class);
		if (beanHandle.isAvailable()) {
			Security instance = beanHandle.get();
			return instance;
		} else {
			throw new RuntimeException("No Security available");
		}
	}

	public boolean hasGroupAccess(IPortalRole group, IGroupAccessible entity) {
		if (!StringUtils.isAllBlank(entity.getGroupResolver())) {
			List<ColibriGroup> dynamicGroups = getDynamicGroups(entity, getGroups(), true); // a portal group's access
			entity.setDynamicGroups(dynamicGroups);
		}
		return entity.getViewerGroups().contains(group) || entity.getDynamicGroups().contains(group);
	}

	public boolean hasPermission(IPersistable entity, String action, String discriminator) {
		if (entity instanceof IAccessControlled) {
			if (entity instanceof IGroupAccessible) {
				IGroupAccessible ac = (IGroupAccessible) entity;
				if (!StringUtils.isAllBlank(ac.getGroupResolver())) {
					List<ColibriGroup> dynamicGroups = getDynamicGroups(ac, getGroups(), isPortalScope());
					ac.setDynamicGroups(dynamicGroups);
				}
			}
			if (!AccessUtil.hasAccess(userProvider.getCurrentUser(), (IAccessControlled) entity, userProvider.getCurrentScope())) {
				return false;
			}
		}
		if (entity.isReadOnly() && !VIEW.equals(action)) {
			return false;
		}
		return hasPermission(action, discriminator);
	}

	public boolean hasPermission(IPersistable entity, String action) {
		return hasPermission(entity, action, null);
	}

	public boolean hasPermission(String action, String discrimiator) {
		return hasPermission(userProvider.getCurrentScope().getName(), action, discrimiator);
	}

	public boolean hasPermission(String scope, String action, String discrimiator) {
		if (userProvider.getCurrentUser() == null) {
			return false;
		}
		for (ColibriRole r : userProvider.getCurrentUser().getRoles()) {
			for (RolePermission p : r.getPermissions()) {
				if (p.getTarget().equals(scope) && p.getAction().equals(action) && (discrimiator == null || discrimiator.equals(p.getDiscriminator()))) {
					return true;
				}
			}
		}
		return false;
	}

	public boolean hasPermission(String action) {
		return hasPermission(action, null);
	}

	public boolean hasAdminPermission() {
		return hasPermission(ADMIN);
	}

	public boolean hasManagePermission() {
		return hasPermission(MANAGE);
	}

	/**
	 * View action of an editor page, to run before the entity is loaded (<code>immediate</code>): a user without the edit
	 * permission of the scope (KJUB: the role reporter) is sent to the read-only report page of the same entity.
	 */
	public void reportWithoutEdit(String scopeName, String reportPage) {
		if (hasPermission(scopeName, EDIT, null)) {
			return;
		}
		checkNavigation(scopeName, VIEW);
		String id = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("id");
		Redirect.redirect(id != null && id.matches("\\d+") ? reportPage + "?id=" + id : userProvider.getLandingPage());
	}

	public boolean hasEditPermission() {
		return hasPermission(EDIT);
	}

	public boolean hasViewPermission() {
		return hasPermission(VIEW) || userProvider.getCurrentUser().hasRoleForScope(userProvider.getCurrentScope());
	}

	public boolean hasAdminMenuPermission() {
		return hasAdminPermission() || (!userProvider.getCurrentScope().isDefault() && hasManagePermission());
	}

	public boolean checkRestriction(IPersistable entity, String action) throws UnauthorizedException {
		if (!hasPermission(entity, action)) {
			throw refused(action, entity);
		}
		return true;
	}

	public boolean checkRestriction(String action) throws UnauthorizedException {
		if (!hasPermission(action)) {
			throw refused(action, null);
		}
		return true;
	}

	public boolean checkNavigation(String scopeName, String action) {
		if (!hasPermission(scopeName, action, null)) {
			throw refused(action + " in " + scopeName, null);
		}
		return true;
	}

	/** A refusal, logged: the error page ("not authorized") does not say which check refused whom */
	private UnauthorizedException refused(String action, IPersistable entity) {
		ColibriScope scope = userProvider.getCurrentScope();
		log.warnf("Not authorized: %s for %s (scope %s%s)", action, userProvider.getCurrentUser() != null ? userProvider.getCurrentUser().getUsername() : "no user",
				scope != null ? scope.getName() : "none", entity != null ? ", " + entity.getClass().getSimpleName() + " " + entity.getId() : "");
		return new UnauthorizedException("Not authorized: " + action);
	}

}
