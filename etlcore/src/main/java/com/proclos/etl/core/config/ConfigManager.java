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

package com.proclos.etl.core.config;

import com.proclos.etl.core.util.Errors;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.EventSender;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.persistence.ConfigPersistor;
import com.proclos.etl.core.context.Context;
import com.proclos.etl.core.context.ContextFactory;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.project.ProjectManager;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Manager class for project definitions. Entire {@link com.proclos.etl.core.IProject projects} may be added or removed as well as single
 * {@link com.proclos.etl.core.component.IComponent components} within existing projects.
 * <p>
 * The ConfigManager is responsible for delivering up-to-date components to the application. If any changes in the underlying configuration of a component are made, this component
 * is recreated with the current configuration on the next request.
 * </p>
 * Validation of the configurations is also supported.
 * 
 * @author Christian Schwarzinger
 *
 */
public class ConfigManager extends EventSender {

	private static ConfigManager instance = null;
	private static final Logger log = LogManager.getLogger(ConfigManager.class);
	private ConfigPersistor persistor;
	private HashSet<String> dirtySet = new HashSet<String>();
	private ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
	private ProjectManager projectManager;
	private HashSet<String> cycleDetectionSet = new HashSet<String>();
	private boolean validateOnCreation;

	protected ConfigManager() {
		projectManager = new ProjectManager();
	}

