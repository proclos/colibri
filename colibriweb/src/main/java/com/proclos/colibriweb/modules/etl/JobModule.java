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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.proclos.colibriweb.editors.etl.ComponentProxy;
import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.editors.etl.IUIField;
import com.proclos.colibriweb.editors.etl.UIComponentModel.UIFieldValue;
import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.IModuleList;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.system.config.ModuleConfig;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.colibriweb.util.EntityUtil;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

@Named("jobModule")
@ViewScoped
public class JobModule extends ComponentModule<Job> {

	@Inject
	Instance<JobEditor> editorProvider;

	@Inject
	Instance<JobList> listProvider;

	protected JobEditor editor;
	protected JobList list;

	@Dependent
	protected static class JobList extends ComponentList<Job> {

		@Inject
		TaskController taskController;

		@Override
		public Class<Job> getEntityClass() {
			return Job.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.JOB;
		}

		@Override
		public void deactivate(Job instance) {
			super.deactivate(instance);
			instance.setIsManual(true);
		}

		@Override
		protected void preRemove(Component instance, EntityManager manager) {
			super.preRemove(instance, manager);
			if (!instance.isNew()) { // in case it is scheduled
				taskController.cancelJob(instance.getId());
			}
		}

	}

	@Dependent
	protected static class JobEditor extends ETLComponentEditor<Job> {

		@Inject
		TaskController taskController;

		private FetchInterval initialPeriod;
		private Boolean initialManual;
		private Boolean initialService;

		@Override
		protected TypedQuery<Component> getAvailableSourcesQuery() {
			List<Integer> dTypes = new ArrayList<>();
			dTypes.add(ComponentTypes.JOB);
			if (getAnalyzer().getExternalProject() == null) {
				dTypes.add(ComponentTypes.LOAD);
			}
			return getEntityManager().createQuery(
					"from Component component where component.active = true and component.dType in :dTypes and component.project.id=:projectId order by component.name, component.dType",
					Component.class).setParameter("dTypes", dTypes);
		}

		public List<Component> getLoopSources() {
			Project project = findReferenceProject();
			TypedQuery<Component> query = super.getAvailableSourcesQuery();
			query.setParameter("projectId", project.getId());
			return query.getResultList();
		}

		@Override
		protected void copyToEntity(Job entity) {
			getEntity().copyOf(entity);
		}

		@Override
		public void externalProjectSet(UIFieldValue value) {
			super.externalProjectSet(value);
		}

		@Override
		public List<Component> getSources(String category) {
			if (category.equals(":LOOP")) {
				return getLoopSources();
			}
			return super.getSources(category);
		}

		@Override
		protected void handleSpecialSourceAttributes(ComponentProxy proxy) {
			// TODO better solution based on job
			IUIField type = proxy.getField().getAttributes().get("type");
			if (type != null) { // set type in case of execution (in job)
				type.setValue(ETLLocatorUtil.getComponentTypeName(proxy.getSelection().getdType()));
			}
		}

		@Override
		public Class<Job> getEntityClass() {
			return Job.class;
		}

		@Override
		public Integer getComponentType() {
			return ComponentTypes.JOB;
		}

		@Override
		public void instanceSelected() {
			if (getInstance().getType() == null) { // TODO fallback for old projects
				getInstance().setType("Standard");
			}
			super.instanceSelected();
			initialPeriod = getInstance().getInterval();
			initialManual = getInstance().getIsManual();
			initialService = getInstance().getIsService();
		}

		@Override
		public void setNewInstanceProperties() {
			super.setNewInstanceProperties();
			getInstance().setIsManual(true);
			getInstance().setComponentXML("<job/>");
		}

		@Override
		@Transactional
		public String persist() {
			// the editor's copy (getEntity) holds the edits; super.persist copies it onto the job
			boolean changed = !EntityUtil.equalsEntity(getEntity().getInterval(), initialPeriod)
					|| !Objects.equals(getEntity().getIsManual(), initialManual) || !Objects.equals(getEntity().getIsService(), initialService);
			if (changed) {
				getEntity().setPendingClearance(null); // someone decided about the job's schedule
			}
			String result = super.persist();
			try {
				if (security.hasAdminPermission()) {
					Job job = HibernateUtil.checkMerge(getEntityManager(), getInstance());
					taskController.applySchedule(job, changed, getCurrentUser());
				}
				initialPeriod = getInstance().getInterval();
				initialManual = getInstance().getIsManual();
				initialService = getInstance().getIsService();
			} catch (Exception e) {
				log.error("Cannot schedule job", e);
			}
			return result;
		}

		/** An import made the job manual although its file runs it by itself: keep it manual on purpose, clearing the notice. */
		@Transactional
		public void keepManual() {
			getEntity().setPendingClearance(null);
			persist();
		}

		@Override
		protected boolean mailOnError() {
			return Boolean.TRUE.equals(getInstance().getIsService());
		}

		@Override
		protected Job provideShadowEntity(Job entity) {
			return entity.shallowCopyOf(new Job());
		}

		@Override
		protected void resetEditor() {

		}

		@Override
		public boolean hasPreviewPanel() {
			return false;
		}

		@Override
		public boolean hasMetadataPanel() {
			return false;
		}

		@Override
		public boolean isExecutable() {
			return true;
		}

		@Override
		public String getLogHeight() {
			// we add option panel height here.
			if (getLogPanel().getExpanded()) {
				return "370px";
			} else {
				return "110px";
			}
		}
	}

	@Override
	public ETLComponentEditor<Job> getEditor() {
		if (editor == null) {
			editor = provideEditor();
		}
		return editor;
	}

	@Override
	public IModuleList<Job> getList() {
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
	public JobEditor provideEditor() {
		JobEditor editorInstance = editorProvider.get();
		editorInstance.setDeleteFunction((Long id) -> getList().delete(id));
		return editorInstance;
	}

}
