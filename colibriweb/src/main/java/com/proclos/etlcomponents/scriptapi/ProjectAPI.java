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

package com.proclos.etlcomponents.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.util.List;

import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.system.ColibriStateManager;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.scriptapi.ScriptAPI;

/**
 * The settings of the project a job script runs in: its name and its contact.
 */
public class ProjectAPI extends ScriptAPI {

	public boolean isUsable(IComponent component) {
		return super.isUsable(component) && (component instanceof IJob);
	}

	public String getName() {
		return getProjectName();
	}

	/** the address to mail on errors ("Contact on error" of the project settings), null if none is set */
	public String getContactOnError() {
		String contact = getSetting("contactOnError");
		return contact != null && !contact.isBlank() ? contact.trim() : null;
	}

	/** the name of the contact person of the project settings */
	public String getContactPerson() {
		return getSetting("contactPerson");
	}

	private String getSetting(String field) {
		try {
			ColibriStateManager stateManager = (ColibriStateManager) StateManager.getInstance();
			List<String> result = stateManager.withEntityManager(manager -> {
				return manager.createQuery("select p." + field + " from " + Project.class.getName() + " p where p.name = :name", String.class)
						.setParameter("name", getProjectName()).getResultList();
			});
			return result.isEmpty() ? null : result.get(0);
		} catch (Exception e) {
			log.error("Unable to read the settings of project " + getProjectName() + ": " + Errors.describe(e), Errors.internal(e));
			return null;
		}
	}

}