	public ConfigManager(ConfigPersistor persistor) throws ConfigurationException {
		this();
		this.persistor = persistor;
		try {
			this.persistor.getPersistence().load();
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
	}

	/**
	 * gets the singleton instance of this ConfigManager
	 * 
	 * @return the productive instance
	 */
	public synchronized static final ConfigManager getInstance() throws ConfigurationException {
		if (instance == null) {
			instance = new ConfigManager();
			instance.load();
		}
		return instance;
	}

	public ConfigManager spawnReadOnlyInstance(Locator rootConfig) {
		ConfigManager contextInstance = new ConfigManager();
		try {
			lockDocument(true);
			IProject projectInDefaultContext = this.projectManager.get(rootConfig.getRootName());
			if (projectInDefaultContext != null)
				contextInstance.projectManager.add(projectInDefaultContext);
			contextInstance.persistor = new ConfigPersistor();
			// add read only clone of local project configuration
			Element project = this.persistor.getPersistence().getProject(rootConfig.getRootName());
			if (project == null) {
				project = ConfigManager.getInstance().get(rootConfig.getRootLocator());
			}
			if (project != null) {
				contextInstance.persistor.getPersistence().addProject(rootConfig.getRootName(), project.clone());
			}
		} catch (Exception e) {
			log.error("Error spawning read only instance of config manager: " + Errors.describe(e), Errors.internal(e));
		} finally {
			unlockDocument(true);
		}
		return contextInstance;
	}

	// not synchronized: a writer waiting in here for the readers would keep them from releasing the lock
	private void lockDocument(boolean readOnly) {
		if (readOnly) {
			lock.readLock().lock();
		} else {
			lock.writeLock().lock();
		}
	}

	private void unlockDocument(boolean readOnly) {
		if (readOnly) {
			lock.readLock().unlock();
		} else {
			lock.writeLock().unlock();
		}
	}

	protected void setDirty(Locator locator) throws ConfigurationException {
		try {
			Locator loc = locator.clone();
			// set project dirty only if project config is changed.
			if (loc.isRoot()) {
				dirtySet.add(loc.toString());
			}
			// set whole tree dirty up to project.
			else
				while (!loc.isRoot()) {
					if (loc.isComponent())
						dirtySet.add(loc.toString());
					loc.reduce();
				}
			// set project object dirty to force new dependency calculation
			IProject project = getProjectManager().get(locator.getRootName());
			if (project != null)
				project.invalidate();
		} catch (Exception e) {
			throw new ConfigurationException("Failed to set locator dirty: " + Errors.describe(e), e);
		}
	}

	private void save(Locator loc, Element rootConfig, boolean isDelete) throws Exception {
		setDirty(loc);
		persistor.getPersistence().update(loc, rootConfig); // update in mem persistence, so that we can find the element below.
		persistor.getPersistence().save(loc, rootConfig);
	}

	protected ConfigPersistor getPersistor() {
		return persistor;
	}

	private void setTidy(Locator locator) {
		Iterator<String> i = dirtySet.iterator();
		Vector<String> tidy = new Vector<String>();
		while (i.hasNext()) {
			String s = i.next();
			if (s.equals(locator.toString()) || s.startsWith(locator.toString() + ".")) // not "Sales 2" with "Sales"
				tidy.add(s);
		}
		dirtySet.removeAll(tidy);
	}

	private boolean isDirty(Locator locator) {
		return dirtySet.contains(locator.toString());
	}

	private Element getByName(Element parent, List<Element> list, String name) {
		Element element = null;
		for (int j = 0; j < list.size(); j++) {
			Element e = list.get(j);
			if (e.getAttributeValue("name", "default").trim().equals(name)) {
				element = e;
				break;
			}
		}
		return element;
	}

	private String getManagerName(Locator locator) {
		String name = locator.clone().reduce().getName();
		return name;
	}

	private String getComponentName(String manager) {
		return manager.substring(0, manager.length() - 1);
	}

	public synchronized int renameComponent(Locator loc, String newName) throws ConfigurationException {
		int dependentCount = 0;
		Locator originalLoc = loc.clone();
		/*
		 * backup old project configuration, because renameComponent (unlike the other methods) changes the in-memory variant directly a backup should be kept to restore if the rename
		 * fails e.g. no OLAP connection
		 */
		Element projectConfig = findElement(loc.getRootLocator());
		Element backUpConfig = projectConfig.clone();

		try {
			lockDocument(false);
			Element element = ConfigManager.getInstance().findElement(loc);
			if (loc.isRoot()) {
				loc.setRootName(newName);
			} else {
				loc.reduce();
				loc.add(newName);
			}
			element.setAttribute("name", newName);
			loc.setOrigin(originalLoc);
			add(loc, element);

		} catch (Exception e) {
			persistor.getPersistence().update(originalLoc.getRootLocator(), backUpConfig);
			throw new ConfigurationException(Errors.describe(e), e);
		} finally {
			unlockDocument(false);
		}
		return dependentCount;
	}

	public Element findElement(Locator locator) throws ConfigurationException {
		try {
			Vector<String> path = locator.getPath();
			List<Element> list = null;
			if (path.size() == 0) {
				throw new ConfigurationException("Locator cannot be empty.");
			}
			Element element = persistor.getPersistence().getProject((locator.getRootName()));
			if (element == null && path.size() > 1) {
				throw new ConfigurationException("Project " + locator.getRootName() + " not found");
			}
			list = null;
			String component = null;
			String manager = null;
			for (int i = 1; i < path.size(); i++) {
				if (i % 2 == 1) {
					manager = path.get(i);
					Element e = element.getChild(manager);
					if (e != null) { // manager exists
						list = e.getChildren(getComponentName(manager));
						element = e;
					} else {
						if (!ITypes.MainManagers.contains(manager))
							throw new ConfigurationException("Manager " + manager + " is not a valid manager name, only values "
									+ java.util.Arrays.asList(ITypes.MainManagers.values()) + " are allowed.");

						Element managerElement = new Element(manager);
						element.addContent(managerElement);
						element = managerElement;
						list = new ArrayList<Element>();
					}
				} else {
					component = path.get(i);
					element = getByName(element, list, component);
					if (element == null) {
						return null;
					}
				}
			}
			return element;
		} catch (Exception e) {
			throw new ConfigurationException("Failed to find element: " + Errors.describe(e), e);
		}
	}

	private void addElement(Locator locator, Element config) throws ConfigurationException {
		try {
			lockDocument(false);
			// check root tag of config
			if (!config.getName().equals(locator.getType()))
				throw new ConfigurationException("Root element " + config.getName() + " does not match to locator " + locator.getType());
			Element element = get(locator);
			Element project = null;
			if (locator.isRoot()) {
				project = config;
				getProjectManager().remove(locator.getRootName()); // Necessary if project with same name has already existed and initialised before
			} else {
				Element parent = findElement(locator.getParentLocator());
				Element e = findElement(locator);
				int index = -1;
				if (e != null) {
					index = e.getParentElement().indexOf(e);
					parent.removeContent(e);
				}
				if (parent != null) {
					config.detach();
					if (index == -1)
						parent.addContent(config);
					else
						parent.addContent(index, config);
					project = findElement(locator.getRootLocator());
				} else
					throw new ConfigurationException("Failed to locate config for: " + locator.getParentLocator().toString());
			}
			save(locator, project, false);
			fireConfigChanged(locator, element, config);
		} catch (Exception e) {
			throw new ConfigurationException("Failed to add element: " + Errors.describe(e), e);
		} finally {
			unlockDocument(false);
		}
	}

	/**
	 * Adds a configuration entity to this manager at the address denoted by the locator.
	 * 
	 * @param locator the address in project space, where the new configuration element should be added.
	 * @param config  the configuration element
	 * @return the old configuration element at the address of the locator or null, if there was no configuration at this address
	 */
	public synchronized Element add(Locator locator, Element config) throws ConfigurationException {
		Element element = findElement(locator);
		addElement(locator, config);
		return element;
	}

	/**
	 * Removes the configuration entity at the address denoted by the locator.
	 * 
	 * @param locator the address in project space, where the configuration should be removed.
	 * @return true if the element has been removed or false, if there was no configuration at this address.
	 */
	public synchronized boolean removeElement(Locator locator) throws ConfigurationException {
		try {
			lockDocument(false);
			Element element = findElement(locator);
			if (element != null) {
				Element project = null;
				if (!locator.isRoot()) {
					element.getParentElement().removeContent(element);
					project = findElement(locator.getRootLocator());
				} else {
					getProjectManager().remove(locator.getRootName());
				}
				save(locator, project, true);
				fireConfigChanged(locator, element, null);
				return true;
			}
			return false;
		} catch (Exception e) {
			throw new ConfigurationException("Failed to remove element: " + Errors.describe(e), e);
		} finally {
			unlockDocument(false);
		}
	}

	/**
	 * tries to get the configuration denoted by the locator and its parent locators and raises Exception if not found
	 * 
	 * @param locator the address in project space, where the configuration should be fetched from
	 * @throws ConfigurationException Readable Exception for the component which hasn't been found
	 */
	public void checkComponent(Locator locator) throws ConfigurationException {
		if (!locator.isRoot())
			checkComponent(locator.getParentLocator());
		if (locator.isComponent() && get(locator) == null)
			throw new ConfigurationException(locator.getDisplayName() + " not found.");
	}

	/**
	 * gets the configuration entity denoted by the locator.
	 * 
	 * @param locator the address in project space, where the configuration should be fetched from
	 * @return the configuration entity or null, if there is no configuration at this address.
	 */
	public Element get(Locator locator) throws ConfigurationException {
		Element result;
		result = findElement(locator);
		if (result != null) {
			result = result.clone();
		}
		return result;
	}

	/**
	 * gets the configuration entity denoted by the locator in a pretty printed human readable string representation.
	 * 
	 * @param locator the address in project space, where the configuration should be fetched from
	 * @return the configuration entity in string representation.
	 */
	public String getConfigurationString(Locator locator) throws ConfigurationException {
		StringWriter writer = new StringWriter();
		try {
			Document document = new Document();
			Element root = get(locator);
			if (root != null) {
				if (locator.isRoot()) // remove format tag of projects
					root.removeAttribute("format");
				document.setRootElement(root);
				XMLOutputter outputter = new XMLOutputter(Format.getPrettyFormat());
				outputter.output(document, writer);
			} else if (locator.toString().endsWith("headers.comment")) {
				Element header = new Element("header");
				header.setAttribute("name", "comment");
				Element comment = new Element("comment");
				header.addContent(comment);
				return XMLUtil.jdomToString(header);
			} else
				throw new ConfigurationException("Failed to get Component configuration: Component " + locator.toString() + " not found.");
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
		return writer.toString();
	}

	/**
	 * gets a specific {@link com.proclos.etl.core.context.IContext context} from an existing project
	 * 
	 * @param project the name of the project
	 * @param context the name of the context within the project
	 * @return the context object or the default context if no such context is found in the project
	 * @throws ConfigurationException, if configuration is faulty
	 */
	@SuppressWarnings("resource")
	public synchronized IContext getContext(String project, String context) throws ConfigurationException {
		try {
			// CSCHW projects manage their default contexts only. All runtime execution contexts (having unique ids) are managed by global context-manager, since projects may be updated during
			// executions.
			IContext c = (context == null || IContext.defaultName.equals(context)) ? getProject(project).getContext()
					: ContextManager.getInstance().get(context);
			if (c == null) {
				log.warn("Context " + context + " not found. Using default context instead.");
				c = getProject(project).getContext();
			}
			return (IContext) c;
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
	}

	private IProject provideDefaultContext(IProject project) throws CreationException {
		try {
			Element projectConfig = get(project.getLocator());
			Element variables = projectConfig.getChild(ITypes.Managers.variables.toString());
			// copy variables section from project.
			Element contextConfig = new Element(IContext.defaultName);
			if (variables != null) {
				contextConfig.addContent(variables.clone());
			}
			IContext context = ContextFactory.getInstance().newContext(Context.class.getCanonicalName(), project, contextConfig);
			context.setName(IContext.defaultName);
			context.setValidating(isValidateOnCreation());
			context.setConfigManager(this);
			project.setLocator(project.getLocator(), context);
			return project;
		} catch (Exception e) {
			throw new CreationException(Errors.describe(e), e);
		}
	}

	/**
	 * gets a {@link com.proclos.etl.core.project.IProject project} by name. The sub-components of the project are not initialized.
	 * 
	 * @param project the name of the project
	 * @return the project object
	 * @throws ConfigurationException, if there is no such project
	 */
	public synchronized IProject getProject(String project) throws ConfigurationException {
		try {
			IProject p = getProjectManager().get(project);
			Locator pl = Locator.parse(project);
			if ((p == null) || isDirty(pl)) {
				Element element = get(pl);
				if (element != null) {
					p = provideDefaultContext(getProjectManager().add(element));
					setTidy(pl);
					p.initProjectComponents();
				} else
					throw new ConfigurationException("Project " + project + " not found.");
			}
			return p;
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
	}

	private IComponent createComponent(Locator locator, IContext context, String managerName) throws ConfigurationException {
		String uname = locator.toString() + "@" + context.getName();
		try {
			if (!cycleDetectionSet.contains(uname)) {
				try {
					IComponent component = null;
					if (managerName.equals(ITypes.Sources) && locator.isBasicComponent()) { // dispatch generic source request to supported components
						IComponent result = createComponent(locator.clone().setManager(ITypes.Extracts), context, ITypes.Extracts);
						if (result == null)
							result = createComponent(locator.clone().setManager(ITypes.Transforms), context, ITypes.Transforms);
						return result;
					}
					Element element = get(locator);
					if (element != null) { // recreate from config
						IManager parentManager = context.getManager(managerName);
						// reset manager locator for embedded components.
						Locator loc = locator.clone().reduce();
						loc.setPersistentSchema(null);
						loc.setPersistentTable(null);
						parentManager.setLocator(loc, context);
						cycleDetectionSet.add(uname);
						component = parentManager.add(element);
						setTidy(locator);
					}
					return component;
				} catch (Exception e) {
					// Raise message with component type/name but not repeated for dependent components
					// Type/name not required if error occurred in validation, class ConfigValidator method validate
					if (e.getMessage() != null && (e.getMessage().startsWith("Configuration Error in") || e.getMessage().startsWith("Failed to validate")))
						throw new ConfigurationException(Errors.describe(e), e);
					else {
						if (Errors.isInternal(e)) {
							log.error("Configuration Error in " + locator.getDisplayName() + ": " + e, e); // a bug: its stack, once
						}
						throw new ConfigurationException("Configuration Error in " + locator.getDisplayName() + ": " + Errors.describe(e), e);
					}
				}
			} else
				throw new ConfigurationException("Cyclic Dependency detected for " + locator.getDisplayName());
		} finally {
			cycleDetectionSet.remove(uname);
		}
	}

	public synchronized IComponent getComponent(Locator locator, String context) throws ConfigurationException {
		if (locator == null) {
			throw new ConfigurationException("Cannot instatiate component from null-locator.");
		}
		String project = locator.getRootName();
		IComponent component = null;
		// special case project
		if (locator.isRoot()) {
			IProject p = getProject(project);
			return p;
		}
		String managerName = getManagerName(locator);
		IContext c = getContext(project, context);
		IManager manager = c.getManager(managerName);
		if (manager == null) {
			throw new ConfigurationException("Manager name '" + managerName + "' not valid in locator " + locator.toString());
		}
		component = manager.get(locator.toString());
		if ((component == null) || (isValidateOnCreation() && (isDirty(locator) || (component.isDirty(true))))) { // it does not exist or is dirty
			component = createComponent(locator, c, managerName);
		}
		if (component == null) {
			throw new ConfigurationException(locator.getType() + " " + locator.getName() + " not found.");
		}
		return component;
	}

	private Vector<String> getComponentNames(IComponent[] components) {
		Vector<String> names = new Vector<String>();
		for (IComponent c : components) {
			names.add(c.getName());
		}
		return names;
	}

	private List<String> getComponentNames(Locator locator) throws ConfigurationException {
		Vector<String> names = new Vector<String>();
		if (locator.isEmpty()) { // get available projects from config space
			for (String projectName : persistor.getPersistence().getProjects().keySet()) {
				names.add(projectName);
			}
		} else {
			// ensure that all components are initialized by forcing doing a project validation.
			// validate(locator.getRootLocator());
			IComponent component = getComponent(locator.clone().reduce(), IContext.defaultName);
			IManager manager = null;
			if (component instanceof IProject) { // get manager from context default
				manager = component.getContext().getManager(locator.getName());
			} else // directly get manager
				manager = component.getManager(locator.getName());
			if (manager != null) {
				names.addAll(getComponentNames(manager.getAll()));
			} else
				throw new ConfigurationException(locator.getType() + " " + locator.getName() + " not found.");
		}
		return names;
	}

	private Vector<String> getManagerNames(IManager[] managers) {
		Vector<String> names = new Vector<String>();
		for (IManager m : managers) {
			if (!m.isEmpty())
				names.add(m.getName());
		}
		return names;
	}

	private Vector<String> getManagerNames(Locator locator) throws ConfigurationException {
		IManager[] managers = null;
		IComponent component = null;
		try {
			component = getComponent(locator, IContext.defaultName);
			managers = component instanceof IProject ? component.getContext().getManagers() : component.getManagers();
		} catch (ConfigurationException e) { // may be a view. get by enclosing component manager.
			return new Vector<String>();
		}
		return getManagerNames(managers);
	}

	/**
	 * gets the names of all children hosted by the component or manager denoted by the locator
	 * 
	 * @param locator the address of a component or manager: e.g: "myProject.connections", "myProject.connections.myConnection". If null the root project manager is selected.
	 * @return an array of names
	 */
	public List<String> getNames(Locator locator) throws ConfigurationException {
		ArrayList<String> names = new ArrayList<String>();
		if (locator.isManager()) {
			// components of managers required:
			names.addAll(getComponentNames(locator));
		} else {
			// managers of component required:
			names.addAll(getManagerNames(locator));
		}
		return names;
	}

	/**
	 * gets the locators of all children hosted by the component or manager denoted by the locator
	 * 
	 * @param locator the path to a component or manager: e.g: "myProject.connections", "myProject.connections.myConnection". If null the root project manager is selected.
	 * @return an array of locators
	 */
	public Locator[] getLocators(Locator locator) throws ConfigurationException {
		List<String> names = getNames(locator);
		Locator[] locators = new Locator[names.size()];
		for (int i = 0; i < names.size(); i++) {
			locators[i] = locator.clone().add(names.get(i));
		}
		return locators;
	}

	/**
	 * invalidates all internally cached objects, which forces their recreation on their next request.
	 */
	public void invalidate() {
		// do a simple refresh strategy. Remove all existing components, which forces them to be re-created on next demand.
		getProjectManager().clear();
	}

	/**
	 * validates a configuration with respect to its xsd and instantiates all of its managers and components to check the dynamic references.
	 * 
	 * @param locator the address of of the configuration in project space.
	 * @throws ConfigurationException, if validation fails.
	 */
	public synchronized void validate(Locator locator) throws ConfigurationException {
		Locator loc = locator.clone();
		if (loc.isManager())
			loc.reduce();
		if (!loc.isEmpty())
			getComponent(loc, IContext.defaultName);
	}

	protected ConfigPersistor createPersistor() {
		return ConfigPersistor.getInstance();
	}

	protected void load() throws ConfigurationException {
		try {
			lockDocument(false);
			persistor = createPersistor();
			persistor.getPersistence().load();
		} catch (Exception e) {
			String msg = "Failed to load ETL projects repository: " + e.getMessage();
			log.error(msg);
			throw new ConfigurationException(msg, e);
		} finally {
			unlockDocument(false);
		}
	}

	public ProjectManager getProjectManager() {
		return projectManager;
	}

	public boolean isValidateOnCreation() {
		return validateOnCreation;
	}

	public void setValidateOnCreation(boolean validateOnCreation) {
		this.validateOnCreation = validateOnCreation;
	}

}
