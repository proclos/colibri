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

package com.proclos.etl.components.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.proclos.etl.components.common.ExternalRunner;
import com.proclos.etl.components.function.TemplateParser;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Execution.FailStatus;
import com.proclos.etl.core.execution.ExecutionController.SyncModes;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IStreamManager;
import com.proclos.etl.core.execution.ParallelExecutor;
import com.proclos.etl.core.execution.StreamManager;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.scriptapi.BaseAPI;
import com.proclos.etl.core.scriptapi.Scanable;
import com.proclos.etl.core.scriptapi.State;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvReader.CsvReaderBuilder;
import de.siegmar.fastcsv.reader.CsvRecordHandler;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

/**
 * Enhancements of common Scripting API for usage in jobs. Useful for workflow in ETL Server
 * 
 * @author Christian Schwarzinger
 *
 */
public class JobAPI extends BaseAPI {

	private IJob job;
	private Set<String> usedComponents = new HashSet<String>();
	private ParallelExecutor parallelExecutor;

	public boolean isUsable(IComponent component) {
		if (component instanceof IJob && super.isUsable(component)) {
			job = (IJob) component;
			if (getComponentContext() != null) {
				parallelExecutor = new ParallelExecutor(getComponentContext(), FailStatus.of(job) == FailStatus.NONE);
			}
			return true;
		}
		return false;
	}

