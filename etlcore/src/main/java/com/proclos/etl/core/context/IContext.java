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

import java.io.Closeable;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.joc.IExecutableStatus;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.source.processor.IProcessor;

/**
 * Interface for Contexts to implement. A Context holds all necessary data structures for an {@link com.proclos.etl.core.execution.Execution Execution} to run thread save. Thus for
 * every such execution a seperate and unique context is created. Additionally a (non-executable) default context holds all components for validation purpose. All Components
 * located in this contexts can be accessed by their according managers.
 * 
 * @author Christian Schwarzinger
 *
 */
public interface IContext extends IComponent, IExecutableStatus, Closeable {

	public enum CacheReuse {
		ALL, EXPLICIT, NONE
	}

	/**
	 * the name constant for the default context.
	 */
	public static final String defaultName = "default";

	/**
	 * determines, if this context is the default context or a runtime context
	 * 
	 * @return true, if default and false if runtime
	 */
	public boolean isDefault();

	/**
	 * sets variables for this context, which may affect component configuration and runtime behavior.
	 * 
	 * @param variables a set of properties serving as variables
	 */
	public void addVariables(Properties variables);

	/**
	 * gets the variables for this context, which may affect component configuration and runtime behavior.
	 * 
	 * @param variables a set of properties serving as variables
	 */
	public Properties getVariables();

	public Properties getExternalVariables();

	/**
	 * clears this context and all references to the datastructures created in it.
	 */
	public void clear();

	/**
	 * sets the name of the context.
	 * 
	 * @param name the context name
	 */
	public void setName(String name);

	/**
	 * adds a child context to this context, which inherits all variables from this context and which is also cleared when the parent context is cleared.
	 * 
	 * @param child the child context
	 */
	public void addChildContext(IContext child) throws ComponentRuntimeException;

	/**
	 * gets the base context name, which is the name of a context defined in the project, where this context is deduced of.
	 * 
	 * @return the base context
	 */
	public String getBaseContextName();

	/**
	 * sets the base context name, which is the name of a context defined in the project, where this context is deduced of.
	 * 
	 * @param baseContextName
	 */
	public void setBaseContextName(String baseContextName);

	public void setConfigManager(ConfigManager configManager);

	public ConfigManager getConfigManager();

	public IComponent getComponent(Locator locator) throws ConfigurationException;

	/**
	 * Sets an ExecutionState, which holds all data and meta data of the execution. If an execution is terminated (externally or by an internal error) this state receives notification.
	 * 
	 * @param state the ExecutionState
	 */
	public void setState(ExecutionState state);

	/**
	 * gets the ExecutionState of this executable
	 * 
	 * @return the Execution State
	 */
	public ExecutionState getState();

	/**
	 * Logs an error and fails the run it belongs to ({@link ExecutionState#fail}): for every error after which data is missing or a step
	 * did not do its work. {@code log.error} alone leaves the run's status to whoever counts the log.
	 *
	 * @param log    the logger of the class that reports
	 * @param reason the message, also the run's reason if it is its first
	 * @param cause  logged with the message, may be null
	 */
	public default void fail(Logger log, String reason, Throwable cause) {
		if (getState() != null) {
			getState().fail(log, reason, cause);
		} else {
			log.error(reason, cause);
		}
	}

	/**
	 * Determines if the execution should be terminated. Requires an ExecutionState to be set.
	 * 
	 * @return true if the component should process executing, false if it should terminate
	 */
	public boolean isExecutable();

	public void registerProcessor(IProcessor processor);

	public void registerLoad(ILoad load);

	/** Registers a component that is charged time ({@code ExecutionTimer}), so it gets an execution detail row. */
	public void registerTimedComponent(IComponent component);

	public Map<String, IExecutionDetail> getExecutionDetails();

	/**
	 * adds the execution details of this context and its child contexts to their ExecutionState, once: a later call, and
	 * {@link #clear()}, add nothing more. Called before the state's final save, which writes the details.
	 */
	public void collectDetails();

	public List<IProcessor> getProcessorsByOwner(IComponent component);

	public Properties getComponentExecutionParameter();

	public CacheReuse getCacheReuse();

	public boolean isValidating();

	public void setValidating(boolean validating);

}
