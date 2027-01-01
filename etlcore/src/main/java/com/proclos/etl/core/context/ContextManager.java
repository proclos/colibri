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

package com.proclos.etl.core.context;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.jdom2.Element;

import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Manager;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionState;

/**
 * Manager class for {@link IContext Contexts}
 * 
 * @author Christian Schwarzinger
 *
 */
public class ContextManager extends Manager {

	private static final Logger log = LogManager.getLogger(ContextManager.class);
	private static int contextNumber = 0;
	private static final ContextManager instance = new ContextManager();

	public static final ContextManager getInstance() {
		return instance;
	}

	/**
	 * provides a newly created context, which inherits all variables from its parent
	 * 
	 * @param parentName the name of the parent context
	 * @param childName  the name of the child context
	 * @return the newly created context
	 * @throws CreationException
	 */
	public synchronized IContext provide(IContext parentContext, String projectName, ExecutionState state) throws CreationException, ComponentRuntimeException {
		contextNumber++;
		if (parentContext != null) {
			if (!parentContext.getLocator().getRootName().equals(projectName)) { // cycle detection
				IContext executionRootContext = parentContext;
				while (!executionRootContext.getBaseContextName().equals(IContext.defaultName)) {
					executionRootContext = ContextManager.getInstance().get(executionRootContext.getBaseContextName());
					if (executionRootContext.getLocator().getRootName().equals(projectName)) {
						throw new ComponentRuntimeException("Cyclic dependency of external project calls detected.");
					}
				}
			}
			IContext childContext = ContextFactory.getInstance().newContext(parentContext.getClass().getCanonicalName(), parentContext,
					String.valueOf(contextNumber));
			// spawn local read only runtime config manager to protect runtime context from changes in global config during executions
			childContext.getLocator().setRootName(projectName);
			childContext.setConfigManager(parentContext.getConfigManager().spawnReadOnlyInstance(childContext.getLocator().getRootLocator()));
			if (!parentContext.isDefault())
				parentContext.addChildContext(childContext); // cschw: do not append to default project context, since it will not be used or cleared there
			childContext.setBaseContextName(parentContext.getName());
			childContext.getVariables().putAll(parentContext.getVariables());
			childContext.setState(state);
			childContext.getComponentExecutionParameter().putAll(parentContext.getComponentExecutionParameter());
			add(childContext);
			return childContext;
		} else
			throw new CreationException("Context does not exist.");
	}

	/**
	 * gets a context by name
	 */
	public IContext get(String name) {
		if (name == null) {
			name = IContext.defaultName;
		}
		return (IContext) super.get(name);
	}

	private void removeContextFromParent(IContext context) {
		if (context != null) {
			IContext parent = get(context.getBaseContextName());
			if (parent != null) {
				parent.getManager(ITypes.Contexts).remove(context.getName());
			}
		}
	}

	/**
	 * removes a context
	 */
	public IContext remove(String name) {
		IContext result = (IContext) super.remove(name);
		if (result != null && result.getManagers().length > 0) { // cschw: also remove child contexts.
			ContextManager ccm = (ContextManager) result.getManager(ITypes.Contexts);
			if (ccm != null)
				for (IContext c : ccm.getAll()) {
					remove(c.getName());
				}
			ccm.clear();
		}
		removeContextFromParent(result);
		return result;
	}

	/**
	 * gets all registered contexts
	 */
	public IContext[] getAll() {
		IComponent[] components = super.getAll();
		IContext[] contexts = new IContext[components.length];
		for (int i = 0; i < components.length; i++) {
			contexts[i] = (IContext) components[i];
		}
		return contexts;
	}

	/**
	 * creates a context by its variable definition from xml
	 */
	public IContext add(Element config) throws CreationException, ComponentRuntimeException {
		IContext contextObject = ContextFactory.getInstance().newContext(Context.class.getCanonicalName(), this, config);
		add(contextObject);
		return contextObject;
	}

	/**
	 * adds a context to this manager
	 */
	public IContext add(IComponent context) throws ComponentRuntimeException {
		if (context instanceof IContext) {
			return (IContext) super.add(context);
		} else
			log.error("Failes to add non Context Object. Is ignored");
		return null;
	}

	public String getName() {
		return ITypes.Contexts;
	}

}
