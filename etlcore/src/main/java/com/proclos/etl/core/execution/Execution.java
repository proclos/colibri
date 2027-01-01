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

package com.proclos.etl.core.execution;

import com.proclos.etl.core.util.Errors;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.component.EventSender;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.BasicConfigurator;
import com.proclos.etl.core.config.ConfigResolver;
import com.proclos.etl.core.config.IConfigurator;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.execution.wrapper.MetadataWrapper;
import com.proclos.etl.core.execution.wrapper.OutputDescriptionWrapper;
import com.proclos.etl.core.execution.wrapper.TestWrapper;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.source.ITreeSource;
import com.proclos.etl.core.source.ViewSource;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.NamingUtil;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.BaggageBuilder;
import io.opentelemetry.context.Scope;

/**
 * Wrapper for an {@link IExecutable} to run in its own thread, so it can be parallelized and stopped. The Constructor takes the executable and a flag, if this execution is
 * synchronized (not parallelized) be the {@link Executor}
 * 
 * @author Christian Schwarzinger
 *
 */
public class Execution extends EventSender implements Callable<ExecutionState> {

	public enum ExecutionTypes {
		STANDARD, OUTPUTDESCRIPTION, TEST, METADATA, DATA
	}

	/** At what a job stops running its steps: never, at errors, or at warnings, too. */
	public enum FailStatus {
		NONE, ERROR, WARNING;

		/** The job's own option, else the installation's setting. Not that of the job that runs it: its steps decide for themselves. */
		public static FailStatus of(IComponent job) {
			String value = Settings.getInstance().getFailStatus();
			try {
				value = job.getConfigurator().getParameter("failStatus", value);
				return valueOf(value.trim().toUpperCase());
			} catch (ConfigurationException | IllegalArgumentException e) {
				log.warn("Job " + job.getName() + ": failStatus " + value + " is not known, error is used.");
				return ERROR;
			}
		}
	}

	/**
	 * To be asked by a job after each of its steps, and by the execution at the job's end (then for the job that runs it).
	 *
	 * @param warningsBefore the run's warnings before the step
	 * @return whether the next step may run, by the job's {@link FailStatus}
	 */
	public static boolean goesOnAfterStep(IComponent job, int warningsBefore) {
		ExecutionState state = job.getContext().getState();
		FailStatus failStatus = FailStatus.of(job);
		if (failStatus == FailStatus.ERROR) {
			return state.isExecutable();
		}
		StateManager.getInstance().flushLog(); // an error that is only logged must not arrive during the next step, and the warnings count
		if (failStatus == FailStatus.NONE) {
			return state.goOnAfterFailure();
		}
		if (state.isExecutable() && state.getWarnings() > warningsBefore) {
			job.getContext().fail(log, "Job " + job.getName() + " stops because of warnings (failStatus warning).", null);
		}
		return state.isExecutable();
	}

	private IExecutable executable;
	private ExecutionState state;
	private static final Logger log = LogManager.getLogger(Execution.class);

	private ExecutionTypes type;
	private Locator locator;
	private Properties contextProperties = new Properties();
	private Properties internalProperties = new Properties();
	private boolean dependent = false;
	private IContext parentContext;
	private Consumer<IExecutable> initializeCallback;
	private final AtomicBoolean cleanedUp = new AtomicBoolean(false);

	public Execution(ExecutionTypes type, Locator locator, Properties contextProperties, Properties internalProperties, IContext parentContext, String userName)
			throws ExecutionException {
		this(type, locator, contextProperties, internalProperties, parentContext, provideState(type, locator, userName));
		dependent = false;
	}

	private static ExecutionState provideState(ExecutionTypes type, Locator locator, String userName) throws ExecutionException {
		try {
			ExecutionState state = StateManager.getInstance().provideState(type, locator);
			state.setUserName(userName);
			return state;
		} catch (ComponentRuntimeException e) {
			throw new ExecutionException(e);
		}
	}

	public Execution(ExecutionTypes type, Locator locator, Properties contextProperties, Properties internalProperties, IContext parentContext,
			ExecutionState state) throws ExecutionException {
		this.type = type;
		this.locator = locator;
		this.contextProperties.putAll(contextProperties);
		this.internalProperties.putAll(internalProperties);
		this.state = state;
		this.parentContext = parentContext;
		// The executable is NOT initialized here: it is created on first use (getExecutable()), so that callers can still register an
		// initialize callback (per-run parameters such as the preview's `sample`) between creating and running the execution.
		dependent = true;
	}

