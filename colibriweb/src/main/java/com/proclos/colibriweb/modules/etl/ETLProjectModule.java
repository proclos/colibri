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

import com.proclos.colibriweb.system.config.ScopeProvider;

import com.proclos.colibriweb.editors.etl.ETLProjectEditor;
import com.proclos.colibriweb.system.config.ModuleConfig;

import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("projectModule")
@ViewScoped
public class ETLProjectModule extends AbstractProjectModule {

	@Inject
	Instance<ETLProjectEditor> editorProvider;

	private ETLProjectEditor editor;

	/**
	 * 
	 */

	@Override
	public ETLProjectEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
			editor.initialize((String xml) -> importProjectXML(xml, true));
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), ETLProjectModule.class);
	}
}
