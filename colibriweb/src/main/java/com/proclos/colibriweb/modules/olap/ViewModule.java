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

import java.io.Serializable;

import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.editors.olap.ViewEditor;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.IEntityController;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;

@Named("viewModule")
@ViewScoped
public class ViewModule implements IModule<View>, Serializable {

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected UserSession userSession;

	@Inject
	protected Security security;

	@Inject
	protected Instance<ViewEditor> editorProvider;

	@Inject
	protected Instance<ViewList> listProvider;

	private ViewEditor editor;
	private ViewList list;

	@Dependent
	public static class ViewList extends OlapComponentList<View> {

		@Inject
		SyncUtil syncUtil;

		private boolean favoriteFeature = true;
		private boolean requireActiveProject = true;

		public boolean isRequireActiveProject() {
			return requireActiveProject;
		}

		public void setRequireActiveProject(boolean requireActiveProject) {
			this.requireActiveProject = requireActiveProject;
		}

		@Override
		public Class<View> getEntityClass() {
			return View.class;
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<View, ?> criteriaWrapper) {
			Predicate security = criteriaWrapper.b().or(
					AccessUtil.getAuthCriterion(null, getCurrentUser(), criteriaWrapper, getConfig().getScope(), false, false),
					AccessUtil.getAuthCriterion("project", getCurrentUser(), criteriaWrapper, getConfig().getScope(), requireActiveProject, true));
			criteriaWrapper.addPredicate(security);
			// this restricts to Views only (no charts)
			criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("dType"), ComponentTypes.VIEW));
			if (globalProject.getProject() != null) {
				criteriaWrapper.addPredicate(criteriaWrapper.b().equal(criteriaWrapper.getRoot().get("project"), globalProject.getProject()));
			}
			if (hasContext()) {
				super.applyCustomFilters(criteriaWrapper);
			}
		}

		@Override
		protected void preRemove(View instance, EntityManager manager) {
			syncUtil.preRemoveComponent(instance);
		}

		public void setFavoriteFeature(boolean favoriteFeature) {
			this.favoriteFeature = favoriteFeature;
		}

		@Override
		public boolean hasFavoriteFeature() {
			return favoriteFeature;
		}

		@Override
		public void initialize(ModuleConfig config) {
			super.initialize(config);
			globalProject.setContextChangeListener(ctx -> {
				PrimeFaces.current().ajax().update(getName() + "Form");
			});
		}

	}

	@Override
	public IModuleList<View> getList() {
		if (list == null) {
			list = provideList();
		}
		return list;
	}

	@Override
	public IEntityController<View> getEditor() {
		if (editor == null) {
			editor = editorProvider.get();
			editor.initialize(getModuleConfig());
		}
		return editor;
	}

	@Override
	public ModuleConfig getModuleConfig() {
		return configProvider.getModuleConfig(scopeProvider.getScopeById(ScopeProvider.KJUB).getName(), ViewModule.class);
	}

	@Override
	public void init() {
	}

	/** The editor page is for users who may edit; a reporter gets the report page (see Security). */
	public void reportWithoutEdit() {
		security.reportWithoutEdit(getModuleConfig().getScope().getName(), "/KJUB/view/report.xhtml");
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

	public ViewList provideList() {
		ViewList list = listProvider.get();
		list.initialize(getModuleConfig());
		return list;
	}

}
