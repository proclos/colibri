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

import java.nio.file.Files;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.util.DataFiles;
import java.util.ArrayList;
import java.util.List;

import org.primefaces.event.FileUploadEvent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.file.FileDescriptor;
import com.proclos.etl.core.file.FileLocationManager;

import com.proclos.colibriweb.editors.SelectOneMenuListSelector;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("connectionModule")
@ViewScoped
public class ConnectionModule extends ComponentModule<Connection> {

	@Inject
	Instance<ConnectionEditor> editorProvider;

	@Inject
	Instance<ConnectionList> listProvider;

	protected ConnectionEditor editor;
	protected ConnectionList list;

	@Dependent
	public static class ConnectionList extends ComponentList<Connection> {

		@Override
		public Class<Connection> getEntityClass() {
			return Connection.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.CONNECTION;
		}

		@Override
		protected void preRemove(Component instance, EntityManager manager) {
			super.preRemove(instance, manager);
			if (instance instanceof Connection) {
				Connection connection = (Connection) instance;
				try {
					if (connection.isOlap()) {
						// views have relation to connection set. remove potential reference to allow deletion
						manager.createNativeQuery("update component set connection_id = null where connection_id = :id").setParameter("id", instance.getId())
								.executeUpdate();
					}
				} finally {
				}
			}
		}

	}

	@Dependent
	public static class ConnectionEditor extends ETLComponentEditor<Connection> {

		private String filename;
		private List<FileDescriptor> globalFiles = null;

		private List<String> metadataCriterias = null;

		private PanelHelper fileSystemEditor = null;
		private boolean external = false;
		private SelectOneMenuListSelector<String> metadataSelector = null;

		@Override
		protected void copyToEntity(Connection entity) {
			getEntity().copyOf(entity);
		}

		@Override
		public void externalProjectSet(UIFieldValue value) {
			super.externalProjectSet(value);
		}

		@Override
		protected Connection provideShadowEntity(Connection entity) {
			return getInstance().shallowCopyOf(new Connection());
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.CONNECTION;
		}

		@Override
		public Class<Connection> getEntityClass() {
			return Connection.class;
		}

		@Override
		protected void resetEditor() {
			fileSystemEditor = null;
			filename = null;
			globalFiles = null;
			metadataSelector = null;
			metadataCriterias = null;
		}

		public void calculateMetadata() {
			calculateMetadata(getPersistedEntity(), getMetadataSelector().getSelection());
		}

		public void deleteGlobalFile(FileDescriptor descriptor) {
			Security.instance().checkRestriction(Security.MANAGE);
			DataFiles.resolve(descriptor.getName()).toFile().delete();
			globalFiles = null;
		}

		public String getFilename() {
			return filename;
		}

		public List<FileDescriptor> getGlobalFiles() {
			if (globalFiles == null) {
				globalFiles = FileLocationManager.getFileDescriptorList(FileLocation.FILESYSTEM, getCurrentUser().getUsername());
			}
			return globalFiles;
		}

		public List<String> getMetadataCriterias() {
			try {
				if (metadataCriterias == null) {
					IConnection connection = (IConnection) ConfigManager.getInstance().getComponent(getLocator(), IContext.defaultName);
					List<String> result = new ArrayList<String>();
					MetadataCriteria[] metadatas = connection.getMetadataCriterias();
					if (metadatas != null) {
						for (MetadataCriteria c : metadatas) {
							result.add(c.getName());
						}
					}
					metadataCriterias = result;
				}
				return metadataCriterias;
			} catch (Exception e) {
				this.addErrorMessage("Failed to get metadata criterias: " + Errors.describe(e));
				return new ArrayList<String>();
			}
		}

		public void importFile(FileUploadEvent event) {
			Security.instance().checkRestriction(Security.MANAGE);
			byte[] uploadedFile = event.getFile().getContent();
			filename = event.getFile().getFileName();
			if (uploadedFile != null) {
				try {
					Files.write(DataFiles.resolve(filename), uploadedFile);
					this.addInfoMessage("Sucessfully imported file: " + filename);
				} catch (Exception e) {
					this.addErrorMessage("Failed to import file: " + Errors.describe(e));
				}
				globalFiles = null;
			}
		}

		public void setFilename(String filename) {
			this.filename = filename;
		}

		public void setGlobalFiles(List<FileDescriptor> globalFiles) {
			this.globalFiles = globalFiles;
		}

		@Override
		public void setNewInstanceProperties() {
			external = false;
			super.setNewInstanceProperties();
		}

		@Override
		protected void executionFinished(ExecutionState state) {
			super.executionFinished(state);
		}

		@Override
		public boolean isExternal() {
			return external;
		}

		@Override
		public void setExternal(boolean external) {
			this.external = external;
		}

		public void toggleExternal() {
			setXmlMode(false);
			getEntity().setComponentXML(null);
			getEntity().setAnalyzer(null);
			getEntity().setCode(null);
			external = !external;
			initEditor(); // we get new editor
			getComponentController().expandTree();
			getSettingsEditor().updateContent();
		}

		public PanelHelper getFileSystemEditor() {
			if (fileSystemEditor == null) {
				fileSystemEditor = new PanelHelper(false, null, "fileSystemEditor", "fileSystemEditor");
			}
			return fileSystemEditor;
		}

		public void setFileSystemEditor(PanelHelper fileSystemPanel) {
			this.fileSystemEditor = fileSystemPanel;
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
			return false;
		}

	}

	@Override
	public ETLComponentEditor<Connection> getEditor() {
		if (editor == null) {
			editor = provideEditor();
		}
		return editor;
	}

	@Override
	public IModuleList<Connection> getList() {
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
	public ConnectionEditor provideEditor() {
		ConnectionEditor editorInstance = editorProvider.get();
		editorInstance.setDeleteFunction((Long id) -> getList().delete(id));
		return editorInstance;
	}

}