	private synchronized IContext createContext(IContext parentContext, String projectName, Properties ownVariables, Properties contextVariables)
			throws ConfigurationException, CreationException, ComponentRuntimeException {
		IContext c = ContextManager.getInstance().provide(parentContext, projectName, getExecutionState());
		// Check for declaration of static variables defined in job
		c.getVariables().putAll(ownVariables);
		c.addVariables(contextVariables);
		// add session info (will comment this, it should be taken from the last step)
		// if(locator.getOlapSessionContext()!=null)
		// c.getVariables().setProperty(NamingUtil.hiddenInternalPrefix()+NamingUtil.olapsession, locator.getOlapSessionContext());
		return c;
	}

	/**
	 * The variables a job declares with their values, read from its configuration alone: the job itself is created later, in the
	 * context these variables belong to. Empty for anything else than a job, and for an external job, which hands its variables to
	 * the other project by itself (here they would be reported as undeclared).
	 */
	private Properties findJobVariables() throws ConfigurationException, CreationException {
		Element job = ITypes.Jobs.equals(locator.getManager()) ? parentContext.getConfigManager().get(locator) : null;
		if (job == null) {
			return new Properties();
		}
		String jobType = job.getAttributeValue("type");
		ComponentDescriptor descriptor = ComponentFactory.getInstance().getComponentDescriptor(jobType, ITypes.Jobs);
		if (descriptor == null) {
			throw new ConfigurationException("Unknown type of job " + locator.getName() + ": " + jobType);
		}
		if (Boolean.parseBoolean(descriptor.getParameters().getProperty("external"))) {
			return new Properties();
		}
		ConfigResolver references = new ConfigResolver();
		Element resolved = references.resolve(job, parentContext);
		IConfigurator reader = new BasicConfigurator();
		reader.setLocator(locator.clone().reduce(), parentContext);
		reader.setDescriptor(descriptor);
		reader.setXML(resolved, references.getVariables());
		return reader.getOwnVariables();
	}

	/** A value given by the caller wins over the job's own. */
	private void mergeJobVariables(Properties declared) {
		declared.forEach((variable, value) -> {
			Object given = contextProperties.putIfAbsent(variable, value);
			if (given != null && !given.equals(value)) {
				log.info("Statical variable {} of job {} with value {} is dynamically overwritten with value {}", variable, locator.getName(), value, given);
			}
		});
	}

	private IExecutable initExecutable() throws ExecutionException {
		IExecutable executable = null;
		try {
			Properties ownVariables = new Properties();
			mergeJobVariables(findJobVariables());

			// create new context based on given variables
			IContext context = createContext(parentContext, locator.getRootName(), ownVariables, contextProperties);
			IComponent locatable = context.getComponent(locator);
			boolean checkVariables = true;
			if (locatable instanceof IJob) {
				if (((IJob) locatable).isExternal()) {
					checkVariables = false;
				}
			}
			// Note: Similar check in Context.addVariables() does not work as these variables are added before
			if (checkVariables) {
				for (Object key : ownVariables.keySet()) {
					if (!parentContext.getVariables().containsKey(key)) {
						context.getVariables().remove(key);
						log.warn("Variable " + key + " has not been declared in variables section. Ignoring it.");
					}
				}
			}
			switch (type) {
			case STANDARD: {
				if (locatable instanceof IExecutable) {
					executable = (IExecutable) locatable;
					break;
				} else
					throw new ExecutionException(locator.getType() + " " + locator.getName() + " is not executable.");
			}
			case METADATA: {
				executable = new MetadataWrapper(locatable, internalProperties);
				break;
			}
			case DATA: {
				if ((locatable instanceof ITreeSource) || Boolean.parseBoolean(internalProperties.getProperty("wrapWithView", "false"))) { // wrap treesources with a view to be executed. Also for non-treesources in case for the
																																			// csv_persistence scenario
					String format = internalProperties.getProperty("format");
					if (format == null && locatable instanceof ITreeSource) {
						// a tree read without a tree format gave no rows at all (the ETL API's data read without "view"); as a
						// load's test does, parent, child, weight and attributes
						format = Views.PCWA.toString();
					}
					locatable = new ViewSource(locator, context, format);
				}
				if (locatable instanceof IExecutable) {
					executable = (IExecutable) locatable;
					break;
				} else
					throw new ExecutionException(locator.getType() + " " + locator.getName() + " is not executable.");
			}
			case TEST: {
				executable = new TestWrapper(locatable);
				break;
			}
			case OUTPUTDESCRIPTION: {
				if ((internalProperties.getProperty("format") != null) && (locatable instanceof ITreeSource)) {
					locatable = new ViewSource(locator, context, internalProperties.getProperty("format"));
				}
				executable = new OutputDescriptionWrapper(locatable);
				break;
			}
			}
			return executable;
		} catch (Exception e) {
			try {
				log.error(Errors.describe(e), Errors.internal(e));
				state.setExecutable(false);
				state.setStatus(Codes.statusInvalid);
				state.setStopDate(state.getStartDate());
				state.setFirstErrorMessage(e.getMessage());
				StateManager.getInstance().save(state);
			} catch (ComponentRuntimeException re) {
				log.error("Exception recovery of execution init failed. State may have not been persisted. " + re.getMessage());
			}
			throw new ExecutionException(e);
		} finally {
			if (initializeCallback != null && executable != null) {
				initializeCallback.accept(executable);
			}
		}
	}

