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

package com.proclos.colibriweb.util;

import com.proclos.colibriweb.IAccessControlled;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.system.config.ColibriScope;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;

public class AccessUtil {

	private static String addAliasContainers(String associationPath, CriteriaWrapper<?, ?> wrapper) {
		String[] elements = associationPath.split("\\.");
		StringBuilder builder = new StringBuilder();
		for (int i = 0; i < elements.length; i++) {
			String element = elements[i];
			if (builder.length() == 0) {
				wrapper.addJoin(null, element, JoinType.INNER);
				builder.append(element);
			} else {
				String base = builder.toString();
				builder.append("_");
				builder.append(element);
				wrapper.addJoin(base, element, JoinType.INNER);
			}
		}
		return builder.toString();
	}

	public static Predicate appendAccessCriterion(String associationPath, ColibriUser user, CriteriaWrapper<?, ?> wrapper, ColibriScope scope) {
		if (!user.hasRole(scope.getAdminRole())) {
			Join<?, ?> vg = wrapper.addJoin(associationPath != null ? addAliasContainers(associationPath, wrapper) : null, "viewerGroups", JoinType.LEFT);
			Join<?, ?> vgu = wrapper.addJoin(vg.getAlias(), "users", JoinType.LEFT);
			Predicate p = wrapper.b().equal(vgu.get("id"), user.getId());
			return p;
		}
		return wrapper.b().conjunction(); // always true
	}

	public static Predicate appendActiveCriterion(String associationPath, CriteriaWrapper<?, ?> wrapper) {
		Predicate p = wrapper.b().equal(wrapper.getPath(associationPath != null ? addAliasContainers(associationPath, wrapper) : null).get("active"), true);
		return p;
	}

	public static Predicate appendCreatorCriterion(String associationPath, ColibriUser user, CriteriaWrapper<?, ?> wrapper) {
		Predicate p = wrapper.b().equal(wrapper.getPath(associationPath != null ? addAliasContainers(associationPath, wrapper) : null).get("creator").get("id"),
				user.getId());
		return p;
	}

	public static Predicate getAuthCriterion(String associationPath, ColibriUser user, CriteriaWrapper<?, ?> wrapper, ColibriScope scope, boolean activeOnly,
			boolean allowCreator) {
		CriteriaBuilder b = wrapper.b();
		Predicate authPredicate = appendAccessCriterion(associationPath, user, wrapper, scope);
		if (allowCreator) {
			authPredicate = b.or(authPredicate, appendCreatorCriterion(associationPath, user, wrapper));
		}
		if (activeOnly) {
			return b.and(authPredicate, appendActiveCriterion(associationPath, wrapper));
		}
		return authPredicate;
	}

	public static boolean hasAccess(ColibriUser user, IAccessControlled entity, ColibriScope scope) {
		if (user == null || entity == null) {
			return false;
		}
		return user.hasRole(scope.getAdminRole()) || (user.hasRoleForScope(scope) && entity.hasAccess(scope, user)) || user.equals(entity);
	}
}
