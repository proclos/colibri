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

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.auth.Authenticator.Permission;
import com.proclos.etl.core.config.auth.IAuthenticator;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@ApplicationScoped
@Named
public class ColibriETLAuthenticator implements IAuthenticator {

	@Inject
	private EntityManager manager;

	@Inject
	private ScopeProvider scopeProvider;

	private ColibriScope getScope() {
		return scopeProvider.getDefaultScope();
	}

	@Override
	@Transactional
	public boolean authenticate(Permission permission, Locator locator, String user) {
		boolean doAuth = Boolean.valueOf(Settings.getInstance().getExternalProperties().getProperty("colibri.etl.component.authentication", "false"));
		if (doAuth) {
			try {
				ColibriUser colibriUser = manager.createQuery("from ColibriUser where active = true and username = :name", ColibriUser.class)
						.setParameter("name", user).getSingleResult();
				Project project = manager.createQuery("from Project where active = true and name = :name", Project.class)
						.setParameter("name", locator.getRootName()).getSingleResult();
				return AccessUtil.hasAccess(colibriUser, project, getScope());
			} catch (Exception e) {
				return false;
			} finally {
			}
		} else {
			return true;
		}
	}

}
