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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.context.IContext.CacheReuse;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.ITreeProcessor;
import com.proclos.etl.core.source.processor.IdProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.SQLUtil;

/**
 * Abstract base implementation for a component
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Component extends Locatable implements IComponent {

	private IConfigurator configurator;
	private HashMap<String, IManager> managers = new HashMap<String, IManager>();
	private boolean isDirty = false;
	private volatile ExecutionTimer.Account timeAccount;
	private String persistenceSignature;

	/**
	 * Created on first use, when the component is registered in its context for the execution details, so every component
	 * that was charged time gets a detail row (job steps included). Null outside a context.
	 */
	@Override
	public ExecutionTimer.Account getTimeAccount() {
		ExecutionTimer.Account account = timeAccount;
		if (account == null && getContext() != null) {
			synchronized (this) {
				account = timeAccount;
				if (account == null) {
					account = new ExecutionTimer.Account();
					getContext().registerTimedComponent(this);
					timeAccount = account;
				}
			}
		}
		return account;
	}

	public void setConfigurator(IConfigurator configurator) {
		this.configurator = configurator;
	}

	protected IRelationalConnection getInternalConnection(Locator locator) throws ComponentRuntimeException {
		try {
			return getContext() == null ? InternalConnectionManager.getInstance().getGlobalConnection(InternalConnectionManager.temporaryConnection)
					: getContext().getState().getInternalConnection();
		} catch (ConfigurationException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public IConfigurator getConfigurator() {
		return configurator;
	}

	public Properties getParameter() {
		return getConfigurator().getParameter();
	}

	/**
	 * adds a {@link IManager manager} to this component with the specified {@link IManager.LookupModes lookup} mode.
	 * 
	 * @param manager the manager
	 * @param mode    the mode
	 */
	protected void addManager(IManager manager, IManager.LookupModes mode) {
		manager.setLocator(getLocator().clone().add(manager.getName()), getContext());
		manager.setLookupMode(mode);
		managers.put(manager.getName(), manager);
	}

	/**
	 * adds a {@link IManager manager} to this component.
	 * 
	 * @param manager the manager
	 */
	protected void addManager(IManager manager) {
		addManager(manager, IManager.LookupModes.Name);
	}

	/**
	 * clears all {@link IManager managers} of this component.
	 */
	protected void clearManagers() {
		for (IManager manager : managers.values()) {
			manager.clear();
		}
		managers.clear();
	}

	public IManager getManager(String type) {
		if (type == null)
			return null;
		return managers.get(type);
	}

	public IManager[] getManagers() {
		return managers.values().toArray(new IManager[managers.values().size()]);
	}

	/**
	 * gets the value of a parameter
	 * 
	 * @param name         the name of the parameter
	 * @param defaultValue the default value returned when the parameter is not set.
	 * @return the parameter value
	 * @throws ConfigurationException
	 */
	protected String getParameter(String name, String defaultValue) throws ConfigurationException {
		// use this method for backwards compatibility reason!!
		return getConfigurator().getParameter(name, defaultValue);
	}

	public ArrayList<IComponent> getDependencies(ArrayList<IComponent> list, boolean recursive) {
		IManager[] managers = getManagers();
		for (IManager manager : managers) {
			IComponent[] components = manager.getAll();
			for (IComponent component : components) {
				if (!list.contains(component)) {
					list.add(component);
					if (recursive)
						list = component.getDependencies(list, recursive);
				}
			}
		}
		return list;
	}

	public ArrayList<IComponent> getDependencies() {
		return getDependencies(new ArrayList<IComponent>(), true);
	}

	public void setDirty() {
		isDirty = true;
	}

	public boolean isDirty(boolean checkDependencies) {
		if (!isDirty) {
			if (checkDependencies) {
				ArrayList<IComponent> dependencies = getDependencies(new ArrayList<IComponent>(), true);
				for (IComponent dependency : dependencies) {
					if (dependency.isDirty(false))
						return true;
				}
			}
		}
		return isDirty;
	}

	protected Map<String, String> getResolvedVariablesAssignment(IComponent component) throws ConfigurationException {
		Map<String, String> variablesAssignment = new LinkedHashMap<String, String>();
		for (String s : component.getConfigurator().getResolvedVariables()) {
			String value = component.getConfigurator().getVariables().getProperty(s);
			if (value == null)
				value = component.getConfigurator().getParameter().getProperty(s);
			if (value == null)
				throw new ConfigurationException("Variable " + s + " not found in component " + component.getName());
			variablesAssignment.put(s, value);
		}
		return variablesAssignment;
	}

	@SuppressWarnings("resource")
	protected IContext getRootExecutionContext() {
		IContext executionRootContext = getContext();
		if (executionRootContext != null) {
			while (!executionRootContext.getBaseContextName().equals(IContext.defaultName)) {
				executionRootContext = ContextManager.getInstance().get(executionRootContext.getBaseContextName());
			}
		}
		return executionRootContext;
	}

	protected void init() throws InitializationException {
		try {
			clearManagers();
			getConfigurator().configure();
			setName(getConfigurator().getName());
			setLocator(getConfigurator().getLocator().clone().add(getName()), getConfigurator().getContext());
		} catch (Exception e) {
			throw new InitializationException(e);
		} finally { // ensure that name / locator is set, even if something bad happens in configure.
			setName(getConfigurator().getName());
			setLocator(getConfigurator().getLocator().clone().add(getName()), getConfigurator().getContext());
		}
	}

	protected void postInit() throws InitializationException {
		// do nothing here. subclasses may do something here
	}

	public void initialize() throws InitializationException {
		init();
		postInit();
	}

	public void test() throws ComponentRuntimeException {
		// do nothing here
	}

	public Element getComponentDescription() throws ConfigurationException {
		Element root = new Element("invalid");
		try {
			root.setName(getLocator().getType());
			root.setAttribute("type", getConfigurator().getXML().getAttributeValue("type"));
			root.setAttribute("name", getName());
			Element description = new Element("description");
			description.setText(getConfigurator().getXML().getChildTextTrim("comment"));
			root.addContent(description);

			IProject project = ((IProject) getContext().getComponent(getLocator().getRootLocator()));
			if (this.getLocator().getType().equals("function")) {
				List<IComponent> usesList = this.getDependencies(new ArrayList<IComponent>(), false);
				if (!usesList.isEmpty()) {
					Element dependencies = new Element("uses");
					for (IComponent c : usesList) {
						Element uses = new Element(c.getLocator().getType());
						uses.setText(c.getLocator().getName());
						dependencies.addContent(uses);
					}
					root.addContent(dependencies);
				}
			} else {

				List<String> directDeps = project.getDirectDependencies(this.getLocator().toString(), true);

				if (!directDeps.isEmpty()) {
					Element dependencies = new Element("uses");
					for (String dep : directDeps) {
						Locator depLoc = Locator.parse(dep);
						Element uses = new Element(depLoc.getType());
						uses.setText(depLoc.getName());
						dependencies.addContent(uses);
					}
					root.addContent(dependencies);
				}
			}
			if (!getLocator().isRoot()) {
				List<String> usedByList = project.getDirectDependents(getLocator().toString(), true);
				if (usedByList != null && !usedByList.isEmpty()) {
					Element dependants = new Element("usedby");
					for (String c : usedByList) {
						Element usedBy = new Element(Locator.parse(c).getType());
						usedBy.setText(Locator.parse(c).getName());
						dependants.addContent(usedBy);
					}
					root.addContent(dependants);
				}
			}
			Element rawXML = new Element("xml");
			rawXML.addContent(getConfigurator().getXML().cloneContent());
			root.addContent(rawXML);
		} catch (Exception e) {
			throw new ConfigurationException(e);
		}
		return root;
	}

	public int compareTo(IComponent argument) {
		return getName().compareTo(argument.getName());
	}

	public ITreeProcessor initTreeProcessor(ITreeProcessor processor, IProcessor.Facets facet) throws ComponentRuntimeException {
		initProcessor(processor, facet);
		return processor;
	}

	public IProcessor initProcessor(IProcessor processor, IProcessor.Facets facet) throws ComponentRuntimeException {
		if (!processor.isInitialized() || processor.getFacet() == null) { // initialize this processor for this component
			processor.setOwner(this);
			processor.setFacet(facet);
			if (getContext() != null) {
				getContext().registerProcessor(processor); // register this processor unless the FACET is CONNECTION. In this case it will have to be re-initialized by a extract, transform, load or job
			}
			if (!processor.isInitialized())
				processor.initialize();
		} else {
			if (processor.getFacet().equals(Facets.CONNECTION) && !this.equals(processor.getOwner())) { // reinitialize a processor delivered by a connection for this component.
				processor.setOwner(this);
				processor.setFacet(facet);
				if (getContext() != null) {
					getContext().registerProcessor(processor);
				}
			} else { // processor is already initialized. Init an ID-Processor for this component with the given Facet to allow it to be used again (e.g. as input processor)
				return initProcessor(new IdProcessor(processor), facet);
			}
		}
		return processor;
	}

	protected String getPersistentSignature(boolean explicitCache, Logger log) throws ComponentRuntimeException {
		if (persistenceSignature == null) {
			CacheReuse cacheReuse = getContext().getCacheReuse();
			if (CacheReuse.ALL.equals(cacheReuse) || (CacheReuse.EXPLICIT.equals(cacheReuse) && explicitCache)) {
				log.debug("Calculating persistent signature...");
				try {
					List<IComponent> dependencies = getDependencies();
					Map<String, String> variablesAssignment = getResolvedVariablesAssignment(this);
					for (String key : variablesAssignment.keySet()) {
						log.debug("Variable assignment found in " + this.getName() + " - " + key + ":" + variablesAssignment.get(key));
					}
					for (IComponent c : dependencies) {
						Map<String, String> childVariablesAssignment = getResolvedVariablesAssignment(c);
						for (String key : childVariablesAssignment.keySet()) {
							log.debug("Variable assignment found in " + c.getName() + " - " + key + ":" + childVariablesAssignment.get(key));
						}
						variablesAssignment.putAll(childVariablesAssignment);
					}
					StringBuffer buffer = new StringBuffer();
					for (String s : variablesAssignment.keySet()) {
						String value = variablesAssignment.get(s);
						buffer.append(s + "=" + value + ";");
					}
					String schema = getLocator().getPersistentSchema();
					String name = getLocator().getName();
					// extract and use schema suffixes but ignore context info
					if (schema != null && getLocator().getContext().length() < schema.length() && schema.startsWith(getLocator().getContext())) {
						// occurs currently in TableNormalisation and tree-based ViewSource
						schema = schema.substring(getLocator().getContext().length());
						name = schema + "." + name;
					}
					String contextKey = getRootExecutionContext().getState().getId() + "_&P_" + getLocator().getRootName() + "_&C_" + name; // reuse of cache within the project of this source across all contexts of the master execution
					persistenceSignature = NamingUtil.internal(contextKey);
					if (buffer.length() > 0) {
						persistenceSignature = persistenceSignature + "_" + buffer.toString();
					}
				} catch (ConfigurationException e) {
					throw new ComponentRuntimeException(e);
				}
			} else {
				persistenceSignature = NamingUtil.internal(getContextName() + "&" + getLocator().getPersistentName()); // reuse of cache of this source only within this particular context.
			}
		}
		return persistenceSignature;
	}

	protected String escapeName(String name) {
		try {
			return SQLUtil.quoteName(name, getInternalConnection(getLocator()).getIdentifierQuote());
		} catch (ComponentRuntimeException e) { // fallback to standard quote.
			return NamingUtil.escape(name);
		}
	}

}