	/**
	 * gets the unique id of this execution
	 * 
	 * @return
	 */
	public Long getKey() {
		return getExecutionState().getId();
	}

	/*
	 * public List<String> getOutgoingConnections() { return outgoingConnections; }
	 */

	protected void cleanUp(Codes code) {
		if (!cleanedUp.compareAndSet(false, true)) {
			return; // already cleaned up (e.g. concurrently via a forced interrupt and the execution's own natural completion)
		}
		try {
			contextProperties = null;
			internalProperties = null;
			if (!dependent) {
				// the details must be in the state before the listeners (ParallelExecutor merges them into the master) and the final save
				// see them; the context's clear() below would add them only afterwards
				if (executable != null && executable.getContext() != null) {
					try {
						executable.getContext().collectDetails();
					} catch (RuntimeException e) { // figures only: without them the run must still end, else it stays "running"
						log.warn("The details of the execution are not complete: " + Errors.describe(e), e);
					}
				}
				this.fireExecutionFinishing(state);
				state.cleanUp();
				try {
					state.setStatus(code);
					StateManager.getInstance().save(state);
				} catch (ComponentRuntimeException e) {
					try {
						log.error("Exception recovery of execution cleanup failed. State may have not been persisted. Retrying... " + Errors.describe(e));
						getExecutionState().setStatus(Codes.statusErrors);
						StateManager.getInstance().save(getExecutionState());
					} catch (Exception ex1) {
						log.error("Retry unsuccessful. Giving up.");
					}
				}
				this.fireExecutionFinished(state);
			}
			// do some cleanup.
			if (executable != null) {
				executable.getContext().clear();
			}
			executable = null;
		} catch (Exception e) {
			log.error("Error in execution cleanup: " + e.getMessage(), e);
		}
	}

	public void interrupt() {
		// Only requests the interrupt (transitions state to statusInterrupting). Firing the finished/finishing
		// events here would tell listeners (e.g. ParallelExecutor) that this execution is done before the
		// interrupted thread has actually stopped. The natural completion path (endExecution() -> cleanUp())
		// fires those events once, after the thread has really terminated.
		try {
			state.interrupt();
		} catch (ComponentRuntimeException e) {
			// just ignore. We are unclean anyway on interrupt, since we do not close any open connections, which might hang trying to do so.
		}
	}

	protected void endExecution(Instant startDate, int initialWarnings, int initialErrors) {
		Codes code = null;
		try {
			if (Thread.interrupted())
				log.debug("Iterrupted info is cleared to allow cleanup.");
			// the status depends on the error and warning counts: count the messages logged last, too
			StateManager.getInstance().flushLog();
			if (executable instanceof IJob) {
				goesOnAfterStep(executable, initialWarnings); // with failStatus none its failure doesn't stop the job that runs it
			}
			code = getExecutionState().close(isDependent(), initialWarnings, initialErrors);
			Instant stopDate = Instant.now();
			long diff = Duration.between(startDate, stopDate).toMillis();
			log.info("Finished execution of " + (dependent ? "sub" : "") + locator.getManager().substring(0, locator.getManager().length() - 1) + " "
					+ locator.getName() + " after " + ((double) diff / 1000) + "s with status: " + ResultCodes.getString(code));
		} catch (Exception e) {
			log.error("Exception finalizing execution: " + Errors.describe(e), e);
			if (code == null)
				code = Codes.statusErrors;
		} finally {
			cleanUp(code);
		}
	}

