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

package com.proclos.etl.core.config.persistence;

import java.util.HashMap;
import java.util.Map;

import org.jdom2.Element;

import com.proclos.etl.core.component.Locator;

public abstract class AbstractConfigPersistence implements IConfigPersistence {

	private Map<String, Element> projects = new HashMap<String, Element>();

	public final void addProject(String name, Element config) {
		projects.put(name, config);
	}

	public final Element removeProject(String name) {
		return projects.remove(name);
	}

	public final Element getProject(String name) {
		return projects.get(name);
	}

	public final Map<String, Element> getProjects() {
		return projects;
	}

	public final void update(Locator loc, Element project) {
		updateMaps(loc, project);
	}

	protected final void updateMaps(Locator loc, Element project) {
		if (project == null) {
			removeProject(loc.getRootName());
		} else {
			if (loc.getOrigin() != null)
				removeProject(loc.getOrigin().getRootName());

			removeProject(loc.getRootName());
			addProject(project.getAttributeValue("name"), project);
		}
	}

}
