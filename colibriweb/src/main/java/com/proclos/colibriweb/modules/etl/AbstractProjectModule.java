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
import static org.omnifaces.util.Messages.addGlobalInfo;
import static org.omnifaces.util.Messages.addGlobalWarn;
import static org.omnifaces.util.Messages.createError;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.Serializable;
import java.io.UnsupportedEncodingException;
import java.util.List;

import org.jdom2.Element;
import org.jdom2.JDOMException;

import com.proclos.colibriweb.editors.etl.IEntityEditor;
import com.proclos.colibriweb.entity.ITransferableEntity;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.modules.CriteriaWrapper;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.ModuleList;
import com.proclos.colibriweb.modules.user.GroupModule;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.Messages;
import com.proclos.colibriweb.system.config.ModuleConfigProvider;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.colibriweb.rules.NamingRules;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.ValidationUtil;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.util.XMLUtil;

import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.validator.ValidatorException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.transaction.Transactional;

public abstract class AbstractProjectModule implements IModule<Project>, Serializable {

	private static final Logger log = LogManager.getLogger(AbstractProjectModule.class);

	@Inject
	protected UserSession userSession;

	@Inject
	protected ModuleConfigProvider configProvider;

	@Inject
	protected ScopeProvider scopeProvider;

	@Inject
	protected Security security;

	@Inject
	Instance<ProjectList> listProvider;

	@Inject
	protected VariableModule variableModule;

	@Inject
	protected EntityManager enityManager;

	@Inject
	protected GroupModule groupModule;

	private ProjectList list;

	private String newName;

	@Dependent
	public static class ProjectList extends ModuleList<Project> {

		@Inject
		SyncUtil syncUtil;

		@Override
		public Class<Project> getEntityClass() {
			return Project.class;
		}

		@Override
		protected void applyCustomFilters(CriteriaWrapper<Project, ?> criteriaWrapper) {
			criteriaWrapper.addPredicate(AccessUtil.getAuthCriterion(null, getCurrentUser(), criteriaWrapper, getConfig().getScope(), false, true));
			super.applyCustomFilters(criteriaWrapper);
		}

		@Override
		public boolean isImportable() {
			return getSecurity().hasAdminPermission();
		}

		@Override
		protected ITransferableEntity importSingleElement(Element ele) throws ImportException {
			getSecurity().checkRestriction(Security.ADMIN);
			try {
				return importInternal(ele, false);
			} catch (Exception e) {
				throw new ImportException(e);
			}
		}

		public Project importInternal(Element element, boolean etlOnly) throws Exception {
			getEntityManager().clear();
			if (element.getName().equals(getExportSelectionName())) {
				element = element.getChild("project");
			}
			String projectName = element.getAttributeValue("name");
			Project projectUI = syncUtil.importProject(element, etlOnly, findProject(projectName));
			for (String change : syncUtil.getLastAccessChanges()) { // viewer groups followed the file
				addGlobalInfo("Access changed, " + change);
			}
			for (String clearance : syncUtil.getLastPendingClearances()) { // new jobs the file runs by itself came in manual
				addGlobalWarn("Job " + clearance + "; manual here until you clear it in the job");
			}
			setDirty();
			addToBackend(projectUI);
			Locator locator = new Locator().add(projectName);
			IProject project = ConfigManager.getInstance().getProject(locator.getRootName());
			List<Locator> invalids = project.initProjectComponents();
			if (!invalids.isEmpty()) {
				StringBuffer buffer = new StringBuffer();
				for (int i = 0; i < invalids.size(); i++) {
					buffer.append(invalids.get(i).getDisplayName() + ", ");
				}
				buffer.deleteCharAt(buffer.length() - 2);
				addGlobalError("Project contains invalid components: " + buffer.toString());
			}
			projectUI.initialize(2);
			return projectUI;
		}

		public Project findProject(String name) throws UnauthorizedException {
			try {
				Project result = getEntityManager().createQuery("from Project project where lower(project.name) = :name", Project.class)
						.setParameter("name", name.toLowerCase()).getSingleResult();
				if (!isAuthorized(result)) {
					throw new UnauthorizedException(Messages.message("notAuthorized"));
				}
				return result;
			} catch (NoResultException e) {
				if (getCurrentUser().hasRole(getConfig().getScope().getAdminRole())) {
					Project project = new Project();
					getEntityManager().persist(project);
					return project;
				} else {
					throw new UnauthorizedException(Messages.message("notAuthorized"));
				}
			}
		}

