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

package com.proclos.colibriweb.editors.etl;

import com.proclos.etl.core.util.Errors;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;

import com.proclos.colibriweb.editors.PanelHelper;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.modules.IModule;
import com.proclos.colibriweb.modules.etl.OLAPManager;
import com.proclos.colibriweb.modules.user.AccountModule;
import com.proclos.colibriweb.modules.user.GroupModule;
import com.proclos.colibriweb.modules.user.RoleModule;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.system.SystemStatus;
import com.proclos.colibriweb.system.TaskController;
import com.proclos.colibriweb.system.UserSession;
import com.proclos.colibriweb.system.config.ConfigProxy;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.etl.core.execution.Executor;
import com.proclos.joc.IConnection;
import com.proclos.etl.core.olap.ConnectionManager;

import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.logging.Log;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@Named("etlAdminEditor")
@ViewScoped
public class ETLAdminEditor implements Serializable {

	private static final Logger log = LogManager.getLogger(ETLAdminEditor.class);

	private static final long serialVersionUID = 480603624137386438L;

	@Inject
	ScopeProvider scopeProvider;

	@Inject
	protected EntityManager entityManager;

	@Inject
	protected TaskController taskController;

	@Inject
	protected Security security;

	@Inject
	protected UserSession userSession;

	@Inject
	protected SyncUtil syncUtil;

	@Inject
	protected SystemStatus systemStatus;

	public final static String USER = "User";
	public final static String SETTINGS = "Settings";
	public final static String OLAP = "Olap";
	public final static String INFO = "System";

	private String activeArea = USER;

	private PanelHelper entityEditor = null;
	private IModule<?> activeModule = null;
	private List<IModule<?>> modules = null;

	// special OLAP functionality
	private OLAPManager manager = null;
	private File downloadFile;

	// the System page: one reading, taken when the page opens and on refresh
	private SystemStatus.Snapshot status;
	private List<SystemStatus.UserSessions> activeUsers;

	public PanelHelper getEntityEditor() {
		if (entityEditor == null) {
			entityEditor = new PanelHelper(false, null, "entityEditor", "entityEditor");
		}
		return entityEditor;
	}

	public String getActiveArea() {
		return activeArea;
	}

	public void setActiveArea(String area) {
		this.activeArea = area;
		if (INFO.equals(area)) {
			refreshStatus();
		}
		if (entityEditor != null) {
			entityEditor.setPanelExpanded(false);
		}
		Arc.container().instance(AccountModule.class).get().getEditor().getUserPanel().setPanelExpanded(false);
		Arc.container().instance(GroupModule.class).get().getEditor().getGroupPanel().setPanelExpanded(false);
		Arc.container().instance(RoleModule.class).get().getEditor().getRolePanel().setPanelExpanded(false);
	}

	/** The System page's reading (see {@link SystemStatus}). */
	public SystemStatus.Snapshot getStatus() {
		if (status == null) {
			refreshStatus();
		}
		return status;
	}

	public List<SystemStatus.UserSessions> getActiveUsers() {
		if (activeUsers == null) {
			refreshStatus();
		}
		return activeUsers;
	}

	public void refreshStatus() {
		status = systemStatus.snapshot();
		activeUsers = systemStatus.activeUsers();
	}

	public List<String> getAreas() {
		return Arrays.asList(USER, SETTINGS, OLAP, INFO);
	}

	public List<IModule<?>> getAdministrableModules() {
		if (modules == null) {
			List<ConfigProxy> configs = scopeProvider.getAdminstrableModulesConfig(scopeProvider.getDefaultScope().getName());
			modules = new ArrayList<>();
			for (ConfigProxy c : configs) {
				InstanceHandle<IModule<?>> beanHandle = Arc.container().instance(c.getModuleName());
				if (beanHandle.isAvailable()) {
					IModule<?> module = beanHandle.get();
					modules.add(module);
				}
			}
		}
		return modules;
	}

	public IModule<?> getActiveModule() {
		return activeModule;
	}

	public void setActiveModuleIndex(Integer index) {
		setActiveModule(getAdministrableModules().get(index));
	}

	public void setActiveModule(IModule<?> activeModule) {
		this.activeModule = activeModule;
	}

	public String getEditorType() {
		if (activeModule != null && activeModule.getModuleConfig().getEditor() != null) {
			return activeModule.getModuleConfig().getEditor();
		}
		return "selectionItemEditor";
	}