	/**
	 * runs the execution logic in the callers thread
	 * 
	 * @param threadName
	 */
	public void execute() {
		Instant startDate = Instant.now();
		int initialWarnings = 0;
		int initialErrors = 0;
		try {
			// if it was correctly aborted before, then don't try to start it in the first place
			// it is enough to check the status since changing the status to Aborted is the
			// last step in the abort method
			if (!(getExecutionState().getStatus().equals(Codes.statusAborted))) {
				BaggageBuilder baggageBuilder = Baggage.current().toBuilder().put(Executor.LOCATOR, locator.toString());
				String variables = serializeVariables(contextProperties);
				if (variables != null) {
					baggageBuilder.put(Executor.EXECUTION_VARIABLES, variables);
				}
				Baggage baggage = baggageBuilder.build();
				try (Scope _ = baggage.makeCurrent()) {
					if (dependent) {
						// Number of Warnings/Errors until now, only relevant for dependent executions in order to determine its correct state
						initialWarnings = getExecutionState().getWarnings();
						initialErrors = getExecutionState().getErrors();
						log.info("Starting execution of sub" + locator.getManager().substring(0, locator.getManager().length() - 1) + " " + locator.getName());
					} else {
						log.info("Starting execution of " + locator.getManager().substring(0, locator.getManager().length() - 1) + " " + locator.getName()
								+ " in project " + locator.getRootName() + " (ID: " + getExecutionState().getId()
								+ (getExecutionState().getUserName() != null && !getExecutionState().getUserName().isEmpty()
										? " User: " + getExecutionState().getUserName()
										: "")
								+ ") ");
					}
					getExecutionState().open(getExecutable().getContext(), isDependent());
					if (!dependent)
						StateManager.getInstance().save(getExecutionState());
					// a job's own time: what it does outside the loads and sub-jobs it runs, which charge their own accounts
					ExecutionTimer.enter(getExecutable().getTimeAccount());
					try {
						getExecutable().execute();
					} finally {
						ExecutionTimer.exit();
					}
					endExecution(startDate, initialWarnings, initialErrors);
				} catch (Exception e) {
					getExecutionState().fail(log, Errors.describe(e), e);
					try {
						endExecution(startDate, initialWarnings, initialErrors);
					} catch (Exception ex) {
						log.warn("Execution not ended cleanly after an error: " + Errors.describe(ex), ex);
					}
				} finally {
				}
			}
		} catch (Error e1) { // catch heap space overflow and any other fatal JVM error - not just OutOfMemoryError,
								// so cleanUp() below is reached (and resources released) for those too.
			System.err.println("FATAL: Execution " + getKey() + " failed with a fatal error: " + e1); // log on system out. should always still work..
			try { // try graceful finish and cleanup
				String errorString = "Abnormally terminated execution of " + (dependent ? "sub" : "")
						+ locator.getManager().substring(0, locator.getManager().length() - 1) + " " + locator.getName();
				log.fatal(errorString + ": " + e1.getMessage());
				// before close(), which derives the status: the error count only follows later, through the log export
				getExecutionState().fail(errorString + ": " + e1.getMessage());
				cleanUp(getExecutionState().close(isDependent(), initialWarnings, initialErrors));
			} catch (Exception ex) {
				// already failing with a fatal error: cleanup is best effort, logging may not work
			} catch (Error error) {
				// already failing with a fatal error: cleanup is best effort, logging may not work
			}
			throw e1; // re-throw for virtual machine to handle
		}
	}

	/**
	 * gets the state of this execution
	 */
	public ExecutionState getExecutionState() {
		return state;
	}

	/**
	 * aborts this execution stopping it and setting status aborted.
	 */
	public synchronized void abort() throws ExecutionException {
		if (!isDependent()) { // a sub-execution that isn't needed any more: the state is that of the run, which may go on
			getExecutionState().abort();
		}
		cleanUp(Codes.statusAborted);
	}

