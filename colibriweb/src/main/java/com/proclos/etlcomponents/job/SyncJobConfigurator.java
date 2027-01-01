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

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.Locator;

public class SyncJobConfigurator extends RemoteJobConfigurator {

	protected void setLocators() throws ConfigurationException {
		// nothing to do
	}

	public List<String> getProjects() {
		List<String> result = new ArrayList<>();
		Element projects = getXML().getChild("sync").getChild("projects");
		if (projects != null) {
			for (Element e : projects.getChildren()) {
				result.add(e.getValue());
			}
		}
		return result;
	}

	public List<Locator> getOlapData() {
		List<Locator> result = new ArrayList<>();
		Element olapdata = getXML().getChild("sync").getChild("olapdata");
		if (olapdata != null) {
			List<Element> names = olapdata.getChildren("database");
			for (Element p : names) {
				result.add(new Locator().add(p.getTextTrim()));
			}
		}
		return result;
	}

	public List<String> getUserGroups() {
		List<String> result = new ArrayList<>();
		Element projects = getXML().getChild("sync").getChild("users");
		if (projects != null) {
			for (Element e : projects.getChildren()) {
				result.add(e.getValue());
			}
		}
		return result;
	}

	public List<String> getPortalEntities() {
		List<String> result = null;
		Element portal = getXML().getChild("sync").getChild("portal");
		if (portal != null) {
			result = new ArrayList<>();
			for (Element e : portal.getChildren()) {
				result.add(e.getValue());
			}
		}
		return result;
	}

	/** LocalToRemote (the default) or RemoteToLocal. */
	public String getDirection() {
		return getXML().getChild("sync").getAttributeValue("direction", "LocalToRemote");
	}

	/** How the target takes the projects' job schedules: guarded (the default) or file. */
	public String getSchedules() {
		String schedules = getXML().getChild("sync").getAttributeValue("schedules");
		return schedules != null && !schedules.isBlank() ? schedules : "guarded";
	}

}
