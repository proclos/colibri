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

import com.proclos.etl.core.util.Errors;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.IExecutionDetail;
import com.proclos.etl.core.extract.ExtractManager;
import com.proclos.etl.core.function.FunctionManager;
import com.proclos.etl.core.job.JobManager;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.load.LoadManager;
import com.proclos.etl.core.persistence.Datastore.ConnectorTypes;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.source.CompositeSourceManager;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.transform.TransformManager;
import com.proclos.etl.core.util.NamingUtil;

/**
 * Standard implementation class for {@link IContext}
 * 
 * @author Christian Schwarzinger
 *
 */
public class Context extends Component implements IContext, Closeable {

	private static final Logger log = LogManager.getLogger(Context.class);
	private String baseContextName;
	private Properties variables = new Properties();
	private Properties externalVariables = new Properties();
	private Properties componentExecutionParameter = new Properties();
	private ConfigManager configManager;
	private ExecutionState state;
	private ProcessorRegistry processorRegistry = new ProcessorRegistry();
	private boolean validating = true;
	private boolean detailsCollected = false;

	public Context() {
		setConfigurator(new BasicConfigurator());
	}

	public BasicConfigurator getConfigurator() {
		return (BasicConfigurator) super.getConfigurator();
	}

	protected void addManager(IManager manager, IManager.LookupModes mode) {
		super.addManager(manager, mode);
		// pretend for all managers to be on root level
		manager.setLocator(getLocator().getRootLocator().add(manager.getName()), this);
	}

	public boolean isDefault() {
		return getName().equals(defaultName);
	}

	public String getBaseContextName() {
		return (baseContextName == null) ? getName() : baseContextName;
	}

	public void setBaseContextName(String baseContextName) {
		this.baseContextName = baseContextName;
	}

	private boolean isComponentExecutionParameter(String parameter) {
		int parameterStart = parameter.lastIndexOf(".");
		if (parameterStart > -1) {
			String locatorString = parameter.substring(1, parameterStart);
			try {
				if (getConfigManager().findElement(Locator.parse(locatorString)) != null) {
					return true;
				}
			} catch (ConfigurationException e) {
				return false;
			}
		}
		return false;
	}

	public void addVariables(Properties variables) {
		Properties acceptedVariables = new Properties();
		// variables have to be declared
		for (Object key : variables.keySet()) {
			if (!this.variables.containsKey(key))
				// check, if it is an execution parameter, which is allowed
				if (Settings.getInstance().isKnownExecutionParameter(key.toString())) {
					getParameter().setProperty(key.toString(), variables.getProperty(key.toString()));
					acceptedVariables.put(key, variables.get(key));
				} else if (key.toString().startsWith(NamingUtil.internalPrefix())) {
					if (isComponentExecutionParameter(key.toString())) {
						componentExecutionParameter.put(key, variables.get(key));
					} else {
						log.warn("Execution parameter " + key.toString() + " is not existing. Ignoring it.");
					}
				} else if (key.toString().startsWith(NamingUtil.hiddenInternalPrefix())) {
					acceptedVariables.put(key, variables.get(key));
				} else {
					log.warn("Variable " + key.toString() + " is not declared in variables section. Ignoring it.");
				}
			else {
				acceptedVariables.put(key, variables.get(key));
			}
		}
		this.variables.putAll(acceptedVariables);
		externalVariables.putAll(acceptedVariables);
	}

	public Properties getVariables() {
		return variables;
	}

	public Properties getComponentExecutionParameter() {
		return componentExecutionParameter;
	}

	public Properties getExternalVariables() {
		return externalVariables;
	}

	public void addChildContext(IContext child) throws ComponentRuntimeException {
		getManager(ITypes.Contexts).add(child);
	}