		@Override
		protected void preRemove(Project project, EntityManager manager) {
			syncUtil.preRemoveProjectWithComponents(project);
			try { // after its stores: their tables are dropped through its connections
				ConfigManager.getInstance().removeElement(new Locator().add(project.getName()));
			} catch (Exception e) {
				addGlobalError(Messages.message("etl.xml.delete.failed") + ": " + Errors.describe(e));
			}
		}

		protected Element addToBackend(Project instance) throws Exception {
			Locator locator = new Locator().add(instance.getName());
			Element projectElement = instance.getETLXML();
			ConfigManager.getInstance().removeElement(locator);
			ConfigManager.getInstance().getProjectManager().remove(instance.getName());
			ConfigManager.getInstance().add(locator, projectElement);
			return projectElement;
		}

		@Override
		public void activate(Project instance) {
			super.activate(instance);
			try {
				addToBackend(instance);
			} catch (Exception e) {
				log.warn("Project not added to the ETL backend: " + Errors.describe(e), e);
			}
		}

		public boolean hasFavoriteFeature() {
			return true;
		}

	}

	@Override
	public ProjectList getList() {
		if (list == null) {
			list = listProvider.get();
			list.initialize(getModuleConfig());
		}
		return list;
	}

	public abstract IEntityEditor<Project> getEditor();

	@Transactional
	protected Project importProjectXML(String xml, boolean etlOnly) {
		try {
			return getList().importInternal(XMLUtil.stringTojdom(xml), etlOnly);
		} catch (UnsupportedEncodingException e) {
			addGlobalError("Unsupported Encoding: " + Errors.describe(e));
		} catch (IOException e) {
			addGlobalError(Messages.message("etl.import.readError") + ": " + Errors.describe(e));
		} catch (JDOMException e) {
			addGlobalError(Messages.message("etl.import.parseError") + ": " + Errors.describe(e));
		} catch (Exception e) {
			log.warn("AbstractProjectModule.importProjectXML failed: " + Errors.describe(e), e);
			addGlobalError(Errors.describe(e));
		} finally {
		}
		return null;
	}

	@Override
	public void init() {
	}

	@Override
	public void takeScope() {
		security.checkNavigation(getModuleConfig().getScope().getName(), Security.VIEW);
		userSession.setCurrentScope(getModuleConfig().getScope());
	}

	public String getNewName() {
		return newName;
	}

	public void setNewName(String newName) {
		this.newName = newName;
	}

	@Transactional
	public String cloneProject() {
		security.checkRestriction(getEditor().getPersistedEntity(), Security.MANAGE);
		try {
			EntityManager manager = getEditor().getEntityManager();
			Project persistentProject = manager.find(Project.class, getEditor().getPersistedEntity().getId());
			manager.refresh(persistentProject); // we want fresh copy from db
			Project project = persistentProject.copyOf();
			project.setName(newName);
			project.setId(null);
			project.getJobs().forEach(Job::awaitClearance);
			UndoRecorder.off(); // a whole project: deleted, when it is not wanted
			project.preparePersist(manager, true);
			manager.flush();
			return open(project.getId(), false);
		} finally {
			newName = null;
		}
	}

	public void validateName(FacesContext context, UIComponent component, Object obj, String currentName) throws ValidatorException {
		String name = (String) obj;
		if (name == null) {
			throw new ValidatorException(createError("A project name is required"));
		}
		if (currentName != null && name.trim().equalsIgnoreCase(currentName)) {
			return; // unchanged
		}
		// currentName null = new project or clone: compare against every project
		Long excludeId = currentName != null ? getEditor().getPersistedEntity().getId() : null;
		ValidationUtil.check(NamingRules.projectName(ValidationUtil.entityManager(), name, excludeId));
	}

	public void validateName(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateName(context, component, obj, getEditor().getPersistedEntity().getName());
	}

	public void validateClone(FacesContext context, UIComponent component, Object obj) throws ValidatorException {
		validateName(context, component, obj, null);
	}

}
