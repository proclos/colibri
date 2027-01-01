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

import com.proclos.etl.core.util.Errors;

import com.proclos.colibriweb.system.config.ScopeProvider;

import java.util.ArrayList;
import java.util.List;

import com.proclos.colibriweb.editors.etl.ComponentProxy;
import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ExecutionState;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

@Named("loadModule")
@ViewScoped
public class LoadModule extends ComponentModule<Load> {

	@Inject
	Instance<LoadEditor> editorProvider;

	@Inject
	Instance<LoadList> listProvider;

	protected LoadEditor editor;
	protected LoadList list;

	@Inject
	com.proclos.colibriweb.ai.ModelClient modelClient;

	private MeaningsPanel meanings;

	/** The DimensionLoad's meanings panel (plan ai-mcp-integration §7.6). */
	public MeaningsPanel getMeanings() {
		if (meanings == null) {
			var user = getEditor().getCurrentUser();
			meanings = new MeaningsPanel(getEditor(), modelClient, getEditor().getEntityManager(), user != null ? user.getUsername() : null);
		}
		return meanings;
	}

	@Dependent
	protected static class LoadList extends ComponentList<Load> {

		@Override
		public Class<Load> getEntityClass() {
			return Load.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.LOAD;
		}

	}

	@Dependent
	protected static class LoadEditor extends ETLComponentEditor<Load> {

		private SelectOneMenuListSelector<String> metadataSelector = null;
		private List<String> metadataCriterias;

		@Override
		protected void copyToEntity(Load entity) {
			getEntity().copyOf(entity);
		}

		@Override
		public Class<Load> getEntityClass() {
			return Load.class;
		}

		@Override
		public void setNewInstanceProperties() {
			super.setNewInstanceProperties();
			getInstance().setComponentXML("<load/>");
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.LOAD;
		}

		public List<String> getMetadataCriterias() {
			try {
				if (metadataCriterias == null) {
					if (hasConnection() && getEntity().getConnection() != null) {
						Locator locator = new Locator().add(getLocator().getRootName()).add(ITypes.Connections).add(getEntity().getConnection().getName());
						IConnection connection = (IConnection) ConfigManager.getInstance().getComponent(locator, IContext.defaultName);
						List<String> result = new ArrayList<String>();
						MetadataCriteria[] metadatas = connection.getMetadataCriterias();
						if (metadatas != null) {
							for (MetadataCriteria c : connection.getMetadataCriterias()) {
								result.add(c.getName());
							}
						}
						metadataCriterias = result;
					} else {
						metadataCriterias = new ArrayList<String>();
					}
				}
				return metadataCriterias;
			} catch (Exception e) {
				this.addErrorMessage("Failed to get metadata criterias: " + Errors.describe(e));
				return new ArrayList<String>();
			}
		}

		public void calculateMetadata() {
			calculateMetadata(getEntity().getConnection(), getMetadataSelector().getSelection());
		}

		@Override
		public void connectionSelectionChanged(ComponentProxy item) {
			super.connectionSelectionChanged(item);
			metadataCriterias = null;
			metadataSelector = null;
		}

		@Override
		protected Load provideShadowEntity(Load entity) {
			return entity.shallowCopyOf(new Load());
		}

		@Override
		protected void resetEditor() {
			metadataCriterias = null;
			metadataSelector = null;
		}

		public SelectOneMenuListSelector<String> getMetadataSelector() {
			if (metadataSelector == null) {
				List<String> selectionRoot = new ArrayList<String>();
				selectionRoot.addAll(getMetadataCriterias());
				List<String> selectionList = new ArrayList<String>();
				if (!selectionRoot.isEmpty()) {
					selectionList.add(selectionRoot.get(0));
				}
				metadataSelector = new SelectOneMenuListSelector<String>(selectionList, selectionRoot);
				metadataSelector.setSelectCallback(() -> onMetadataSelect());
			}
			return metadataSelector;
		}

		protected void onMetadataSelect() {
			calculateMetadata();
		}

		@Override
		public boolean hasPreviewPanel() {
			return false;
		}

		@Override
		public boolean hasMetadataPanel() {
			return true;
		}

		@Override
		public boolean isExecutable() {
			return true;
		}

	}

	@Override
	public ETLComponentEditor<Load> getEditor() {
		if (editor == null) {
			editor = provideEditor();
		}
		return editor;
	}

	@Override
	public IModuleList<Load> getList() {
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
	public LoadEditor provideEditor() {
		LoadEditor editorInstance = editorProvider.get();
		editorInstance.setDeleteFunction((Long id) -> getList().delete(id));
		return editorInstance;
	}

}
