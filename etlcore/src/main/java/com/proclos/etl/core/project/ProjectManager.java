/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.core.project;

import java.util.ArrayList;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;

public class ProjectManager extends Manager {

	private ArrayList<IProject> orderedProjects = new ArrayList<IProject>();
	private static final Logger log = LogManager.getLogger(ProjectManager.class);

	public ProjectManager() {
	}

	public IProject add(IComponent project) throws ComponentRuntimeException {
		if (project instanceof IProject) {
			IProject old = (IProject) super.add(project);
			orderedProjects.remove(old);
			orderedProjects.add((IProject) project);
			return old;
		}
		throw new ComponentRuntimeException("Failed to add component: not a project");
	}

	public IProject get(String name) {
		if (name != null)
			return (IProject) super.get(name);
		else {
			log.error("Failure: No Projectname is set! Please use <project name=\"someName\">");
		}
		return null;
	}

	public IProject remove(String name) {
		if (name != null) {
			IProject project = (IProject) super.remove(name);
			if (project != null) {
				orderedProjects.remove(project);
				return project;
			}
		}
		return null;
	}

	public IProject[] getAll() {
		return orderedProjects.toArray(new IProject[orderedProjects.size()]);
	}

	public IProject add(Element config) throws CreationException, ComponentRuntimeException {
		String type = config.getAttributeValue("type", "default");
		IProject project = ComponentFactory.getInstance().createProject(type, this, config);
		add(project);
		return project;
	}

	public void clear() {
		super.clear();
		orderedProjects.clear();
	}

	public String getName() {
		return ITypes.Projects;
	}
}
