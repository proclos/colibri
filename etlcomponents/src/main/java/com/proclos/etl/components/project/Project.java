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

package com.proclos.etl.components.project;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.ITypes.Components;
import com.proclos.etl.core.component.ITypes.ComponentsManagers;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.source.IView;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Project extends Component implements IProject {

	private HashMap<String, List<String>> dependencyMapWithVariables = null;
	private static final Logger log = LogManager.getLogger(Project.class);

	public Project() {
		setConfigurator(new BasicConfigurator());
	}

	public void test() throws ComponentRuntimeException {
		// context to be tested in is set and all components are already initialized by ConfigManager via Executor calling ConfigManager#getComponent
		super.test();
		// test all loads of the project
		for (IComponent load : getContext().getManager(ITypes.Loads).getAll()) {
			load.test();
		}
	}

	public List<IComponent> getModelComponents() {
		ArrayList<IComponent> result = new ArrayList<IComponent>();
		for (IComponent connection : getContext().getManager(ITypes.Connections).getAll())
			result.add(connection);
		for (IComponent extract : getContext().getManager(ITypes.Extracts).getAll())
			result.add(extract);
		for (IComponent transform : getContext().getManager(ITypes.Transforms).getAll())
			result.add(transform);
		for (IComponent load : getContext().getManager(ITypes.Loads).getAll())
			result.add(load);
		for (IComponent job : getContext().getManager(ITypes.Jobs).getAll())
			result.add(job);
		return result;
	}

	private String getBaseComponent(IComponent component) {
		if (component instanceof IView) {// use base source of view, since view is no independent component from project view.
			IView view = ((IView) component);
			return view.getBaseSource() != null ? view.getBaseSource().getLocator().toString() : null;
		} else {
			return component.getLocator().toString();
		}
	}

	protected Map<String, List<String>> getDependencyMap() {

		if (dependencyMapWithVariables == null) {
			Set<String> components = new HashSet<>();
			Set<String> dependencies = new HashSet<>();
			HashMap<String, List<String>> dependencyMap = new HashMap<String, List<String>>();
			for (IComponent c : getModelComponents()) {
				ArrayList<String> qnames = new ArrayList<String>();
				for (IComponent d : c.getDependencies(new ArrayList<IComponent>(), false)) {
					// functions are not part of this dependency map, but the dependencies of the functions have to be considered
					if (d instanceof IFunction) {
						for (IComponent dfun : d.getDependencies(new ArrayList<IComponent>(), false)) {
							if (dfun instanceof IFunction) {
							}
							// ToDo: a function may currently not have a dependency on a function.
							else {// all other Components / Variables defined with Script-API
								String baseLoc = getBaseComponent(d);
								if (baseLoc != null) {
									qnames.add(getBaseComponent(dfun));
								}
							}
						}
					} else { // all other Components / Variables defined with Script-API
						String baseLoc = getBaseComponent(d);
						if (baseLoc != null) {
							qnames.add(getBaseComponent(d));
						}
					}
				}
				dependencyMap.put(c.getLocator().toString(), qnames);
				components.add(c.getLocator().toString());
				dependencies.addAll(qnames);
			}

			// if needed collect the variables as well
			try {
				// use new variable resolvement by configurator
				for (IComponent c : getModelComponents()) {
					Set<Object> varPerComponent = new HashSet<Object>();
					varPerComponent.addAll(c.getConfigurator().getResolvedVariables());
					varPerComponent.addAll(c.getConfigurator().getOwnVariables().keySet()); // also consider own variables in job
					for (Object v : varPerComponent) {
						String s = v.toString();
						Locator variableLoc = getLocator().clone().add(ITypes.Managers.variables.toString()).add(s);
						List<String> deps = dependencyMap.get(c.getLocator().toString());
						if (deps == null) {
							deps = new ArrayList<String>();
							dependencyMap.put(c.getLocator().toString(), deps);
						}
						deps.add(variableLoc.toString());
					}
				}
			} catch (Exception e) {
				log.error("Error while computing dependents for variables: " + Errors.describe(e), Errors.internal(e));
			}
			// project has dependencies on all components, which are not dependencies
			components.removeAll(dependencies);
			dependencyMap.put(getLocator().toString(), new ArrayList<>(components));

			this.dependencyMapWithVariables = dependencyMap;
		}
		return dependencyMapWithVariables;
	}

	private List<String> checkVariables(List<String> deps, boolean withVariables) {
		if (deps == null) {
			// if the component is not valid it will not show in the dependency map
			return new ArrayList<String>();
		} else if (withVariables) {
			return deps;
		} else {
			List<String> depsNoVariables = new ArrayList<String>();
			for (String s : deps) {
				if (!Locator.parse(s).getManager().equals(ITypes.Managers.variables.toString())) {
					depsNoVariables.add(s);
				}
			}
			return depsNoVariables;
		}
	}

	private List<String> getDirectDependencies(Map<String, List<String>> map, String qname, boolean withVariables) {
		return checkVariables(map.get(qname), withVariables);
	}

	public List<String> getDirectDependencies(String qname, boolean includeVariables) {
		return getDirectDependencies(getDependencyMap(), qname, includeVariables);
	}

	public Map<String, List<String>> getAllDependencies(String qname, boolean includeVariables) {
		return getAllDependencies(getDependencyMap(), qname, includeVariables);

	}

	private Map<String, List<String>> getAllDependencies(Map<String, List<String>> map, String qname, boolean includeVariables) {
		HashMap<String, List<String>> result = new HashMap<String, List<String>>();
		List<String> directDeps = getDirectDependencies(map, qname, includeVariables);
		if (directDeps != null) {
			result.put(qname, directDeps);
			// get the dependencies of each dependent component
			for (String n : directDeps) {
				// if (!getConnectionMap().containsKey(n))
				result.putAll(getAllDependencies(map, n, includeVariables));
			}
		}
		return result;
	}

	private List<String> getDirectDependents(Map<String, List<String>> map, String qname, boolean includeVariables) {
		List<String> out = new ArrayList<String>();
		for (String k : map.keySet()) {
			List<String> someDeps = checkVariables(map.get(k), includeVariables);
			if (someDeps.contains(qname)) {
				out.add(k);
			}
		}
		return out;
	}

	public List<String> getDirectDependents(String qname, boolean includeVariables) {
		return getDirectDependents(getDependencyMap(), qname, includeVariables);
	}

	private Map<String, List<String>> getAllDependents(Map<String, List<String>> map, String qname, boolean includeVariables) {
		HashMap<String, List<String>> result = new HashMap<String, List<String>>();
		// direct dependents
		List<String> out = getDirectDependents(map, qname, includeVariables);
		result.put(qname, out);
		// get the dependents of each dependent component
		for (String k : out) {
			// if (!getConnectionMap().containsKey(k) )
			result.putAll(getAllDependents(map, k, includeVariables));
		}
		return result;
	}

	public Map<String, List<String>> getAllDependents(String qname, boolean includeVariables) {
		return getAllDependents(getDependencyMap(), qname, includeVariables);
	}

	@Override
	public List<Locator> initProjectComponents() throws ConfigurationException {
		// check all components and their dependencies
		List<Locator> invalidComponents = new ArrayList<Locator>();
		Locator loc = getLocator();
		// set context of project when used as component (e.g. for testing)
		Element e = getContext().getConfigManager().findElement(loc);
		List<Element> managers = e.getChildren();
		for (int i = 0; i < managers.size(); i++) {
			Element m = managers.get(i);
			String managerName = m.getName();
			// test if manager specifies a component for performance reason (skip variables, headers)
			try {
				ComponentsManagers.valueOf(managerName);
			} catch (IllegalArgumentException ex) {
				continue;
			}
			List<Element> components = m.getChildren();
			for (int j = 0; j < components.size(); j++) {
				Element c = components.get(j);
				Locator subloc = null;
				try {
					// test if element specifies a component
					Components.valueOf(c.getName());
					// instantiate this component
					subloc = loc.clone().add(managerName).add(c.getAttributeValue("name"));
					getContext().getConfigManager().getComponent(subloc, getContextName());
				} catch (Exception ce) {
					invalidComponents.add(subloc);
				}
			}
		}
		return invalidComponents;
	}

	public void invalidate() throws InitializationException {
		// reinit to reload the components model in the contextManager and empty the maps
		try {
			this.dependencyMapWithVariables = null;
			getConfigurator().getParameter().clear();
			getConfigurator().getVariables().clear();
			getConfigurator().configure();
			if (getContext() != null) {
				for (IManager m : getContext().getManagers()) {
					m.clear();
				}
			}
			initProjectComponents();
		} catch (Exception e) {
			throw new InitializationException("Failed to invalidate: " + Errors.describe(e), e);
		}

	}

	public void init() throws InitializationException {
		try {
			super.init();
			this.dependencyMapWithVariables = null;
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
