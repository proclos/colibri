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

package com.proclos.colibriweb.service;

import com.proclos.etl.core.util.Errors;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Session;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.colibriweb.ISelectionItem;
import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.ImportException;
import com.proclos.colibriweb.entity.admin.GlobalVariable;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Connection;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.etl.Project.ScheduleImport;
import com.proclos.colibriweb.entity.etl.StoreInfo;
import com.proclos.colibriweb.entity.olap.Dashboard;
import com.proclos.colibriweb.entity.olap.View;
import com.proclos.colibriweb.entity.user.ColibriGroup;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.extension.Extensions;
import com.proclos.colibriweb.extension.PortalSync;
import com.proclos.colibriweb.modules.EntityCriteria;
import com.proclos.colibriweb.modules.HibernateUtil;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.colibriweb.olap.StoredLayoutRepair;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.entity.olap.AccessChanges;
import com.proclos.colibriweb.util.AccessUtil;
import com.proclos.etl.core.component.ITypes;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.undo.UndoRecorder;
import com.proclos.colibriweb.util.XmlStorage;
import com.proclos.etl.components.scriptapi.OlapAPI;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.IOLAPConnection;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.util.XMLUtil;
import com.proclos.joc.IConnection;
import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import jakarta.activation.DataHandler;
import jakarta.activation.FileDataSource;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.NoResultException;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.xml.ws.WebServiceException;

@Dependent
public class SyncUtil {

	private static final Logger log = LogManager.getLogger(SyncUtil.class);

	private ColibriScope scope;

	@Inject
	private Instance<EntityManager> entityManagers;

	@Inject
	private Instance<ScopeProvider> scopeProviders;

	@Inject
	private UserSession userSession;

	private EntityManager entityManager;
	private ColibriUser user;

	@FunctionalInterface
	private interface TransactionWork<T> {
		T run() throws Exception;
	}

	public SyncUtil(EntityManager entityManager, ColibriUser user) {
		this.entityManager = entityManager;
		this.user = user;
	}

	public SyncUtil() {
	}

	public void setUser(ColibriUser user) {
		this.user = user;
	}

