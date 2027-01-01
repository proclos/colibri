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

import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Extract;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.system.config.ModuleConfig;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("extractModule")
@ViewScoped
public class ExtractModule extends ComponentModule<Extract> {

	@Inject
	Instance<ExtractEditor> editorProvider;

	@Inject
	Instance<ExtractList> listProvider;

	protected ExtractEditor editor;
	protected ExtractList list;

	@Dependent
	protected static class ExtractList extends ComponentList<Extract> {

		@Override
		public Class<Extract> getEntityClass() {
			return Extract.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.EXTRACT;
		}

	}

	@Dependent
	protected static class ExtractEditor extends ETLComponentEditor<Extract> {

		@Override
		protected String getUniqueNameExpression() {
			return "(dType = " + ComponentTypes.EXTRACT + " or dType = " + ComponentTypes.TRANSFORM + ")";
		}

		@Override
		protected void copyToEntity(Extract entity) {
			getEntity().copyOf(entity);
		}

		@Override
		protected Extract provideShadowEntity(Extract entity) {
			return entity.shallowCopyOf(new Extract());
		}

		@Override
		protected void resetEditor() {
		}

		@Override
		protected Integer getComponentType() {
			return ComponentTypes.EXTRACT;
		}

		@Override
		public Class<Extract> getEntityClass() {
			return Extract.class;
		}

		@Override
		public void setNewInstanceProperties() {
			super.setNewInstanceProperties();
			getInstance().setComponentXML("<extract/>");
		}

		@Override
		public boolean hasPreviewPanel() {
			return true;
		}

		@Override
		public boolean hasMetadataPanel() {
			return false;
		}

		@Override
		public boolean isExecutable() {
			return false;
		}
	}

	@Override
	public ETLComponentEditor<Extract> getEditor() {
		if (editor == null) {
			editor = provideEditor();
		}
		return editor;
	}

	@Override
	public IModuleList<Extract> getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), this.getClass());
	}

	@Override
	@PostConstruct
	public void init() {
		getList().initialize(getModuleConfig());
	}

	@Override
	public ExtractEditor provideEditor() {
		ExtractEditor editorInstance = editorProvider.get();
		editorInstance.setDeleteFunction((Long id) -> getList().delete(id));
		return editorInstance;
	}

}
