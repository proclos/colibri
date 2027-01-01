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

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.EventSender;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.execution.Execution.ExecutionTypes;
import com.proclos.etl.core.execution.ResultCodes.Codes;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.IPersistable;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.olap.ConnectionManager;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

/**
 * Class, which holds the state information of an {@link Execution}. All components involved in an execution (the dependencies of the executable) share the same state.
 *
 * @author Christian Schwarzinger
 *
 */

public abstract class ExecutionState extends EventSender implements IPersistable {

	private static final Logger log = LogManager.getLogger(ExecutionState.class);
	private volatile boolean isExecutable = true; // set by other threads: a stop, the log export

	private int infos = 0;
	private Row metadata;
	private ResultCodes.DataTargets dataTarget = ResultCodes.DataTargets.CSV_INLINE;
	private String data;
	private Map<String, IExecutionDetail> details = new LinkedHashMap<String, IExecutionDetail>();
	private Set<IStore> storesToClose = new HashSet<IStore>();
	private IRelationalConnection internalConnection;
	/**
	 * The internal connections of finished parallel executions whose stores this state took over ({@link #takeOverFrom}),
	 * compared by identity. Each closed its connection when it finished; closing a taken-over
	 * store here reopens it (the store's persistor asks its connection again), so {@link #cleanUp()} closes each one again
	 * right after that step's stores. Before 2026-11-16 nobody did: every parallel step (a TableLoop iteration since its
	 * streaming of 2026-07-31) with a cached source left one idle connection to the internal database per run.
	 */
	private final Set<IRelationalConnection> takenOverConnections = Collections.newSetFromMap(new IdentityHashMap<>());
	private Map<String, Object> objectCache = new HashMap<>();
	private boolean cleanupDone = false;
	private volatile boolean failed;
	/** A step failed and its job went on (failStatus none): the run goes on, but ends as failed. */
	private volatile boolean toleratedFailure = false;
	private String userName = "";
	private Consumer<ExecutionState> doneCallback;
	private volatile boolean disconnectStreams = false;
	private DataChannel dataChannel;
	private volatile boolean descendantInterrupted = false;

	public void init() {
	}

	/**
	 * opens the ExecutionState and sets its state to "running".
	 * 
	 * @param context
	 *            the context the execution is running in.
	 * @param threadName
	 *            the name of the execution thread, which may access this state.
	 */
	public void open(IContext context, boolean dependent) {
		if (dependent) {
			logSettings("Changed Variables", context.getExternalVariables(), false);
		} else {
			logSettings("External variables", context.getExternalVariables(), false);
			logSettings("Variables", context.getVariables(), context.getExternalVariables(), false);
			setStartDate(Instant.now());
			setStatus(Codes.statusRunning);
			logSettings("Execution parameters", context.getParameter(), true);
		}
	}

	public void logSettings(String type, Properties prop, boolean showExecutionParams) {
		logSettings(type, prop, null, showExecutionParams);
	}

	public void logSettings(String type, Properties prop, Properties exculdeProp, boolean showExecutionParams) {
		Iterator<Object> i = prop.keySet().iterator();
		String list = "";
		int maxlength = 800; // Maximal length of Log-Message
		while (i.hasNext()) {
			String key = i.next().toString();
			if ((exculdeProp != null && exculdeProp.containsKey(key)) || (!showExecutionParams && key.startsWith(NamingUtil.internalPrefix()))
					|| key.startsWith(NamingUtil.hiddenInternalPrefix())) {
				continue;
			}
			if (key.contains(" ")) {
				key = "\"" + key + "\"";
			}
			String s = key + "=\"" + prop.getProperty(key) + "\" ";
			if (list.length() != 0 && list.length() + s.length() > maxlength) {
				log.info(type + ": " + list);
				list = "";
			}
			list = list.concat(s);
		}
		if (!list.isEmpty()) {
			log.info(type + ": " + list);
		}
	}