	/**
	 * stops this execution.
	 */
	public void stop() throws ExecutionException {
		try {
			getExecutionState().stop();
			StateManager.getInstance().save(getExecutionState());
			// Not clearing the context here: this only requests a graceful stop, and the execution's thread may
			// still be actively running (and reading context variables) at this point if it doesn't yet respect
			// isExecutable(). Clearing it now would race that thread instead of the intended clean exit.
			// cleanUp() clears the context once the execution has actually finished, however that happens.
		} catch (ComponentRuntimeException e) {
			throw new ExecutionException(e);
		}
	}

	/**
	 * gets the executable to be executed by this execution
	 * 
	 * @return the executable
	 * @throws ExecutionException
	 */
	protected IExecutable getExecutable() throws ExecutionException {
		if (executable == null && !cleanedUp.get() && !Codes.statusInvalid.equals(getExecutionState().getStatus())) {
			executable = initExecutable();
		}
		return executable;
	}

	/**
	 * Whether this execution has been cleaned up, i.e. has run to its end (or was aborted). An execution that was created but has not
	 * started yet is <i>not</i> finished, although its executable does not exist yet.
	 */
	public boolean isFinished() {
		return cleanedUp.get();
	}

	/**
	 * determines if this execution is currently running
	 * 
	 * @return true if running, false otherwise
	 */
	public boolean isRunning() {
		Codes status = getExecutionState().getStatus();
		return (status.equals(Codes.statusRunning) || (status.equals(Codes.statusStopping) || (status.equals(Codes.statusInterrupting))));
	}

	public Properties getContextProperties() {
		return contextProperties;
	}

	public ExecutionTypes getExecutionType() {
		return type;
	}

	public String getName() {
		return locator.getDisplayName();
	}

	public boolean isActive() {
		Codes status = getExecutionState().getStatus();
		return (status.equals(Codes.statusRunning) || (status.equals(Codes.statusStopping)) || (status.equals(Codes.statusInterrupting))
				|| (status.equals(Codes.statusQueued)));
	}

	public void setDependent(boolean dependent) {
		this.dependent = dependent;
	}

	public boolean isDependent() {
		return dependent;
	}

	public boolean isFailed() {
		return getExecutionState().isFailed();
	}

	@Override
	public ExecutionState call() throws Exception {
		execute();
		return getExecutionState();
	}

	public Locator getLocator() {
		return locator;
	}

	public Consumer<IExecutable> getInitializeCallback() {
		return initializeCallback;
	}

	/**
	 * Sets a callback that is applied to the executable right after it has been initialized -- the place to set per-run parameters such
	 * as {@code sample} (the preview/test line limit) or {@code offset} on it. Must be set before the execution starts: the executable is
	 * initialized lazily (see {@link #getExecutable()}), not by the constructor, precisely so that a caller can register this callback
	 * between creating the execution and running it.
	 */
	public void setInitializeCallback(Consumer<IExecutable> initializeCallback) {
		this.initializeCallback = initializeCallback;
	}

	public Properties getExternalProperties() {
		return contextProperties;
	}

	/**
	 * Serializes this execution's resolved external (job/component) variables for propagation via {@link Executor#EXECUTION_VARIABLES} baggage,
	 * so they end up on every log record emitted while this execution/sub-execution is current. Internal housekeeping properties (prefixed with
	 * {@link NamingUtil#internalPrefix()}, e.g. syncMode/failStatus overrides, or {@link NamingUtil#hiddenInternalPrefix()}) are excluded since
	 * they are not meaningful to a user reading logs.
	 */
	private static String serializeVariables(Properties properties) {
		if (properties == null || properties.isEmpty()) {
			return null;
		}
		List<String> keys = new ArrayList<>();
		for (Object key : properties.keySet()) {
			String name = key.toString();
			if (!name.startsWith(NamingUtil.internalPrefix()) && !name.startsWith(NamingUtil.hiddenInternalPrefix())) {
				keys.add(name);
			}
		}
		if (keys.isEmpty()) {
			return null;
		}
		Collections.sort(keys);
		StringBuilder result = new StringBuilder();
		for (String key : keys) {
			if (result.length() > 0) {
				result.append('\n');
			}
			result.append(key).append('=').append(properties.getProperty(key));
		}
		return result.toString();
	}
}
