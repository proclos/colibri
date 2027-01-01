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

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("roleModule")
@ViewScoped
public class RoleModule implements IModule<ColibriRole>, Serializable {

	@Inject
	private UserSession userProvider;

	@Inject
	private ModuleConfigProvider configProvider;

	@Inject
	Instance<RoleEditor> editorProvider;

	@Inject
	Instance<RoleList> listProvider;

	protected RoleEditor editor;
	protected RoleList list;

	@Dependent
	public static class RoleList extends MasterDataList<ColibriRole> {

		@Override
		public Class<ColibriRole> getEntityClass() {
			return ColibriRole.class;
		}

		@Override
		protected void preRemove(ColibriRole instance, EntityManager enityManager) {
			String sql = "delete from colibriuser_colibrirole where roles_id = " + instance.getId();
			enityManager.createNativeQuery(sql).executeUpdate();
		}

	}

	@Dependent
	public static class RoleEditor extends EntityController<ColibriRole> {

		private PanelHelper rolePanel = null;
		private String widgetId = "roleEditor";

		public PanelHelper getRolePanel() {
			if (rolePanel == null) {
				rolePanel = new PanelHelper(false, null, widgetId, widgetId);
			}
			return rolePanel;
		}

		@Override
		public Class<ColibriRole> getEntityClass() {
			return ColibriRole.class;
		}

		public void open(Long id) {
			if (id == null) {
				return;
			}
			select(id);
			getRolePanel().setPanelExpanded(true);
		}

		public void open() {
			open(getRequestParameterLong("id"));
		}

		public void close() {
			getRolePanel().setPanelExpanded(false);
			refreshInstance();
		}

	}

	@Override
	public RoleEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public IModuleList<ColibriRole> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(userProvider.getCurrentScope().getName(), RoleModule.class);
	}

	@Override
	public void init() {
	}

	@Override
	public void takeScope() {
		// do nothing, we live in multiple scopes
	}

}