	/**
	 * closes the ExecutionState and sets its state accordingly to what has happened during the execution, which is all reflected in this ExecutionState objects properties. *
	 * initialWarnings/initialErrors is only relevant for dependent jobs and indicates the number of Warnings/Errors since last opening of Execution State
	 */
	public Codes close(boolean dependent, int initialWarnings, int initialErrors) {
		Codes code;
		if (getStatus().equals(Codes.statusStopped) || getStatus().equals(Codes.statusInterrupted)) {
			code = getStatus();
		} else { // execution is not already stopped.
			code = Codes.statusOK;
			if (getWarnings() > 0)
				code = Codes.statusWarnings;
			if (getErrors() > 0)
				code = Codes.statusErrors;
			// if aborted on errors
			if (!isExecutable() || (!dependent && toleratedFailure))
				code = Codes.statusFailed;
			if (getStatus().equals(Codes.statusStopping))
				code = Codes.statusStopped;
			if (getStatus().equals(Codes.statusInterrupting) || hasInterruptedDescendant()
					|| (getStatus().equals(Codes.statusStopping) && Thread.currentThread().isInterrupted()))
				code = Codes.statusInterrupted;
		}
		if (!dependent) {
			setStopDate(Instant.now());
			setExecutable(false);
			if (getParentId() == null) { // we are not a parallel child state but real execution root
				ConnectionManager.getInstance().save(); // we save any changes done to olap databases
			}
			// setStatus(code); cschw 27.8: do this after cleanup
		} else {
			// the returned Status for dependent subjobs is Error/Warning only if since start of subjob a new Error/Warning occured
			if (code.equals(Codes.statusErrors)) {
				if (initialErrors == getErrors() && initialWarnings == getWarnings())
					code = Codes.statusOK;
				else if (initialErrors == getErrors())
					code = Codes.statusWarnings;
			} else if (code.equals(Codes.statusWarnings)) {
				if (initialWarnings == getWarnings())
					code = Codes.statusOK;
			}
		}
		return code;
	}

	protected void clearStores() {
		getStoresToClose().clear();
	}

	/** The connection a store's persistence uses, null where it has none or can't say. */
	private static IRelationalConnection connectionOf(IStore store) {
		try {
			return store.hasDefinition() ? store.getDefinition().getConnection() : null;
		} catch (ComponentRuntimeException e) {
			return null;
		}
	}