	public void setEntityManager(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	/** The current user's row, managed: an API call's user is a copy that is never stored (UserSessionProvider.apiUser). */
	private ColibriUser getManagedUser() {
		return getEntityManager().find(ColibriUser.class, getCurrentUser().getId());
	}

	private ColibriUser getCurrentUser() {
		if (user == null) {
			if (userSession != null) {
				ColibriUser current = userSession.getCurrentUser();
				if (current != null) {
					return current;
				}
			}
			throw new RuntimeException("No current user available");
		}
		return user;
	}

	private EntityManager getEntityManager() {
		if (entityManager != null) {
			return entityManager;
		}
		if (entityManagers != null && !entityManagers.isUnsatisfied()) {
			return entityManagers.get();
		}
		throw new RuntimeException("No EntityManager available");
	}

	private String getRole() {
		return getScope().getAdminRole();
	}

	private Properties getGlobals() {
		List<GlobalVariable> globalVariables = getEntityManager().createQuery("from GlobalVariable", GlobalVariable.class).getResultList();
		return VariableModule.getVariableAsProperties(globalVariables);
	}

	private synchronized ColibriScope getScope() {
		if (scope == null) {
			if (scopeProviders != null && !scopeProviders.isUnsatisfied()) {
				scope = scopeProviders.get().getDefaultScope();
				return scope;
			}
			InstanceHandle<ScopeProvider> beanHandle = Arc.container().instance(ScopeProvider.class);
			if (beanHandle.isAvailable()) {
				ScopeProvider instance = beanHandle.get();
				scope = instance.getDefaultScope();
				return scope;
			} else {
				throw new RuntimeException("No ScopeProvider available");
			}
		}
		return scope;
	}

	private <T> T executeReadOnly(TransactionWork<T> work) throws Exception {
		return executeTransaction(work, false);
	}

	private <T> T executeWrite(TransactionWork<T> work) throws Exception {
		return executeTransaction(work, true);
	}

	private <T> T executeTransaction(TransactionWork<T> work, boolean commit) throws Exception {
		EntityTransaction tx = null;
		boolean started = false;
		try {
			tx = getEntityManager().getTransaction();
			if (tx != null && !tx.isActive()) {
				tx.begin();
				started = true;
			}
		} catch (IllegalStateException e) {
			tx = null;
		}
		try {
			T result = work.run();
			if (started && tx != null && tx.isActive()) {
				if (commit) {
					tx.commit();
				} else {
					tx.rollback();
				}
			}
			return result;
		} catch (Exception e) {
			if (started && tx != null && tx.isActive()) {
				try {
					tx.rollback();
				} catch (Exception ignored) {
					// rolling back after a failure is best effort
				}
			}
			throw e;
		}
	}

	public byte[] getUserBackup(String group, String user) throws WebServiceException {
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		try {
			CriteriaQuery<ColibriUser> hqlCriteria = getSession().getCriteriaBuilder().createQuery("from ColibriUser", ColibriUser.class);
			EntityCriteria<ColibriUser> criteria = new EntityCriteria<>(getEntityManager(), hqlCriteria);
			criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("active"), true));
			if (user != null) {
				criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("username"), user));
			}
			if (group != null) {
				Join<?, ?> groups = criteria.addJoin(null, "groups", JoinType.INNER);
				criteria.addPredicate(criteria.b().equal(groups.get("name"), group));
			}
			List<ColibriUser> users = getSession().createQuery(criteria.applyCriteria()).getResultList();
			Element xml = new Element("users");
			for (ColibriUser u : users) {
				xml.addContent(u.toXml());
			}
			XMLOutputter xmlOutputter = new XMLOutputter(Format.getPrettyFormat());
			ByteArrayOutputStream bs = new ByteArrayOutputStream();
			try (GZIPOutputStream zip = new GZIPOutputStream(bs)) {
				xmlOutputter.output(xml, zip);
			}
			log.info("Backup of users for group " + group + " done.");
			return bs.toByteArray();
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	public boolean restoreUserBackup(byte[] config) throws WebServiceException {
		try (InputStream input = new ByteArrayInputStream(config)) {
			return restoreUserBackup(input);
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	public boolean restoreUserBackup(InputStream config) throws WebServiceException {
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		try {
			return executeWrite(() -> {
				Element users;
				try (GZIPInputStream gzip = new GZIPInputStream(config)) {
					users = XMLUtil.saxBuilder().build(gzip).getRootElement().detach();
				}
				for (Element u : users.getChildren()) {
					String username = u.getAttributeValue("username");
					if (StringUtils.isBlank(username)) {
						// backups written before toXml() wrote the username: nothing to match, so creating would duplicate
						log.warn("User restore: skipping a user without username.");
						continue;
					}
					ColibriUser user = ColibriUser.findByUsername(getEntityManager(), username);
					if (user == null) {
						user = new ColibriUser();
						user.fromXml(u, getEntityManager());
						getEntityManager().persist(user);
					} else {
						user.fromXml(u, getEntityManager());
					}
					log.info("User restore done.");
				}
				return true;
			});
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	public byte[] getProjectBackup(String locator) throws WebServiceException {
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		try {
			return executeReadOnly(() -> {
				Locator l = Locator.parse(locator);
				Project component = Project.find("name", l.getName()).firstResult();
				if (component != null) {
					if (!AccessUtil.hasAccess(getCurrentUser(), component, getScope())) {
						throw new ComponentRuntimeException("Not authorized");
					}
					XMLOutputter xmlOutputter = new XMLOutputter(Format.getPrettyFormat());
					ByteArrayOutputStream bs = new ByteArrayOutputStream();
					try (GZIPOutputStream zip = new GZIPOutputStream(bs)) {
						xmlOutputter.output(component.toXml(), zip);
					}
					log.info("Backup of project " + component.getName() + " done.");
					return bs.toByteArray();
				}
				throw new ComponentRuntimeException("Project not found: " + locator);
			});
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	public boolean restoreProjectBackup(String locator, byte[] config) throws WebServiceException {
		return restoreProjectBackup(locator, config, ScheduleImport.guarded);
	}

	public boolean restoreProjectBackup(String locator, byte[] config, ScheduleImport schedules) throws WebServiceException {
		try (InputStream input = new ByteArrayInputStream(config)) {
			return restoreProjectBackup(locator, input, schedules);
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	public boolean restoreProjectBackup(String locator, InputStream config) throws WebServiceException {
		return restoreProjectBackup(locator, config, ScheduleImport.guarded);
	}

	/** Restores a project from its file; {@code schedules} says how the jobs' schedules are taken (Project.ScheduleImport). */
	public boolean restoreProjectBackup(String locator, InputStream config, ScheduleImport schedules) throws WebServiceException {
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		List<String> largest = new ArrayList<>(); // for the message should the database refuse a component's XML
		try {
			return executeWrite(() -> {
				Element element;
				try (GZIPInputStream gzip = new GZIPInputStream(config)) {
					element = XMLUtil.saxBuilder().build(gzip).getRootElement().detach();
				}
				element = selectProject(element, locator);
				element.setAttribute("name", locator);
				largest.addAll(XmlStorage.largestComponents(element, 3));
				Project result = null;
				try {
					result = (Project) getEntityManager().createQuery("from Project project where lower(project.name) = :name")
							.setParameter("name", locator.toLowerCase()).getSingleResult();
					if (!AccessUtil.hasAccess(getCurrentUser(), result, getScope())) {
						throw new ComponentRuntimeException("Not authorized");
					}
				} catch (NoResultException e) {
					if (getCurrentUser().hasRole(getRole())) {
						result = new Project();
						getEntityManager().persist(result);
					} else {
						throw new ComponentRuntimeException("Not authorized");
					}
				}
				Project imported = importProject(element, false, result, schedules);
				Locator loc = new Locator().add(locator);
				// the engine gets the active components only, as at startup (the file has inactive ones too)
				ConfigManager.getInstance().add(loc, imported.getETLXML());
				applyImportedSchedules(imported);
				log.info("Project " + loc.getRootName() + " restore done.");
				return true;
			});
		} catch (Exception e) {
			String explained = XmlStorage.explain(e, "project " + locator, largest);
			if (explained != null) {
				log.error("Restore of project " + locator + ": " + explained, e);
				throw new WebServiceException(new ComponentRuntimeException(explained)); // without the cause: callers report the root cause's text
			}
			throw new WebServiceException(e);
		}
	}

	/**
	 * Imports a project's XML as {@link #restoreProjectBackup} does, but only to see whether it goes through: the engine
	 * and the scheduler are left alone and the import is rolled back. Under JTA the caller's transaction holds the
	 * import: the caller marks it rollback-only once this returns (a failure rolls it back by itself). Throws what the
	 * restore would fail with. The caller checks the permission: nothing is saved.
	 */
	public void checkProjectImport(String locator, Element element) throws Exception {
		element.setAttribute("name", locator);
		dryRun = true;
		try {
			executeTransaction(() -> {
				List<Project> existing = getEntityManager().createQuery("from Project project where lower(project.name) = :name", Project.class)
						.setParameter("name", locator.toLowerCase()).getResultList();
				Project target = existing.isEmpty() ? new Project() : existing.get(0);
				if (!existing.isEmpty() && !AccessUtil.hasAccess(getCurrentUser(), target, getScope())) {
					throw new ComponentRuntimeException("Not authorized");
				}
				if (existing.isEmpty()) {
					getEntityManager().persist(target);
				}
				importProject(element, false, target, ScheduleImport.guarded);
				return null;
			}, false);
		} finally {
			dryRun = false;
		}
	}

	/**
	 * The project to restore from a file's root element: a single project as it is; from the project module's export
	 * ({@code project_selection}) its only project, or, when it holds several, the one named {@code locator}.
	 */
	static Element selectProject(Element root, String locator) throws ComponentRuntimeException {
		if (!root.getName().equals("project_selection")) {
			return root;
		}
		List<Element> projects = root.getChildren("project");
		if (projects.isEmpty()) {
			throw new ComponentRuntimeException("The file holds no project");
		}
		if (projects.size() == 1) {
			return projects.get(0).detach();
		}
		for (Element project : projects) {
			if (locator.equalsIgnoreCase(project.getAttributeValue("name"))) {
				return project.detach();
			}
		}
		throw new ComponentRuntimeException("The file holds " + projects.size() + " projects (" + String.join(", ", projectNames(projects))
				+ "), none named " + locator);
	}

	private static List<String> projectNames(List<Element> projects) {
		return projects.stream().map(p -> p.getAttributeValue("name")).toList();
	}

	/**
	 * A project file split into one file per project, in the file's order, by project name: each a project file of its
	 * own as {@link #restoreProjectBackup} reads it. A file of a single project gives one entry.
	 */
	public static Map<String, byte[]> splitProjectFile(byte[] data) throws Exception {
		Element root;
		try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data))) {
			root = XMLUtil.saxBuilder().build(gzip).getRootElement().detach();
		}
		List<Element> projects = root.getName().equals("project_selection") ? new ArrayList<>(root.getChildren("project")) : List.of(root);
		if (projects.isEmpty()) {
			throw new ComponentRuntimeException("The file holds no project");
		}
		Map<String, byte[]> files = new LinkedHashMap<>();
		XMLOutputter xmlOutputter = new XMLOutputter(Format.getPrettyFormat());
		for (Element project : projects) {
			String name = project.getAttributeValue("name");
			if (name == null || name.isBlank()) {
				throw new ComponentRuntimeException("The file holds a project without a name");
			}
			if (files.keySet().stream().anyMatch(name::equalsIgnoreCase)) {
				throw new ComponentRuntimeException("The file holds the project " + name + " twice");
			}
			ByteArrayOutputStream bs = new ByteArrayOutputStream();
			try (GZIPOutputStream zip = new GZIPOutputStream(bs)) {
				xmlOutputter.output(new Document(project.detach()), zip);
			}
			files.put(name, bs.toByteArray());
		}
		return files;
	}

	/**
	 * The scheduler follows the jobs whose schedule the restore took from the file (mode {@code file}), as for a job saved
	 * in the editor: scheduled ones by their interval, services started at once (TaskController.applySchedule); not while
	 * scheduled jobs are switched off (colibri.etl.cron.enabled=false).
	 */
	private void applyImportedSchedules(Project imported) {
		if (imported.getScheduledByImport().isEmpty()) {
			return;
		}
		TaskController taskController = TaskController.instance();
		ColibriUser user = getEntityManager().find(ColibriUser.class, getCurrentUser().getId());
		for (Job job : imported.getScheduledByImport()) {
			log.info("Project " + imported.getName() + ", job " + job.getName() + ": schedule from the file, "
					+ (Boolean.TRUE.equals(job.getIsManual()) || job.describeOwnRun() == null ? "manual" : job.describeOwnRun()));
			taskController.applySchedule(job, true, user);
		}
	}

	public StreamResultDescriptor getOlapBackup(String locator) throws WebServiceException {
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		StreamResultDescriptor d = new StreamResultDescriptor();
		try {
			return executeReadOnly(() -> {
				Locator l = Locator.parse(locator);
				if (!l.isRoot()) {
					CriteriaQuery<Connection> hqlCriteria = getSession().getCriteriaBuilder().createQuery("from Connection", Connection.class);
					EntityCriteria<Connection> criteria = new EntityCriteria<>(getEntityManager(), hqlCriteria);
					criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("name"), l.getName()));
					Join<?, ?> project = criteria.addJoin(null, "project", JoinType.INNER);
					criteria.addPredicate(criteria.b().equal(project.get("name"), l.getRootName()));
					Connection component = getSession().createQuery(criteria.applyCriteria()).getSingleResult();
					if (component != null) {
						if (!AccessUtil.hasAccess(getCurrentUser(), component, getScope())) {
							throw new ComponentRuntimeException("Not authorized");
						}
						IOLAPConnection etlOlapConnection = component.getEtlOlapConnection();
						File f = prepareOlapBackup(etlOlapConnection.getDatabase(), etlOlapConnection.open(),
								Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared"));
						if (f != null) {
							d.setResult(new DataHandler(new FileDataSource(f)));
							d.setFilename(f.getAbsolutePath());
						} else {
							throw new ComponentRuntimeException("Backup file not found");
						}
						log.info("Backup of olap database for locator " + locator + " done.");
						return d;
					}
					throw new ComponentRuntimeException("Connection not found: " + locator);
				} else {
					IConnection olapConnection = ConnectionManager.getInstance().getConnection(null);
					olapConnection.open();
					File f = prepareOlapBackup(l.getName(), olapConnection, Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared"));
					if (f != null) {
						d.setResult(new DataHandler(new FileDataSource(f)));
						d.setFilename(f.getAbsolutePath());
					} else {
						throw new ComponentRuntimeException("Backup file not found");
					}
					log.info("Backup of olap database for locator " + locator + " done.");
					return d;
				}
			});
		} catch (Exception e) {
			d.setValid(false);
			d.setErrorMessage(e.getMessage());
			return d;
		}
	}

	public boolean restoreOlapBackup(String locator, InputStream data) throws WebServiceException {
		if (data == null) {
			throw new WebServiceException(new ComponentRuntimeException("No data"));
		}
		if (!getCurrentUser().hasRole(getRole())) {
			throw new WebServiceException(new ComponentRuntimeException("Not authorized"));
		}
		try {
			return executeWrite(() -> {
				Locator l = Locator.parse(locator);
				if (!l.isRoot()) {
					CriteriaQuery<Connection> hqlCriteria = getSession().getCriteriaBuilder().createQuery("from Connection", Connection.class);
					EntityCriteria<Connection> criteria = new EntityCriteria<>(getEntityManager(), hqlCriteria);
					criteria.addPredicate(criteria.b().equal(criteria.getRoot().get("name"), l.getName()));
					Join<?, ?> project = criteria.addJoin(null, "project", JoinType.INNER);
					criteria.addPredicate(criteria.b().equal(project.get("name"), l.getRootName()));
					Connection component = getSession().createQuery(criteria.applyCriteria()).getSingleResult();
					if (component != null) {
						if (!AccessUtil.hasAccess(getCurrentUser(), component, getScope())) {
							throw new ComponentRuntimeException("Not authorized");
						}
						IOLAPConnection etlOlapConnection = component.getEtlOlapConnection();
						restoreOlapBackup(etlOlapConnection.getDatabase(), etlOlapConnection.open(), data,
								Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared"));
						log.info("Restore of olap database for locator " + locator + " done.");
						return true;
					}
					throw new ComponentRuntimeException("Connection not found: " + locator);
				}
				IConnection olapConnection = ConnectionManager.getInstance().getConnection(null);
				olapConnection.open();
				restoreOlapBackup(l.getName(), olapConnection, data, Settings.getInstance().getExternalProperties().getProperty("colibri.olap.shared"));
				log.info("Restore of olap database for locator " + locator + " done.");
				return true;
			});
		} catch (Exception e) {
			throw new WebServiceException(e);
		}
	}

	/**
	 * Everything that refers to a project's components and the project, before the project is deleted: each component
	 * as for its own deletion (dependents first, connections last), the dashboards with their views, then the project's
	 * stores, viewers, components and dashboards. Used by the project lists and the ETL REST API.
	 */
	/**
	 * Removes everything that refers to a project's components, set-based by project (since 2026-10-20): per component,
	 * with all of them loaded, a large project (hundreds of views with their layouts) ran past the transaction
	 * timeout. What it removes is what {@link #preRemoveComponent} removes for each component, then
	 * {@link #preRemoveProject}. The caller takes the project out of the engine (ConfigManager) only after this: a store's
	 * table is dropped through the connection it was written with, which can be one of the project.
	 */
	public void preRemoveProjectWithComponents(Project project) {
		UndoRecorder.off(); // a whole project comes back from its backup
		EntityManager manager = getEntityManager();
		Long id = project.getId();
		String components = "(select id from component where project_id = :id)";
		// running and queued executions only: stopping waits per execution
		List<Long> running = manager
				.createQuery("select e.id from ExecutionInfo e where e.component.project.id = :id and e.status in (:statusList)", Long.class)
				.setParameter("id", id).setParameter("statusList", Arrays.asList(ResultCodes.Codes.statusQueued, ResultCodes.Codes.statusRunning))
				.getResultList();
		for (Long executionId : running) {
			Executor.getInstance().forceStop(executionId);
		}
		String executions = "(select id from executioninfo where component_id in " + components + ")";
		for (String sql : List.of("delete from executionmessage where executioninfo_id in " + executions,
				"delete from executiondetail where executioninfo_id in " + executions,
				"delete from executioninfo where component_id in " + components,
				"delete from componenthistory where component_id in " + components,
				"delete from componentoutput where component_id in " + components,
				"delete from component_colibrigroup where component_id in " + components,
				// views and dashboard views
				"delete from chartviewsetting where view_id in " + components,
				"delete from elementaccess where element_id in (select id from dynamicelement where view_id in " + components + ")",
				"delete from dynamicelement where view_id in " + components,
				"delete from dashboard_colibrigroup where dashboard_id in (select id from dashboard where project_id = :id)")) {
			manager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
		}
		// the connections' dimensions, and the connections' use by other projects' views and dashboards
		List<Long> dimIds = manager.createQuery("select d.id from ManagedDimension d where d.connection.project.id = :id", Long.class)
				.setParameter("id", id).getResultList();
		if (!dimIds.isEmpty()) {
			preRemoveDimensions(dimIds);
			manager.createNativeQuery("delete from manageddimension where id in :ids").setParameter("ids", dimIds).executeUpdate();
		}
		String connections = "(select id from component where project_id = :id and dtype = " + ComponentTypes.CONNECTION + ")";
		manager.createNativeQuery("update component set connection_id = null where connection_id in " + connections).setParameter("id", id)
				.executeUpdate();
		manager.createNativeQuery("update dashboard set connection_id = null where connection_id in " + connections).setParameter("id", id)
				.executeUpdate();
		preRemoveProject(project);
		// loaded components and dimensions refer to what is gone: the caller removes the project freshly found
		manager.clear();
	}

	/** A project that was inactive when the server started is unknown to the engine, and so are its connections. */
	private void provideToEngine(Project project) {
		try {
			Locator locator = new Locator().add(project.getName());
			if (ConfigManager.getInstance().get(locator) == null) {
				ConfigManager.getInstance().add(locator, project.getETLXML(true));
			}
		} catch (Exception e) {
			log.warn("The connections of project " + project.getName() + " are not available for its store cleanup: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public void preRemoveProject(Project project) {
		EntityManager manager = getEntityManager();
		Long id = project.getId();
		List<Long> storeIds = manager.createQuery("select id from StoreInfo where project.id = :id", Long.class).setParameter("id", id).getResultList();
		if (!storeIds.isEmpty()) {
			provideToEngine(project);
		}
		// remove store data
		for (Long sid : storeIds) {
			try {
				StoreInfo info = manager.find(StoreInfo.class, sid);
				info.dropData();
				manager.detach(info);
				// and from the store manager's in-memory cache, else a project restored under the same name finds a store without row
				Arc.container().instance(com.proclos.colibriweb.system.ColibriStoreManager.class).get().forget(info);
			} catch (Exception e) {
				log.warn("Error in store cleanup :", e);
			}
		}
		if (!storeIds.isEmpty()) {
			// remove stores
			try {
				manager.createNativeQuery("delete from storeinfo where id in :sid").setParameter("sid", storeIds).executeUpdate();
			} catch (Exception e) {
				log.error("Could not delete datastore: " + Errors.describe(e), Errors.internal(e));
			}
		}

		// remove viewers
		try {
			manager.createNativeQuery("delete from project_colibrigroup cg where cg.project_id = :id").setParameter("id", id).executeUpdate();
		} catch (Exception e) {
			log.error("Could not delete project shared groups: " + Errors.describe(e), Errors.internal(e));
		}
		// remove components and dashboards: they refer to each other (a dashboard to its connection, a dashboard view to
		// its dashboard), so the dashboards' connection goes first
		try {
			manager.createNativeQuery("update dashboard set connection_id = null where project_id = :id").setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from component where project_id = :id").setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from dashboard where project_id = :id").setParameter("id", id).executeUpdate();
		} catch (Exception e) {
			log.error("Could not delete project components: " + Errors.describe(e), Errors.internal(e));
		}
	}

	public void preRemoveComponent(ISelectionItem component) {
		preRemoveComponent(component, true);
	}

	public ISelectionItem preRemoveComponent(ISelectionItem component, boolean detach) {
		component = HibernateUtil.unproxy(component);
		List<Long> executionIds = getEntityManager().createQuery("select id from ExecutionInfo where component.id = :id", Long.class)
				.setParameter("id", component.getId()).getResultList();
		for (Long id : executionIds) {
			Executor.getInstance().forceStop(id);
		}
		EntityManager manager = getEntityManager();
		Long id = component.getId();

		// remove etl dependant components
		try {
			manager.createNativeQuery("delete from executionmessage where executioninfo_id in (select id from executioninfo where component_id = :id)")
					.setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from executiondetail where executioninfo_id in (select id from executioninfo where component_id = :id)")
					.setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from executioninfo where component_id = :id").setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from componenthistory ch where ch.component_id = :id").setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from componentoutput co where co.component_id = :id").setParameter("id", id).executeUpdate();
			manager.createNativeQuery("delete from component_colibrigroup cg where cg.component_id = :id").setParameter("id", id).executeUpdate();
		} catch (Exception e) {
			log.error("Could not delete etl dependant components: " + Errors.describe(e), Errors.internal(e));
		}

		if (component instanceof Connection) {
			// remove managed dimension info
			try {
				List<Long> dimIds = getEntityManager().createQuery("select id from ManagedDimension where connection.id = :id", Long.class)
						.setParameter("id", id).getResultList();
				if (!dimIds.isEmpty()) {
					preRemoveDimensions(dimIds);
					manager.createNativeQuery("delete from manageddimension where id in :ids").setParameter("ids", dimIds).executeUpdate();
					// unlink connection from views
					manager.createNativeQuery("update component set connection_id = null where connection_id = :id").setParameter("id", id).executeUpdate();
					// unlink connections from dashboards
					manager.createNativeQuery("update dashboard set connection_id = null where connection_id = :id").setParameter("id", id).executeUpdate();
				}
			} catch (Exception e) {
				log.error("Could not delete connection dependant components: " + Errors.describe(e), Errors.internal(e));
			}
		}

		if (component instanceof View) {
			// remove dynamic element info
			try {
				manager.createNativeQuery("delete from chartviewsetting where view_id = :id").setParameter("id", id).executeUpdate();
				manager.createNativeQuery("delete from elementaccess where element_id in (select id from dynamicelement where view_id = :id)")
						.setParameter("id", id).executeUpdate();
				manager.createNativeQuery("delete from dynamicelement where view_id = :id").setParameter("id", id).executeUpdate();
			} catch (Exception e) {
				log.error("Could not delete view dependant components: " + Errors.describe(e), Errors.internal(e));
			}
		}

		if (component instanceof Dashboard) {
			// remove managed dimension info
			try {
				manager.createNativeQuery("delete from dashboard_colibrigroup cg where cg.dashboard_id = :id").setParameter("id", id).executeUpdate();
			} catch (Exception e) {
				log.error("Could not delete dashboard dependant components: " + Errors.describe(e), Errors.internal(e));
			}
		}
		if (detach) {
			getEntityManager().detach(component);
		}
		return component;
	}

	public void preRemoveDimensions(List<Long> dimIds) {
		EntityManager manager = getEntityManager();
		// manager.createNativeQuery("delete from elementaccess where dimension_id in
		// :ids").setParameter("ids", dimIds).executeUpdate();
		manager.createNativeQuery("delete from elementaccess where dimension_id in (select id from dimensionaccess where dimension_id in (:ids))")
				.setParameter("ids", dimIds).executeUpdate();
		manager.createNativeQuery("delete from elementaccess where element_id in (select id from dynamicelement where dimension_id in (:ids))")
				.setParameter("ids", dimIds).executeUpdate();
		manager.createNativeQuery("delete from dimensionaccess where dimension_id in :ids").setParameter("ids", dimIds).executeUpdate();
		manager.createNativeQuery("delete from dynamicelement where dimension_id in :ids").setParameter("ids", dimIds).executeUpdate();
		manager.createNativeQuery("delete from managedattribute where dimension_id in :ids").setParameter("ids", dimIds).executeUpdate();
	}

	private Set<Long> removeETLComponent(List<? extends ISelectionItem> components, Instant date, boolean etlOnly) {
		Set<Long> toRemove = new HashSet<>();
		for (ISelectionItem component : components) {
			if (component.getModificationDate() != null && !component.isNew() && date.isAfter(component.getModificationDate())) {
				if (component instanceof Connection) {
					Connection c = (Connection) component;
					if (c.isOlap()) {
						continue; // do not remove olap connection, since they are shared with OLAP part.
					}
				}
				preRemoveComponent(component);
				// info("Deleting "+component.getClass().getName()+" "+component.getName()+"
				// "+component.getId());
				toRemove.add(component.getId());
			}
		}
		if (!toRemove.isEmpty()) { // remove from list
			Iterator<? extends ISelectionItem> iterator = components.iterator();
			while (iterator.hasNext()) {
				if (toRemove.contains(iterator.next().getId())) {
					iterator.remove();
				}
			}
		}
		return toRemove;
	}

	/** A dry run ({@link #checkProjectImport}): the import's log lines are left out, nothing of it is kept. */
	private boolean dryRun;

	private final List<String> lastAccessChanges = new ArrayList<>();

	/** The access changes of the last import ({@link #importProject}): viewer groups added or removed, groups missing here. */
	public List<String> getLastAccessChanges() {
		return List.copyOf(lastAccessChanges);
	}

	private final List<String> lastPendingClearances = new ArrayList<>();

	/**
	 * The new jobs the last import made manual although the file runs them by itself (guarded mode), each as
	 * "job: how the file runs it"; they are marked on the job until someone clears them.
	 */
	public List<String> getLastPendingClearances() {
		return List.copyOf(lastPendingClearances);
	}

	public Project importProject(Element element, boolean etlOnly, Project projectUI) throws Exception {
		return importProject(element, etlOnly, projectUI, ScheduleImport.guarded);
	}

	public Project importProject(Element element, boolean etlOnly, Project projectUI, ScheduleImport schedules) throws Exception {
		return executeWrite(() -> {
			UndoRecorder.off(); // a whole project: there is the backup
			Instant importDate = Instant.now();
			String projectName = element.getAttributeValue("name");
			projectUI.setActive(true);
			projectUI.setName(projectName);
			projectUI.setContactPerson(getCurrentUser().getCompleteName());
			projectUI.setContactOnError(getCurrentUser().getEmail());
			projectUI.setModificator(getManagedUser());
			getEntityManager().persist(projectUI);
			// who sees the project, its dashboards and views follows the file: report what that changes (readiness B5)
			lastAccessChanges.clear();
			projectUI.setScheduleImport(schedules);
			AccessChanges.collect(lastAccessChanges, () -> {
				projectUI.fromXml(element, getEntityManager());
				return null;
			});
			for (String change : dryRun ? List.<String>of() : lastAccessChanges) {
				log.info("Import of project " + projectName + ", access: " + change);
			}
			// guarded import: what the file runs by itself and this installation does not (yet)
			lastPendingClearances.clear();
			for (Job job : projectUI.getPendingByImport()) {
				String clearance = job.getName() + ": the file runs it " + job.describeOwnRun();
				lastPendingClearances.add(clearance);
				if (!dryRun) {
					log.info("Import of project " + projectName + ", job " + clearance + "; manual here until cleared");
				}
			}
			for (String note : dryRun ? List.<String>of() : projectUI.getScheduleNotes()) {
				log.info("Import of project " + projectName + ", " + note);
			}
			if (projectUI.getCreator() == null) {
				projectUI.setCreator(getManagedUser());
			}
			List<Long> toRemove = new ArrayList<>();
			projectUI.preparePersist(getEntityManager(), true);
			getEntityManager().flush();
			if (!etlOnly) {
				toRemove.addAll(removeETLComponent(projectUI.getViews(), importDate, etlOnly));
			}
			toRemove.addAll(removeETLComponent(projectUI.getJobs(), importDate, etlOnly));
			toRemove.addAll(removeETLComponent(projectUI.getLoads(), importDate, etlOnly));
			toRemove.addAll(removeETLComponent(projectUI.getTransforms(), importDate, etlOnly));
			toRemove.addAll(removeETLComponent(projectUI.getExtracts(), importDate, etlOnly));
			toRemove.addAll(removeETLComponent(projectUI.getConnections(), importDate, etlOnly));
			List<Long> dashRemove = new ArrayList<>();
			if (!etlOnly) {
				for (Dashboard d : projectUI.getDashboards()) {
					toRemove.addAll(removeETLComponent(d.getViews(), importDate, etlOnly));
				}
				dashRemove.addAll(removeETLComponent(projectUI.getDashboards(), importDate, etlOnly));
			}
			if (!toRemove.isEmpty()) {
				getEntityManager().createNativeQuery("delete from component where id in :ids").setParameter("ids", toRemove).executeUpdate();
			}
			if (!dashRemove.isEmpty()) {
				getEntityManager().createNativeQuery("delete from dashboard where id in :ids").setParameter("ids", dashRemove).executeUpdate();
			}
			if (!etlOnly) {
				// the file's layouts carry the source installation's dynIds; the dynamic elements have their ids here now
				StoredLayoutRepair.run(getEntityManager(), projectUI.getId(), (dryRun ? "Validation of project " : "Import of project ") + projectName, false);
			}
			return projectUI;
		});
	}

	public File prepareOlapBackup(String dbName, IConnection olap, String paloShared) throws Exception {
		File downloadFile = OlapAPI.prepareOlapBackup(dbName, olap, paloShared);
		log.info("Backup of olap database " + dbName + " done.");
		return downloadFile;
	}

	public boolean restoreOlapBackup(String dbName, IConnection backend, InputStream input, String paloShared) throws Exception {
		return OlapAPI.restoreOlapBackup(dbName, backend, input, paloShared);
	}

	/** The portal's groups with their members ({@link PortalSync}): all, or those named in {@code contentFilter}. */
	public byte[] getPortalBackup(List<String> contentFilter) throws Exception {
		return Extensions.portalSync().backup(getEntityManager(), contentFilter);
	}

	public boolean restorePortalBackup(byte[] data, boolean removeOutdated) throws Exception {
		return executeWrite(() -> {
			Extensions.portalSync().restore(getEntityManager(), data, removeOutdated);
			return true;
		});
	}

	public boolean restorePortalBackup(InputStream data, boolean removeOutdated) throws Exception {
		return restorePortalBackup(org.apache.commons.io.IOUtils.toByteArray(data), removeOutdated);
	}

	public Session getSession() {
		return getEntityManager().unwrap(Session.class);
	}

}
