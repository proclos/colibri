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

package com.proclos.colibriweb.modules.olap;

import com.proclos.colibriweb.system.config.ScopeProvider;

import com.proclos.colibriweb.editors.olap.OlapProjectEditor;
import com.proclos.colibriweb.modules.etl.AbstractProjectModule;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.config.ModuleConfig;

import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("olapProjectModule")
@ViewScoped
public class OlapProjectModule extends AbstractProjectModule {

	@Inject
	Instance<OlapProjectEditor> editorProvider;

	@Inject
	Security security;

	private OlapProjectEditor editor;

	@Override
	public boolean isNavigable() {
		return super.isNavigable() && userSession.getCurrentUser() != null && security.hasManagePermission();
	}

	@Override
	public OlapProjectEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
			editor.initialize(getModuleConfig());
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.KJUB).getName(), OlapProjectModule.class);
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.MANAGE);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}
}
