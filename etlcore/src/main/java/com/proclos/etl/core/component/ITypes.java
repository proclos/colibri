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

package com.proclos.etl.core.component;

/**
 * Defines the available Types of {@link IComponent Components} and {@link IManager Managers}. For each component type there exists an associated Interface. For each manager type a
 * component can define a manager, which manages all sub-components of this type.
 */
public interface ITypes {

	/**
	 * The available component types.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum Components {
		connection, extract, transform, load, job, project;

		public static boolean contains(String component) {
			try {
				valueOf(component);
				return true;
			} catch (Exception e) {
				return false;
			}
		}
	}

	/**
	 * The available component types.
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum ComponentsManagers {
		connections, extracts, transforms, loads, jobs;

		public static boolean contains(String component) {
			try {
				valueOf(component);
				return true;
			} catch (Exception e) {
				return false;
			}
		}
	}

	/**
	 * The available manager types
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	public static enum Managers {
		projects, connections, extracts, transforms, loads, jobs, functions, variables, sources;

		public static boolean contains(String manager) {
			try {
				valueOf(manager);
				return true;
			} catch (Exception e) {
				return false;
			}
		}

		public String componentName() {
			return this.toString().substring(0, this.toString().length() - 1);
		}
	}

	public static enum MainManagers {
		connections, extracts, transforms, loads, jobs, variables, headers;

		public static boolean contains(String manager) {
			try {
				valueOf(manager);
				return true;
			} catch (Exception e) {
				return false;
			}
		}
	}

	// the following are available for backwards compatibility and will be probably removed in the future
	public static final String Projects = Managers.projects.toString();
	public static final String Connections = Managers.connections.toString();
	public static final String Extracts = Managers.extracts.toString();
	public static final String Transforms = Managers.transforms.toString();
	public static final String Loads = Managers.loads.toString();
	public static final String Jobs = Managers.jobs.toString();
	public static final String Functions = Managers.functions.toString();
	public static final String Contexts = Managers.variables.toString();
	public static final String Sources = Managers.sources.toString();
	public static final String Variables = Managers.variables.toString();
	public static final String Executions = "executions";
	public static final String Any = "any";

	public static String getComponentName(String managerName) {
		return managerName.substring(0, managerName.length() - 1);
	}
}