	private State execute(Execution execution, String logLevel) throws ExecutionException {
		checkDependencyUsage(getComponentLocator(execution.getLocator()).toString());
		ExecutionState state = execution.getExecutionState();
		int initialWarnings = state.getWarnings();
		int initialErrors = state.getErrors();
		Baggage baggage = Baggage.current();
		if (logLevel != null) {
			baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, logLevel).build();
		}
		try (Scope _ = baggage.makeCurrent()) {
			if (job.isExecutable()) {
				execution.execute();
				Execution.goesOnAfterStep(job, initialWarnings);
			} else {
				Locator loc = execution.getLocator();
				log.info(loc.getDisplayName() + " is not executable");
			}
			return new State(state, true, initialErrors, initialWarnings);
		} finally {
		}
	}

	private Future<State> transformFuture(Future<ExecutionState> fullStateFuture) {
		return new Future<State>() {

			@Override
			public boolean cancel(boolean mayInterruptIfRunning) {
				return fullStateFuture.cancel(mayInterruptIfRunning);
			}

			@Override
			public boolean isCancelled() {
				return fullStateFuture.isCancelled();
			}

			@Override
			public boolean isDone() {
				return fullStateFuture.isDone();
			}

			@Override
			public com.proclos.etl.core.scriptapi.State get() throws InterruptedException, java.util.concurrent.ExecutionException {
				return new com.proclos.etl.core.scriptapi.State(fullStateFuture.get(), false, 0, 0);
			}

			@Override
			public com.proclos.etl.core.scriptapi.State get(long timeout, TimeUnit unit)
					throws InterruptedException, java.util.concurrent.ExecutionException, TimeoutException {
				return new com.proclos.etl.core.scriptapi.State(fullStateFuture.get(timeout, unit), false, 0, 0);
			}
		};
	}

	private Future<State> executeParallel(Execution execution, String logLevel) throws ExecutionException {
		Baggage baggage = Baggage.current();
		if (logLevel != null) {
			baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, logLevel).build();
		}
		try (Scope _ = baggage.makeCurrent()) {
			if (job.isExecutable()) {
				checkDependencyUsage(getComponentLocator(execution.getLocator()).toString());
				execution.getExecutionState().setParentId(job.getContext().getState().getId());
				List<Future<ExecutionState>> futures = parallelExecutor.execute(Arrays.asList(execution));
				if (!futures.isEmpty()) {
					return transformFuture(futures.get(futures.size() - 1));
				}
			}
		}
		return null;
	}

	protected Properties getApiProperties() {
		Properties properties = job.getContext().getExternalVariables();
		properties.putAll(super.getApiProperties());
		return properties;
	}

	public Future<State> executeParallelJob(@Scanable(type = ITypes.Managers.jobs) String name) throws ComponentRuntimeException {
		return executeParallelJob(name, "INFO");
	}

	/**
	 * executes a job with all properties as variables
	 * 
	 * @param name the name of the job
	 * @return the execution state of the job
	 * @throws ComponentRuntimeException
	 */
	public Future<State> executeParallelJob(@Scanable(type = ITypes.Managers.jobs) String name, String logLevel) throws ComponentRuntimeException {
		try {
			if (job.isExecutable()) {
				Properties p = getApiProperties();
				p.setProperty(NamingUtil.internal("syncMode"), SyncModes.PARALLEL.toString());
				Execution execution = Executor.getInstance().createExecution(getContextLocator(ITypes.Jobs, name), p, getComponentContext(),
						getComponentContext().getState().getUserName());
				Executor.getInstance().addExecution(execution);
				return executeParallel(execution, logLevel);
			}
			return null;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public Future<State> executeParallelLoad(@Scanable(type = ITypes.Managers.loads) String name) throws ComponentRuntimeException {
		return executeParallelLoad(name, "INFO");
	}

	/**
	 * executes a load with all properties as variables
	 * 
	 * @param name the name of the load
	 * @return the execution state of the load
	 * @throws ComponentRuntimeException
	 */
	public Future<State> executeParallelLoad(@Scanable(type = ITypes.Managers.loads) String name, String logLevel) throws ComponentRuntimeException {
		try {
			if (job.isExecutable()) {
				Properties p = getApiProperties();
				p.setProperty(NamingUtil.internal("syncMode"), SyncModes.PARALLEL.toString());
				Execution execution = Executor.getInstance().createExecution(getContextLocator(ITypes.Loads, name), p, getComponentContext(),
						getComponentContext().getState().getUserName());
				Executor.getInstance().addExecution(execution);
				return executeParallel(execution, logLevel);
			}
			return null;
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	/**
	 * executes a job with all properties as variables
	 * 
	 * @param name the name of the job
	 * @return the execution state of the job
	 * @throws ComponentRuntimeException
	 */
	public State executeJob(@Scanable(type = ITypes.Managers.jobs) String name, String logLevel) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createSubExecution(getContextLocator(ITypes.Jobs, name), getApiProperties(),
					job.getContext().getState(), getComponentContext());
			return execute(execution, logLevel);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State executeExternalJob(String project, String name) throws ComponentRuntimeException {
		try {
			ExternalRunner runner = new ExternalRunner(new Locator().add(project).add(ITypes.Jobs).add(name), job.getContext());
			Execution execution = runner.getExecution(getApiProperties(), job.getConfigurator().getOwnVariables());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	/**
	 * executes a load with all properties as variables
	 * 
	 * @param name the name of the load
	 * @return the execution state of the load
	 * @throws ComponentRuntimeException
	 */
	public State executeLoad(@Scanable(type = ITypes.Managers.loads) String name, String logLevel) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createSubExecution(getContextLocator(ITypes.Loads, name), getApiProperties(),
					job.getContext().getState(), getComponentContext());
			return execute(execution, logLevel);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	/**
	 * executes a job with all properties as variables
	 * 
	 * @param name the name of the job
	 * @return the execution state of the job
	 * @throws ComponentRuntimeException
	 */
	public State executeJob(@Scanable(type = ITypes.Managers.jobs) String name) throws ComponentRuntimeException {
		return executeJob(name, null);
	}

	/**
	 * executes a load with all properties as variables
	 * 
	 * @param name the name of the load
	 * @return the execution state of the load
	 * @throws ComponentRuntimeException
	 */
	public State executeLoad(@Scanable(type = ITypes.Managers.loads) String name) throws ComponentRuntimeException {
		return executeLoad(name, null);
	}

	/**
	 * executes a source with all properties as variables
	 * 
	 * @param name the name of the source
	 * @return the execution state of the source
	 * @throws ComponentRuntimeException
	 */
	public State executeSource(@Scanable(type = ITypes.Managers.sources) String name) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createSubExecution(getContextLocator(ITypes.Sources, name), getApiProperties(),
					job.getContext().getState(), getComponentContext());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State testJob(@Scanable(type = ITypes.Managers.jobs) String name) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createTest(getContextLocator(ITypes.Jobs, name), getApiProperties(), getComponentContext(),
					getComponentContext().getState().getUserName());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State testLoad(@Scanable(type = ITypes.Managers.loads) String name) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createTest(getContextLocator(ITypes.Loads, name), getApiProperties(), getComponentContext(),
					getComponentContext().getState().getUserName());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State testSource(@Scanable(type = ITypes.Managers.sources) String name) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createTest(getContextLocator(ITypes.Sources, name), getApiProperties(), getComponentContext(),
					getComponentContext().getState().getUserName());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State testConnection(@Scanable(type = ITypes.Managers.connections) String name) throws ComponentRuntimeException {
		try {
			Execution execution = Executor.getInstance().createTest(getContextLocator(ITypes.Connections, name), getApiProperties(), getComponentContext(),
					getComponentContext().getState().getUserName());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State getConnectionMetadata(@Scanable(type = ITypes.Managers.connections) String name, String selector, Properties metadataProps)
			throws ComponentRuntimeException {
		if (metadataProps == null) {
			metadataProps = new Properties();
		}
		metadataProps.put("selector", selector);
		try {
			Execution execution = Executor.getInstance().createMetadata(getContextLocator(ITypes.Connections, name), getApiProperties(), metadataProps,
					getComponentContext(), getComponentContext().getState().getUserName());
			return execute(execution, null);
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public Object getConnection(@Scanable(type = ITypes.Managers.connections) String name) throws ComponentRuntimeException {
		try {
			checkDependencyUsage(getContextLocator(ITypes.Connections, name).toString());
			IConnection connection = (IConnection) job.getContext().getComponent(getContextLocator(ITypes.Connections, name));
			IContext dynamicContext = getDynamicContext(connection);
			connection = (IConnection) dynamicContext.getComponent(getContextLocator(ITypes.Connections, name));
			return connection.open();
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public Object getLoadConnection(@Scanable(type = ITypes.Managers.loads) String name) throws ComponentRuntimeException {
		try {
			checkDependencyUsage(getContextLocator(ITypes.Loads, name).toString());
			ILoad load = (ILoad) job.getContext().getComponent(getContextLocator(ITypes.Loads, name));
			IContext dynamicContext = getDynamicContext(load);
			load = (ILoad) dynamicContext.getComponent(getContextLocator(ITypes.Loads, name));
			return load.getConnection().open();
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public State getJobState() {
		return new State(job.getContext().getState(), false, 0, 0);
	}

	private Locator getComponentLocator(Locator locator) {
		if (locator.getManager().equals(ITypes.Extracts) || locator.getManager().equals(ITypes.Transforms)) {
			return getContextLocator(ITypes.Sources, locator.getName());
		}
		return locator;
	}

	private void checkDependencyUsage(String name) {
		IManager componentManager = job.getManager(ITypes.Any);
		usedComponents.add(name);
		if (componentManager != null)
			for (IComponent c : componentManager.getAll()) {
				if (getComponentLocator(c.getLocator()).toString().equals(name))
					return;
			}
		log.debug(
				"Job " + job.getName() + " implicitly depends on source " + Locator.parse(name).getName() + " via script, but does not explicitly declare it.");
	}

	public IProcessor setupProcessor(@Scanable(type = ITypes.Managers.sources) String name, String format, int size) throws ComponentRuntimeException {
		checkDependencyUsage(getContextLocator(ITypes.Sources, name).toString());
		return super.setupProcessor(name, format, size);
	}

	public boolean isExecutable() {
		return job.isExecutable();
	}

	public IComponent getComponent(String type, String name) {
		try {
			checkDependencyUsage(getContextLocator(type, name).toString());
			IComponent component = getComponentContext().getConfigManager().getComponent(new Locator().add(getProjectName()).add(type).add(name),
					job.getContextName());
			IContext dynamicContext = getDynamicContext(component);
			return dynamicContext.getComponent(getContextLocator(type, name));
		} catch (Exception e) {
			fail(Errors.describe(e), Errors.internal(e));
			return null;
		}
	}

	public IStreamManager getStreamManager() {
		return StreamManager.getInstance();
	}

	public TemplateParser getTemplateParser(Row row, String template) {
		try {
			return new TemplateParser(row, template);
		} catch (Exception e) {
			fail(Errors.describe(e), Errors.internal(e));
			return null;
		}
	}

	public void setTemplateVariables(Row row, String template) {
		try {
			TemplateParser parser = new TemplateParser(row, template);
			String value = parser.process();
			CsvRecordHandler handler = CsvRecordHandler.builder().maxFields(16_384).maxFieldSize(16_777_216).build();
			CsvReaderBuilder builder = CsvReader.builder().fieldSeparator(';').quoteCharacter('\'').allowExtraFields(true).allowMissingFields(true);
			List<String> parts = builder.build(handler, value).stream().findFirst().get().getFields();
			Map<String, Object> variables = new HashMap<>();
			for (int i = 0; i < parts.size(); i++) {
				String varDef = parts.get(i);
				int index = varDef.indexOf('=');
				if (index < 0) {
					throw new ComponentRuntimeException("Invalid variable definition: " + varDef);
				}
				String varName = varDef.substring(0, index);
				String varValue = varDef.substring(index + 1, varDef.length());
				variables.put(varName, varValue);
			}
			apiProperties.putAll(variables);
		} catch (Exception e) {
			fail(Errors.describe(e), Errors.internal(e));
		}
	}

	public void stopServices(String locator) {
		Executor.getInstance().getExecutions(locator).forEach(e -> {
			if (e.getExecutionState() != null) {
				e.getExecutionState().setDisconnectStreams(true);
			}
		});
		try {
			Thread.sleep(5000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		log.info("Stopped services for " + locator + ". Make sure restart policy is in place.");
	}

	public void close() {
		IManager componentManager = job.getManager(ITypes.Any);
		if (componentManager != null) {
			for (IComponent c : componentManager.getAll()) {
				Locator locator = getComponentLocator(c.getLocator());
				if (!usedComponents.contains(locator.toString())) {
					log.debug("Job " + job.getName() + " declares unused dependency on " + locator.getManager().substring(0, locator.getManager().length() - 1)
							+ " " + c.getName() + ".");
				}
			}
		}
		usedComponents.clear();
		parallelExecutor.shutdown();
		parallelExecutor = null;
		super.close();
	}

}
