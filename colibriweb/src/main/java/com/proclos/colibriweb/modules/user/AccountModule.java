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

package com.proclos.colibriweb.modules.user;

import java.io.Serializable;
import java.util.List;
import java.util.stream.Collectors;

import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Subquery;

@Named("accountModule")
@ViewScoped
public class AccountModule implements IModule<ColibriUser>, Serializable {

	@Inject
	private ModuleConfigProvider configProvider;

	@Inject
	private UserSession userProvider;

	@Inject
	Instance<UserEditor> editorProvider;

	@Inject
	Instance<UserList> listProvider;

	protected UserEditor editor;
	protected UserList list;

	@Dependent
	protected static class UserList extends ModuleList<ColibriUser> {

		@Override
		public Class<ColibriUser> getEntityClass() {
			return ColibriUser.class;
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<ColibriUser, ?> criteriaWrapper) {
			if (!getCurrentUser().hasRole(userSession.getCurrentScope().getAdminRole())) {

				// --- Restriction to users within currentUser's UserGroups ---
				ColibriUser cu = getCurrentUser();
				List<Long> list = cu.getGroups().stream().map(g -> g.getId()).collect(Collectors.toList());
				Subquery<?> subquery = criteriaWrapper.addIdSubquery(ColibriGroup.class, criteriaWrapper.getRoot(), "groups");
				subquery.select(criteriaWrapper.getPath("groups").get("users").get("id"));
				criteriaWrapper.addPredicate(criteriaWrapper.getPath("groups").get("id").in(list), "groups");

			}
			super.applyCustomFilters(criteriaWrapper);
		}

		@Override
		protected void preRemove(ColibriUser instance, EntityManager enityManager) {
			// --- UserSettings entfernen ---------------------
			String sql = "delete from usersetting where user_id = " + instance.getId();
			getEntityManager().createNativeQuery(sql).executeUpdate();

			// --- UserFavorits entfernen ---------------------
			sql = "delete from userfavorit where user_id = " + instance.getId();
			getEntityManager().createNativeQuery(sql).executeUpdate();

		}
	}

	@Override
	public UserEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public IModuleList<ColibriUser> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(userProvider.getCurrentScope().getName(), AccountModule.class);
	}

	@Override
	public void init() {
		editor = null;
		list = null;
	}

	@Override
	public void takeScope() {
		// do nothing. we live in multiple scopes.
	}

}