	public void cleanUp() {
		if (!cleanupDone) {
			if (doneCallback != null) {
				doneCallback.accept(this);
				doneCallback = null; // a finished state may stay in memory for a while: it must not keep the callback's owner alive
			}
			try {
				int numberOfStores = getStoresToClose().size();
				if (numberOfStores > 0) {
					log.debug("Starting to clean the stores ... ");
				}
				int i = 1;
				Set<IStore> toClose = getStoresToClose();
				// first the stores taken over from parallel steps, one step at a time: closing such a store reopens the step's
				// connection (to drop its table), which is closed again right after that step's stores. So at most one
				// connection of a step is open at a time, however many steps a job had, and the stores are closed at the same
				// point as always (readers of them are not affected).
				int connectionsClosed = 0;
				if (!takenOverConnections.isEmpty()) {
					Map<IRelationalConnection, List<IStore>> byStep = new IdentityHashMap<>();
					for (IStore s : toClose) {
						IRelationalConnection c = connectionOf(s);
						if (c != null && takenOverConnections.contains(c)) {
							byStep.computeIfAbsent(c, k -> new ArrayList<>()).add(s);
						}
					}
					for (IRelationalConnection c : takenOverConnections) {
						for (IStore s : byStep.getOrDefault(c, List.of())) {
							try {
								s.close();
								if (i % 100 == 0) {
									log.debug("Number of stores closed: " + i);
								}
								i++;
							} catch (ComponentRuntimeException e) {
								log.warn("Error removing persistent structures of a parallel step: " + Errors.describe(e));
							}
						}
						try {
							c.keep(false);
							c.close();
							connectionsClosed++;
						} catch (RuntimeException e) {
							log.warn("Error closing the internal connection of a parallel step: " + Errors.describe(e), Errors.internal(e));
						}
					}
					byStep.values().forEach(toClose::removeAll);
					takenOverConnections.clear();
				}
				// two pass close. close internal stores first to ensure close of internal connection before potential external connection hang
				Set<IStore> internalClosed = new HashSet<IStore>();
				if (internalConnection != null) {
					for (IStore s : toClose) {
						try {
							if (s.hasDefinition() && s.getDefinition().isTransientStore()) {
								s.close();
								if (i % 100 == 0) {
									log.debug("Number of stores closed: " + i);
								}
								i++;
								internalClosed.add(s);
							}
						} catch (ComponentRuntimeException e) {
							log.warn("Error removing internal persistent structures: " + Errors.describe(e));
						}
					}
					internalConnection.keep(false);
					internalConnection.close();
					internalConnection = null;
				}
				toClose.removeAll(internalClosed);
				for (IStore s : toClose) {
					try {
						s.close();
						if (i % 100 == 0) {
							log.debug("Number of stores closed: " + i);
						}
						i++;
					} catch (ComponentRuntimeException e) {
						log.warn("Error removing external persistent structures: " + Errors.describe(e));
					}
				}
				objectCache.clear();
				log.info("Finished cleanup" + ((numberOfStores > 0) ? " (Stores closed: " + numberOfStores
						+ (connectionsClosed > 0 ? ", connections of parallel steps closed: " + connectionsClosed : "") + ")" : ""));
				setStopDate(Instant.now());
				clearStores();
			} finally {
				cleanupDone = true;
			}
		}
	}

	public void addDetails(Map<String, IExecutionDetail> contextDetails) {
		for (IExecutionDetail d : contextDetails.values()) {
			IExecutionDetail summedDetail = details.get(d.getLocator());
			if (summedDetail != null) {
				summedDetail.setProcessedInputRows(summedDetail.getProcessedInputRows() + d.getProcessedInputRows());
				summedDetail.setProcessedOutputRows(summedDetail.getProcessedOutputRows() + d.getProcessedOutputRows());
				summedDetail.setRuntime(summedDetail.getRuntime() + d.getRuntime());
				summedDetail.setInputCalls(summedDetail.getInputCalls() + d.getInputCalls());
				summedDetail.setOutputCalls(summedDetail.getOutputCalls() + d.getOutputCalls());
			} else {
				d.setResultId(getId());
				details.put(d.getLocator(), d);
			}
		}
	}

	/**
	 * sets the state to "stopped" and the {@link #isExecutable()} to false. So all components sharing this state and periodically checking this flag know, that the execution is
	 * stopped and all processing within the components should be terminated cleanly.
	 */
	public void stop() {
		log.info("Execution " + getId() + " is stopped.");
		synchronized (this) { // goOnAfterFailure must see both or neither
			setExecutable(false);
			setStatus(Codes.statusStopping);
		}
		setDisconnectStreams(true);
		fireExecutionStopping(this);
	}

	public void interrupt() throws ComponentRuntimeException {
		log.info("Requested interrupt of execution (ID: " + getId() + ")");
		synchronized (this) { // as in stop
			setExecutable(false);
			setStatus(ResultCodes.Codes.statusInterrupting);
		}
		StateManager.getInstance().save(this);
		fireExecutionStopping(this);
	}

	/**
	 * Marks that a descendant of this execution (e.g. a parallel sub-execution) required a forced interrupt rather
	 * than stopping gracefully. This execution's own thread may never itself be interrupted - e.g. a parallel job
	 * just unblocks once its children finish - so without this, {@link #close(boolean, int, int)} would report a
	 * plain graceful "Stopped" even though a hard stop occurred somewhere in this execution's tree.
	 */
	public void markDescendantInterrupted() {
		this.descendantInterrupted = true;
	}

