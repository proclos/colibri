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

package com.proclos.colibriweb.modules.etl;

import java.io.Serializable;

import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.IEntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("fetchIntervalModule")
@ViewScoped
public class FetchIntervalModule implements IModule<FetchInterval>, Serializable {

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	protected Instance<FetchIntervalList> listProvider;

	@Inject
	protected Instance<FetchIntervalEditor> editorProvider;

	private FetchIntervalList list;
	private FetchIntervalEditor editor;

	@Dependent
	private static class FetchIntervalList extends MasterDataList<FetchInterval> {

		@Override
		public Class<FetchInterval> getEntityClass() {
			return FetchInterval.class;
		}

		@Override
		protected void preRemove(FetchInterval instance, EntityManager enityManager) {
		}

	}

	@Dependent
	private static class FetchIntervalEditor extends EntityController<FetchInterval> {

		@Override
		public Class<FetchInterval> getEntityClass() {
			return FetchInterval.class;
		}

	}

	@Override
	public IModuleList<FetchInterval> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	@Produces
	public IEntityController<FetchInterval> getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), this.getClass());
	}

	@Override
	public void init() {
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

}
