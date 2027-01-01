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
import java.util.Locale;

import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.modules.EntityController;
import com.proclos.colibriweb.modules.IEntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.ViewFormats;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("cellFormatModule")
@ViewScoped
public class CellFormatModule implements IModule<CellFormat>, Serializable {

	@Inject
	private ScopeProvider scopeProvider;

	@Inject
	private ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	private Instance<CellFormatList> listProvider;

	@Inject
	private Instance<CellFormatEditor> editorProvider;

	private CellFormatList list;
	private CellFormatEditor editor;

	@Dependent
	private static class CellFormatList extends MasterDataList<CellFormat> {

		@Override
		public Class<CellFormat> getEntityClass() {
			return CellFormat.class;
		}

		@Override
		protected void preRemove(CellFormat instance, EntityManager enityManager) {
			ViewFormats.getInstance().removeCustomFormat(instance);
		}
	}

	@Dependent
	private static class CellFormatEditor extends EntityController<CellFormat> {

		@Override
		public Class<CellFormat> getEntityClass() {
			return CellFormat.class;
		}

		@Override
		protected void instancePersisted() {
			super.instancePersisted();
			ViewFormats.getInstance().addCustomFormat(getInstance());
		}

	}

	public Locale getLocale() {
		return LocaleUtil.getInstance().getLocale();
	}

	@Override
	public IModuleList<CellFormat> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public IEntityController<CellFormat> getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(userSession.getCurrentScope().getName(), CellFormatModule.class);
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