	private IConnection getOlapConnection() {
		return ConnectionManager.getInstance().getConnection(null); // we use and manage only global default connection
	}

	public OLAPManager getOlapManager() {
		if (manager == null) {
			try {
				manager = new OLAPManager(getOlapConnection());
			} catch (Exception e) {
				Log.error(e);
			}
		}
		return manager;
	}

	protected ColibriUser getCurrentUser() {
		try {
			return userSession.getCurrentUser();
		} catch (Exception e) {
			return null;
		}
	}

	public void prepareBackup() {
		downloadFile = null;
		String database = "";
		try {
			database = getOlapManager().getSelectedDatabase();
			downloadFile = syncUtil.prepareOlapBackup(database, getOlapConnection(), taskController.getPaloShared());
		} catch (Exception e) {
			getOlapManager().error("Failed to backup " + database + ": " + Errors.describe(e));
		}
	}

	public StreamedContent getBackup() {
		if (downloadFile != null) {
			try {
				FileInputStream stream = new FileInputStream(downloadFile);
				return DefaultStreamedContent.builder().stream(() -> stream).name(downloadFile.getName()).contentType("application/zip").build();
			} catch (Exception e) {
				getOlapManager().error("Failed to backup: " + Errors.describe(e));
			} finally {
				deleteBackupFile();
			}
		}
		return null;
	}

	public void restore(InputStream input, String database) {
		String paloShared = taskController.getPaloShared();
		boolean success = false;
		try {
			success = syncUtil.restoreOlapBackup(database, getOlapConnection(), input, paloShared);
		} catch (Exception e) {
			log.warn("ETLAdminEditor.restore failed: " + Errors.describe(e), e);
			getOlapManager().error("Failed to restore: " + Errors.describe(e));
		} finally {
			if (success) {
				getOlapManager().info("Database Restore done.");
			}
		}
	}

	public void restore(FileUploadEvent event) {
		try {
			restore(event.getFile().getInputStream(), getOlapManager().getSelectedDatabase());
			getOlapManager().refresh();
		} catch (Exception e) {
			getOlapManager().error("Failed to restore: " + Errors.describe(e));
		}
	}

	public File getBackupFile() {
		return downloadFile;
	}

	public void deleteBackupFile() {
		if (downloadFile != null) {
			downloadFile.delete();
			downloadFile = null;
		}
	}

	public void restartOlap() {
		IConnection connection = getOlapConnection();
		connection.save(true);
		connection.shutdownServer();
		getOlapManager().info(connection.isEmbedded() ? "OLAP databases saved and unloaded, preload started."
				: connection.supports(com.proclos.joc.JocCapability.LOCAL_FILES) ? "The fluxolap server saved its databases." : "OLAP server restarted.");
	}

	public void killAllJobs() {
		Executor.getInstance().stopAll();
		getOlapManager().info("All ETL jobs stopped.");
		refreshStatus();
	}

	public void rebootETLExecutor() {
		Executor.getInstance().reboot();
		getOlapManager().info("ETL executor restarted.");
		refreshStatus();
	}

	@Transactional
	public void closeEntityEditor() {
		getEntityEditor().setPanelExpanded(false);
		if (getActiveModule() != null && getActiveModule().getEditor().isManaged()) {
			if (entityManager.contains(getActiveModule().getEditor().getInstance())) {
				entityManager.refresh(getActiveModule().getEditor().getInstance());
			}
			getActiveModule().getEditor().clear();
		}

	}

	public void open(Integer activeModuleIndex, Long entityId) {
		setActiveModuleIndex(activeModuleIndex);
		getActiveModule().getEditor().select(entityId);
		getEntityEditor().setPanelExpanded(true);
	}

	public void create(Integer activeModuleIndex) {
		setActiveModuleIndex(activeModuleIndex);
		getActiveModule().getEditor().createNewInstance(null);
		getEntityEditor().setPanelExpanded(true);
	}

	public boolean isPanelExpanded() {
		return getEntityEditor().getExpanded();
	}

	public void takeScope() {
		security.checkNavigation(scopeProvider.getScopeById(ScopeProvider.ETL).getName(), Security.ADMIN);
		userSession.setCurrentScope(scopeProvider.getScopeById(ScopeProvider.ETL));
	}

}
