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

import static org.omnifaces.util.Messages.addGlobalError;

import com.proclos.etl.core.util.Errors;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import org.primefaces.PrimeFaces;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.editors.BaseEditor;
import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.etl.DataRow;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.modules.MasterDataList;
import com.proclos.colibriweb.modules.StoreHelper;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;

@Named("storeModule")
@ViewScoped
public class StoreModule implements IModule<StoreInfo>, Serializable {

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	Instance<StoreInfoEditor> editorProvider;

	@Inject
	Instance<StoreInfoList> listProvider;

	protected StoreInfoEditor editor;
	protected StoreInfoList list;

	@Dependent
	protected static class StoreInfoList extends MasterDataList<StoreInfo> {

		@Override
		public Class<StoreInfo> getEntityClass() {
			return StoreInfo.class;
		}

		protected boolean dropTable(StoreInfo instance) {
			try {
				instance.dropData();
				DatastoreManager.getInstance().remove(instance);
				return true;
			} catch (Exception e) {
				addGlobalError(Messages.message("etl.store.delete.failed") + ": " + Errors.describe(e));
				return false;
			}
		}

		@Override
		protected void preRemove(StoreInfo instance, EntityManager enityManager) {
			dropTable(instance);
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<StoreInfo, ?> criteriaWrapper) {
			criteriaWrapper.addPredicate(AccessUtil.getAuthCriterion("project", getCurrentUser(), criteriaWrapper, getConfig().getScope(), true, true));
			super.applyCustomFilters(criteriaWrapper);
		}

		@Override
		public void initialize(ModuleConfig config) {
			super.initialize(config);
			globalProject.setContextChangeListener(ctx -> {
				setDirty();
				PrimeFaces.current().ajax().update(getName() + "Form");
			});
		}

	}

	@Dependent
	protected static class StoreInfoEditor extends BaseEditor<StoreInfo> {

		/** Stores are made by loads; the page without an id goes to the store list. */
		@Override
		protected boolean createsWithoutId() {
			return false;
		}

		private int sampleSize = 1000;
		private StoreHelper storeHelper = new StoreHelper();
		private PanelHelper previewPanel = null;

		@Override
		public Class<StoreInfo> getEntityClass() {
			return StoreInfo.class;
		}

		public StoreInfoEditor getDataUtil() {
			return this;
		}

		public void calculatePreview() {
			try {
				IProcessor processor = getInstance().getProcessor(getSqlQuery(), getSampleSize());
				storeHelper.executeInternal(processor);
				PrimeFaces.current().ajax().update("previewPanel");
				getPreviewPanel().setPanelExpanded(true);
			} catch (ComponentRuntimeException e) {
				this.addErrorMessage("Preview failed: " + Errors.describe(e));
			}
		}

		public List<DataRow> getFilteredData() {
			return storeHelper.getFilteredData();
		}

		public List<Project> getProjectInList() {
			List<Project> result = new ArrayList<Project>();
			result.add(getInstance().getProject());
			return result;
		}

		public String getSampleFormat() {
			return Views.NONE.toString();
		}

		public int getSampleSize() {
			return sampleSize;
		}

		private String getSqlQuery() {
			return getInstance().getSqlQuery() != null ? getInstance().getSqlQuery() : "select * from " + getInstance().getPersistentName();
		}

		@Override
		public void instanceSelected() {
			super.instanceSelected();
			storeHelper.setStore(getInstance());
			calculatePreview();
		}

		public boolean isMetadata() {
			return false;
		}

		public boolean hasTreeData() {
			return false;
		}

		public PanelHelper getPreviewPanel() {
			if (previewPanel == null) {
				previewPanel = new PanelHelper(true, null, "previewPanel", "previewPanel");
			}
			return previewPanel;
		}

		public void setPreviewPanel(PanelHelper previewPanel) {
			this.previewPanel = previewPanel;
		}

		public boolean isRunning() {
			return false;
		}

		public boolean isTreeSource(StoreInfo info) {
			return false;
		}

		public void setSampleSize(int sampleSize) {
			this.sampleSize = sampleSize;
		}

		public StoreHelper getStoreHelper() {
			return storeHelper;
		}

		@Override
		public void clear() {
			super.clear();
			storeHelper = new StoreHelper();
			sampleSize = 1000;
		}

		@Override
		public StoreInfo getEntity() {
			return getInstance();
		}

		public ITreeManager getTreeManager() {
			return null;
		}

		public StreamedContent createPreviewCSV() {
			if (getStoreHelper() != null) {
				return getStoreHelper().getPreviewCSV();
			}
			return null;
		}

	}

	@Override
	public StoreInfoEditor getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
		}
		return editor;
	}

	@Override
	public IModuleList<StoreInfo> getList() {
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
	public void init() {
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

}