	public void registerProcessor(IProcessor processor) {
		int logBlockSize = 0;
		try {
			String logBlockSizeString = processor.getOwner().getParameter().getProperty("logBlockSize", "0");
			if (componentExecutionParameter != null) {
				logBlockSizeString = componentExecutionParameter.getProperty(
						NamingUtil.internalPrefix() + processor.getOwner().getLocator().clone().add("logBlockSize").toString(), logBlockSizeString);
			}
			logBlockSize = Integer.parseInt(logBlockSizeString);
		} catch (NumberFormatException e) {
			log.warn("Value of parameter logBlockSize has to be numeric.");
		}
		processor.setLogBlockSize(logBlockSize);
		processorRegistry.addProcessor(processor);
	}

	public void registerLoad(ILoad load) {
		processorRegistry.addLoad(load);
	}

	public void registerTimedComponent(IComponent component) {
		processorRegistry.addComponent(component);
	}

	public Map<String, IExecutionDetail> getExecutionDetails() {
		return processorRegistry.getExecutionDetails();
	}

	public List<IProcessor> getProcessorsByOwner(IComponent component) {
		return processorRegistry.getProcessorsByOwner(component);
	}

	private List<ISource> getSourcesToInvalidate(IComponent component) {
		List<ISource> result = new ArrayList<ISource>();
		for (IComponent c : component.getManager(ITypes.Sources).getAll()) {
			ISource s = (ISource) c;
			result.add(s);
			// CSCHW important only for transforms
			IManager sourceManager = s.getManager(ITypes.Sources);
			if (sourceManager != null) {
				for (IComponent localSource : sourceManager.getAll()) {
					if (localSource instanceof IView && localSource instanceof ISource) { // ViewSource cleanup
						ISource vs = (ISource) localSource;
						result.add(vs);
					}
				}
			}
		}
		return result;
	}

	private Set<IConnection> getConnectionsToCloseLater(ExecutionState state) {
		Set<IConnection> result = new HashSet<IConnection>();
		if (state != null) {
			for (IStore store : state.getStoresToClose()) {
				try {
					if (store.hasDefinition() && store.getDefinition().getConnection() != null) {
						result.add(store.getDefinition().getConnection());
					}
				} catch (Exception e) {
					// a store without definition has no connection to close
				}
				;
			}
		}
		return result;
	}

	public synchronized void collectDetails() {
		if (!detailsCollected && !isDefault() && getManagers().length > 0) {
			detailsCollected = true;
			if (state != null) {
				state.addDetails(getExecutionDetails());
			}
			ContextManager ccm = (ContextManager) getManager(ITypes.Contexts);
			for (IContext c : ccm.getAll()) {
				c.collectDetails();
			}
		}
	}

	/** One part of {@link #clear()}. */
	private interface Cleanup {
		void run() throws Exception;
	}

	/** An error in one part is logged and leaves the others to run: connections must be closed and the context removed in any case. */
	private void cleanUp(String part, Cleanup cleanup) {
		try {
			cleanup.run();
		} catch (Exception e) {
			log.error("Error cleaning up " + part + ": " + Errors.describe(e), e);
		}
	}

	public synchronized void clear() {
		if (isDefault() || getManagers().length == 0) {
			return;
		}
		cleanUp("the execution details", this::collectDetails);
		cleanUp("the processors", processorRegistry::clear);
		cleanUp("the child contexts", () -> {
			for (IContext c : ((ContextManager) getManager(ITypes.Contexts)).getAll()) {
				cleanUp("child context " + c.getName(), c::clear);
			}
		});
		cleanUp("the sources", () -> {
			boolean clearStores = CacheReuse.NONE.equals(getCacheReuse()); // clear sources now, no reuse across contexts applicable
			for (ISource s : getSourcesToInvalidate(this)) {
				cleanUp("source " + s.getName(), () -> clear(s, clearStores));
			}
		});
		cleanUp("the connections", () -> {
			Set<IConnection> connectionsToCloseLater = getConnectionsToCloseLater(state);
			for (IComponent c : getManager(ITypes.Connections).getAll()) {
				IConnection connection = (IConnection) c;
				if (!connectionsToCloseLater.contains(connection)) {
					cleanUp("connection " + connection.getName(), () -> {
						connection.keep(false);
						connection.close();
					});
				}
			}
		});
		if (configManager != null) { // may be already cleaned if it is a nested child context
			cleanUp("the configuration", () -> configManager.getProjectManager().clear());
			configManager = null;
		}
		variables.clear();
		externalVariables.clear();
		componentExecutionParameter.clear();
		variables = null;
		externalVariables = null;
		componentExecutionParameter = null;
		cleanUp("the registration of the context", () -> ContextManager.getInstance().remove(getName()));
		cleanUp("the components", this::clearManagers);
		state = null;
	}