	public boolean hasInterruptedDescendant() {
		return descendantInterrupted;
	}

	/**
	 * like {@link #stop()} but sets the state to aborted, indicating that the execution never started to process.
	 */
	public void abort() {
		if (isExecutable()) {
			log.info("Execution " + getId() + " is aborted.");
			setExecutable(false);
			setDisconnectStreams(true);
		}
		setStatus(Codes.statusAborted);
	}

	/**
	 * sets the {@link #isExecutable()} flag, indication whether components sharing this state should cleanly terminate executing.
	 * 
	 * @param isExecutable
	 *            false if execution is to be stopped.
	 */
	public void setExecutable(boolean isExecutable) {
		this.isExecutable = isExecutable;
	}

	/**
	 * Determines if the components sharing this state shall be continuing executing or terminate cleanly. components should periodically query this state property in a way to achieve
	 * transaction save execution.
	 * 
	 * @return true if execution shall go on, false if it should be stopped.
	 */
	public boolean isExecutable() {
		return isExecutable;
	}

	/**
	 * adds a number of infos to the info count
	 * 
	 * @param infos
	 *            the number of infos to add
	 */
	public void addInfos(int infos) {
		this.infos += infos;
	}

	public int getInfos() {
		return infos;
	}

	/**
	 * gets the meta-data (column description). This only works if the executable is of type {@link com.proclos.etl.core.source.ISource} and produces some date while executing.
	 * 
	 * @return the source meta-data
	 */
	public Row getMetadata() {
		return metadata;
	}

	/**
	 * sets the meta-date (column description).
	 * 
	 * @param metadata
	 */
	public void setMetadata(Row metadata) {
		this.metadata = metadata;
	}

	/**
	 * gets the DataTarget of an executing {@link com.proclos.etl.core.source.ISource}. This describes, where the produced data is written to (inline in this state, to a console or to
	 * a datastore)
	 * 
	 * @return the DataTarget
	 */
	public ResultCodes.DataTargets getDataTarget() {
		return dataTarget;
	}

	/**
	 * sets the DataTarget of an executing {@link com.proclos.etl.core.source.ISource}
	 * 
	 * @param dataTarget
	 */
	public void setDataTarget(ResultCodes.DataTargets dataTarget) {
		this.dataTarget = dataTarget;
	}

	/**
	 * gets the data an executable writes to this state. Currently used only if the executable is of type {@link com.proclos.etl.core.source.ISource}.
	 * 
	 * @return the data
	 */
	public String getData() {
		return data;
	}

	/**
	 * sets the data. Currently used only if the executable is of type {@link com.proclos.etl.core.source.ISource} to store the produced data.
	 * 
	 * @param data
	 *            the data to set.
	 */
	public void setData(String data) {
		this.data = data;
	}

	public Map<String, IExecutionDetail> getDetails() {
		return details;
	}

	public void addStoresToClose(Collection<IStore> stores) {
		storesToClose.addAll(stores);
	}

	/**
	 * Takes over the stores of a finished parallel execution, for delayed removal and read-only reuse, and the internal
	 * connections they use, which this state closes after them ({@link #cleanUp()}). The other state keeps neither.
	 */
	public synchronized void takeOverFrom(ExecutionState other) {
		synchronized (other) {
			if (!other.storesToClose.isEmpty()) {
				if (other.internalConnection != null) {
					takenOverConnections.add(other.internalConnection);
				}
				storesToClose.addAll(other.storesToClose);
				other.storesToClose.clear();
			}
			takenOverConnections.addAll(other.takenOverConnections); // what it had taken over from its own parallel steps
			other.takenOverConnections.clear();
		}
	}

	public Set<IStore> getStoresToClose() {
		return storesToClose;
	}

	public boolean isFailed() {
		return failed;
	}

