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

import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;

import jakarta.inject.Inject;

public abstract class ComponentModule<T extends Component> implements IModule<T>, Serializable {

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	protected T getInstance() {
		if (getEditor() != null) {
			return getEditor().getInstance();
		}
		return null;
	}

	public abstract ETLComponentEditor<T> provideEditor();

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

}