	private void clear(ISource s, boolean clearStore) {
		if (clearStore) {
			try {
				if (s.hasOwnStore()) {
					IStore store = s.getStore();
					if (state != null && store.getKey() != null && store.getKey().equals(state.getData())) {
						// the execution's result (a data request with CSV_PERSISTENCE, e.g. a run of a parallel TableLoop
						// without streaming): read by the caller after this context is gone, and removed with the stores the
						// caller took over. Before 2026-11-16 a run whose base source was cached on disk lost its result here
						// ("relation … does not exist" in the loop).
						return;
					}
					if (ConnectorTypes.TEMPORARY.equals(store.getConnectorType())) {
						// only delete own table. do not close store, since this removes whole schema: TODO to re-think
						store.getPersistence().dropTable(store.getDefinition().getLocator());
					} else {
						store.close();
						state.getStoresToClose().remove(store);
					}
				}
			} catch (ComponentRuntimeException e) {
				log.warn("Error removing persistent structures: " + Errors.describe(e));
			}
		}
		s.invalidate();
	}

	public void setConfigManager(ConfigManager configManager) {
		this.configManager = configManager;
	}

	public ConfigManager getConfigManager() {
		return configManager;
	}

	@Override
	public void setState(ExecutionState state) {
		this.state = state;
	}

	@Override
	public ExecutionState getState() {
		return state;
	}

	@Override
	public boolean isExecutable() {
		return state == null ? false : state.isExecutable();
	}

	@Override
	public CacheReuse getCacheReuse() {
		String setting = null;
		try {
			setting = getParameter(NamingUtil.internal("cacheReuse"), CacheReuse.EXPLICIT.toString());
			return CacheReuse.valueOf(setting.toUpperCase());
		} catch (Exception e) {
			log.warn("Unknown value for parameter cacheReuse found: " + setting);
			return CacheReuse.EXPLICIT;
		}
	}

	public IComponent getComponent(Locator locator) throws ConfigurationException {
		return configManager.getComponent(locator, this.getName());
	}

	public void init() throws InitializationException {
		super.init();
		variables = getConfigurator().getVariables();
		addManager(new ContextManager()); // for derived contexts
		addManager(new FunctionManager(), IManager.LookupModes.Locator);
		addManager(new JobManager(), IManager.LookupModes.Locator);
		addManager(new LoadManager(), IManager.LookupModes.Locator);
		addManager(new ConnectionManager(), IManager.LookupModes.Locator);
		// combine transforms and extracts into a composite source manager, which manages both. Both are directly accessible also.
		TransformManager transformManager = new TransformManager();
		ExtractManager extractManager = new ExtractManager();
		addManager(transformManager, IManager.LookupModes.Locator);
		addManager(extractManager, IManager.LookupModes.Locator);
		CompositeSourceManager compositeManager = new CompositeSourceManager();
		compositeManager.addManager(extractManager);
		compositeManager.addManager(transformManager);
		addManager(compositeManager, IManager.LookupModes.Locator);
	}

	@Override
	public void close() throws IOException {
		clear();
	}

	public boolean isValidating() {
		return validating;
	}

	public void setValidating(boolean validating) {
		this.validating = validating;
	}

}