	public void setFailed(boolean failed) {
		this.failed = failed;
		setExecutable(!failed); // in theory this allows resetting a failed execution. not used now.
	}

	/**
	 * After a failed step, for a job that goes on nevertheless: the components may run again. The run still ends as failed.
	 *
	 * @return whether the run goes on: not when it was stopped, or when its configuration is invalid
	 */
	public synchronized boolean goOnAfterFailure() {
		if (isExecutable()) {
			return true;
		}
		if (!Codes.statusRunning.equals(getStatus()) || hasInterruptedDescendant()) {
			return false;
		}
		toleratedFailure = true;
		setFailed(false);
		return true;
	}

	/** A parallel step failed and this run goes on, see {@link #goOnAfterFailure}. */
	public void noteToleratedFailure() {
		toleratedFailure = true;
	}

	public boolean hasToleratedFailure() {
		return toleratedFailure;
	}

	/**
	 * This run failed: data is missing or a step did not do its work. The run ends as failed and its components stop, at once and
	 * whatever becomes of the log; the log line, which {@link IContext#fail} writes along, only counts as an error for the display.
	 *
	 * @param reason what the user is told; the first reason of a run stays
	 */
	public void fail(String reason) {
		synchronized (this) {
			if ((getFirstErrorMessage() == null || getFirstErrorMessage().isBlank()) && reason != null) {
				String line = reason.strip().lines().findFirst().orElse("");
				setFirstErrorMessage(line.length() > 1000 ? line.substring(0, 1000) + "…" : line);
			}
		}
		setFailed(true);
	}

	/** Fails this run and logs why, see {@link IContext#fail}. */
	public void fail(Logger log, String reason, Throwable cause) {
		fail(reason);
		try (Scope _ = Baggage.current().toBuilder().put(Executor.FAILURE_HANDLED, "true").build().makeCurrent()) {
			log.error(reason, cause);
		}
	}

	public synchronized IRelationalConnection getInternalConnection() throws ComponentRuntimeException {
		if (internalConnection == null) {
			try {
				internalConnection = InternalConnectionManager.getInstance().getInternalConnectionInstance(this);
			} catch (ConfigurationException e) {
				throw new ComponentRuntimeException(e);
			}
		}
		return internalConnection;
	}

	public Map<String, Object> getObjectCache() {
		return objectCache;
	}

	protected void setUserName(String userName) {
		this.userName = userName;
	}

	public String getUserName() {
		return userName;
	}

	public void setDoneCallback(Consumer<ExecutionState> doneCallback) {
		this.doneCallback = doneCallback;
	}

	public boolean isDisconnectStreams() {
		return disconnectStreams;
	}

	public void setDisconnectStreams(boolean disconnectStreams) {
		this.disconnectStreams = disconnectStreams;
	}

	/** Synchronized: the run and its reader ask for it at the same time, and with a channel each they would wait for good. */
	public synchronized DataChannel getDataChannel() {
		if (dataChannel == null) {
			dataChannel = new DataChannel();
		}
		return dataChannel;
	}

	public synchronized void setDataChannel(DataChannel dataChannel) {
		this.dataChannel = dataChannel;
	}

	public abstract void addErrors(int errors);

	public abstract int getErrors();

	public abstract void addWarnings(int warnings);

	public abstract int getWarnings();

	public abstract void setFirstErrorMessage(String errorMessage);

	public abstract String getFirstErrorMessage();

	public abstract void setStartDate(Instant startDate);

	public abstract Instant getStartDate();

	public abstract void setStopDate(Instant stopDate);

	public abstract Instant getStopDate();

	public abstract Codes getStatus();

	public abstract void setStatus(Codes status);

	public abstract String getName();

	public abstract String getType();

	public abstract String getProject();

	public abstract ExecutionTypes getExecutionType();

	public abstract Long getId();

	public abstract Long getParentId();

	public abstract void setParentId(Long parentId);

	public abstract boolean isTransientState();

	public abstract void setTransientState(boolean transientState);

}
