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

package com.proclos.etlcomponents.job;

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.InputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.etl.Project.ScheduleImport;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.service.StreamResultDescriptor;
import com.proclos.colibriweb.service.SyncUtil;
import com.proclos.colibriweb.system.ColibriStateManager;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.util.Tuple;
import com.proclos.etlcomponents.job.RemoteHandler.RemoteSession;

public class SyncJob extends Component implements IJob {

	private static final Logger log = LogManager.getLogger(SyncJob.class);

	public SyncJob() {
		setConfigurator(new SyncJobConfigurator());
	}

	public SyncJobConfigurator getConfigurator() {
		return (SyncJobConfigurator) super.getConfigurator();
	}

	@Override
	public void execute() {
		if (isExecutable()) {
			RemoteSession session = null;
			RemoteConfig config = getConfigurator().getRemoteConfig();
			RemoteHandler handler = new RemoteHandler(config, log, getContext().getState());
			try {
				final RemoteSession currentSession = handler.init();
				session = currentSession;
				ColibriStateManager stateManager = (ColibriStateManager) StateManager.getInstance();
				stateManager.withEntityManager(managedEntityManager -> {
					try {
						ColibriUser user = ColibriUser.findByUsername(managedEntityManager, getContext().getState().getUserName());
						SyncUtil localService = new SyncUtil(managedEntityManager, user);
						String direction = getConfigurator().getDirection();
						switch (direction) {
							case "LocalToRemote": {
								for (String p : getConfigurator().getProjects()) {
									byte[] zip = localService.getProjectBackup(p);
									handler.restore(currentSession, p, zip, getConfigurator().getSchedules());
								}
								for (String group : getConfigurator().getUserGroups()) {
									byte[] zip = localService.getUserBackup(group, null);
									handler.restoreUsers(currentSession, zip);
								}
								for (Locator l : getConfigurator().getOlapData()) {
									StreamResultDescriptor d = localService.getOlapBackup(l.toString());
									if (d.getFilename() == null) {
										throw new ComponentRuntimeException("Backup of the OLAP database " + l + " failed: " + d.getErrorMessage());
									}
									try {
										handler.restoreDB(currentSession, d.getFilename(), l);
									} finally {
										File toDelete = new File(d.getFilename());
										toDelete.delete();
									}
								}
								if (getConfigurator().getPortalEntities() != null) {
									byte[] zip = localService.getPortalBackup(getConfigurator().getPortalEntities());
									handler.restorePortal(currentSession, zip); // we never remove company groups when syncing to remote
								}
								break;
							}
							case "RemoteToLocal": {
								for (String p : getConfigurator().getProjects()) {
									byte[] zip = handler.backup(currentSession, p);
									localService.restoreProjectBackup(p, zip, ScheduleImport.parse(getConfigurator().getSchedules()));
									for (String clearance : localService.getLastPendingClearances()) {
										log.info("Project " + p + ", job " + clearance + "; manual here until cleared");
									}
								}
								for (String group : getConfigurator().getUserGroups()) {
									byte[] zip = handler.backupUsers(currentSession, group);
									localService.restoreUserBackup(zip);
								}
								for (Locator l : getConfigurator().getOlapData()) {
									Tuple<InputStream, String> d = handler.backupDB(currentSession, l.getName());
									try (InputStream input = d.getFirst()) {
										localService.restoreOlapBackup(l.toString(), input);
									} finally {
										handler.finalizeBackupDB(currentSession, d.getSecond());
									}
								}
								if (getConfigurator().getPortalEntities() != null) {
									byte[] zip = handler.backupPortal(currentSession, getConfigurator().getPortalEntities());
									localService.restorePortalBackup(zip, getConfigurator().getPortalEntities().isEmpty()); // remove outdated only on full sync
								}
								break;
							}
							default:
								break;
						}
						return null;
					} catch (Exception e) {
						throw new RuntimeException(e);
					}
				});

			} catch (Exception e) {
				getContext().fail(log, "Failed to run sync job " + getName() + ": " + Errors.describe(e), e);
			}
		}
	}

	@Override
	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	@Override
	public boolean isParallel() {
		return true;
	}

	@Override
	public boolean isExternal() {
		return false;
	}

}
