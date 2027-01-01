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

import java.util.List;
import java.util.Properties;

import com.proclos.colibriweb.entity.admin.GlobalVariable;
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
import com.proclos.etl.core.util.NamingUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.SessionScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.Produces;

@Named("variableModule")
@SessionScoped
public class VariableModule implements IModule<GlobalVariable> {

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	protected Instance<VariableList> listProvider;

	@Inject
	protected Instance<VariableEditor> editorProvider;

	private VariableList list;
	private VariableEditor editor;

	@Dependent
	private static class VariableList extends MasterDataList<GlobalVariable> {

		@Override
		public Class<GlobalVariable> getEntityClass() {
			return GlobalVariable.class;
		}

		@Override
		protected void preRemove(GlobalVariable instance, EntityManager enityManager) {

		}

	}

	@Dependent
	private static class VariableEditor extends EntityController<GlobalVariable> {

		@Override
		public Class<GlobalVariable> getEntityClass() {
			return GlobalVariable.class;
		}

	}

	/** Every active global variable, for an execution. */
	public Properties getAsProperties() {
		return getVariableAsProperties(getList().getAllResults());
	}

	private static String getVariableKeyName(String name) {
		return NamingUtil.hiddenInternalPrefix() + name;
	}

	public static Properties getVariableAsProperties(List<GlobalVariable> variables) {
		Properties result = new Properties();
		for (GlobalVariable g : variables) {
			if (Boolean.TRUE.equals(g.getActive())) {
				result.setProperty(getVariableKeyName(g.getName()), g.getPlainTextValue());
			}
		}
		return result;
	}

	@Override
	@Produces
	public IModuleList<GlobalVariable> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	@Produces
	public IEntityController<GlobalVariable> getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), VariableModule.class);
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
