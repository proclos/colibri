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

package com.proclos.etl.core.source.processor;

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.IStore;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.util.Tuple;

public abstract class Processor implements IProcessor {

	private ArrayList<IStore> persistences = new ArrayList<IStore>();
	private int start = 0;
	private int end = Integer.MAX_VALUE;
	private int rowsAccepted = 0;
	private static final Logger log = LogManager.getLogger(Processor.class);
	private int logBlockSize = 0;
	private boolean stopped = false;
	private boolean complete = false; // read to the end: not broken off, not stopped
	private Column rowCountColumn;
	private IProcessor sourceProcessor;
	private IComponent owner;
	private Facets facet;
	private boolean logInfo = true;
	private boolean initialized = false;
	private Row lastCurrentRow;

	public String getName() {
		return owner != null ? owner.getName() : "";
	}

	protected ExecutionState getState() {
		return (owner != null && owner.getContext() != null) ? owner.getContext().getState() : null;
	}

	/** Logs an error and fails the run this processor reads for, see {@link com.proclos.etl.core.context.IContext#fail}. */
	protected void fail(Logger log, String reason, Throwable cause) {
		if (getState() != null) {
			getState().fail(log, reason, cause);
		} else {
			log.error(reason, cause);
		}
	}

	public Tuple<IStore, Boolean> addPersistor(PersistorDefinition definition) throws ComponentRuntimeException {
		definition.setInput(current());
		Tuple<IStore, Boolean> persistorStatus = DatastoreManager.getInstance().provide(definition, true);
		if (persistorStatus.getSecond()) {
			persistences.add(persistorStatus.getFirst());
			if (getState() != null) {
				getState().getStoresToClose().remove(persistorStatus.getFirst()); // one with the same key, discarded: this one replaces it
				getState().getStoresToClose().add(persistorStatus.getFirst());
			}
		}
		return persistorStatus;
	}

	public IStore removePersistor(Locator locator) throws ComponentRuntimeException {
		Iterator<IStore> iterator = persistences.iterator();
		while (iterator.hasNext()) {
			IStore store = iterator.next();
			if (store.getLocator().equals(locator.toString())) {
				iterator.remove();
				return store;
			}
		}
		return null;
	}

	public IProcessor getSourceProcessor() {
		return sourceProcessor;
	}

	public List<IProcessor> getProcessorChain() {
		LinkedList<IProcessor> result = new LinkedList<IProcessor>();
		IProcessor p = sourceProcessor;
		while (p != null) {
			result.add(0, p);
			p = p.getSourceProcessor();
		}
		// add self at last position
		result.add(this);
		return result;
	}

	public void setSourceProcessor(IProcessor sourceProcessor) {
		this.sourceProcessor = sourceProcessor;
	}

	protected boolean isExecutable() {
		return (!stopped && (getState() != null) ? getState().isExecutable() : !stopped);
	}

	protected abstract boolean fillRow(Row row) throws Exception;

	protected abstract Row getRow() throws ComponentRuntimeException;

	protected abstract void init() throws ComponentRuntimeException;

	/** The account this processor's calls are charged to: its owner's ({@link ExecutionTimer}); null without owner. */
	protected ExecutionTimer.Account getTimeAccount() {
		return owner != null ? owner.getTimeAccount() : null;
	}

	public void initialize() throws ComponentRuntimeException {
		ExecutionTimer.enter(getTimeAccount());
		try {
			initializeTimed();
		} finally {
			ExecutionTimer.exit();
		}
	}

	private void initializeTimed() throws ComponentRuntimeException {
		if (!initialized) {
			init();
		}
		initialized = true;
	}

	public boolean isInitialized() {
		return initialized;
	}

	private boolean hasNext() throws Exception {
		return (rowsAccepted < end) && fillRow(getRow());
	}

	protected void persist(Row row) throws ComponentRuntimeException {
		for (IStore def : persistences) {
			def.write();
		}
	}

	protected void commit() throws ComponentRuntimeException {
		for (IStore def : persistences) {
			log.debug("Committing datastore " + def.toString());
			try {
				def.commit(complete);
			} finally { // rows its database refused: logged where it happened
				if (def.getFailure() != null && getState() != null) {
					getState().fail(def.getFailure());
				}
			}
		}
		persistences.clear();
	}

	public Row current() throws ComponentRuntimeException {
		if (!initialized) {
			throw new ComponentRuntimeException("Processor has not been initialized.");
		}
		return isClosed() ? lastCurrentRow : getRow();
	}

	protected String getFinishedText() {
		return "Lines read from " + getLogDisplayType() + " " + getName() + ": " + rowsAccepted;
	}

	private void log(String text) {
		if ((Facets.INPUT.equals(getFacet()) || Facets.OUTPUT.equals(getFacet())) && logInfo)
			log.info(text);
		else
			log.debug(text);

	}

	protected boolean logProgress() {
		// only apply for last processor in chain of owning component
		List<IProcessor> processors = owner.getContext().getProcessorsByOwner(owner);
		if (processors.size() > 0 && this.equals(processors.get(processors.size() - 1))) {
			log.info(rowsAccepted + " rows processed from " + getLogDisplayType() + " " + getOwnerName() + ".");
			return true;
		}
		return false;
	}

	public Row next() throws ComponentRuntimeException {
		ExecutionTimer.enter(getTimeAccount());
		try {
			return nextTimed();
		} finally {
			ExecutionTimer.exit();
		}
	}

	private Row nextTimed() throws ComponentRuntimeException {
		if (!initialized) {
			throw new ComponentRuntimeException("Processor has not been initialized.");
		}
		if (isClosed()) {
			return null;
		}
		lastCurrentRow = current();
		if (logBlockSize != 0 && rowsAccepted == 0) {
			log("Retrieving data from " + getLogDisplayType() + " " + getName());
		}
		try {
			if (isExecutable()) {
				if (hasNext()) {
					rowsAccepted++;
					if (rowCountColumn != null) {
						rowCountColumn.setValue(rowsAccepted);
					}
					if (logBlockSize != 0) {
						if (owner != null && (rowsAccepted % logBlockSize == 0 || rowsAccepted == 1))
							logProgress();
					}

					Row current = current();
					persist(current);
					return current; // return row if there is one
				} else {
					// else we are finished; the source below also ends when the run is stopped or failed
					complete = isExecutable();
					boolean logged = false;
					if (logBlockSize != 0 && rowsAccepted % logBlockSize != 0 && owner != null) {
						logged = logProgress();
					}
					if (!logged)
						log(getFinishedText());
					close();
				}
			} else {
				close();
			}
			return null;
		} catch (Exception e) {
			close();
			log.debug("Can't get next row in source " + getName() + ": " + Errors.describe(e));
			throw new ComponentRuntimeException(Errors.describe(e), e); // the handler logs it with this cause
		}
	}

	public void setFirstRow(int start) {
		ExecutionTimer.enter(getTimeAccount());
		try {
			setFirstRowTimed(start);
		} finally {
			ExecutionTimer.exit();
		}
	}

	private void setFirstRowTimed(int start) {
		start = Math.max(start, 0);
		this.start = start;
		boolean hasData = true;
		try {
			while ((rowsAccepted < start) && hasData) {
				hasData = hasNext();
				if (!hasData) {
					complete = isExecutable();
					close();
				} else {
					rowsAccepted++;
					lastCurrentRow = current();
				}
			}
		} catch (Exception e) {
			fail(log, "Can't get next row in source " + getName() + ": " + Errors.describe(e), Errors.internal(e));
			log.debug("", e);
		}

	}

	public void setLastRow(int end) {
		if (end <= 0)
			end = Integer.MAX_VALUE;
		this.end = end;
	}

	public int getFirstRow() {
		return start;
	}

	public int getLastRow() {
		return end;
	}

	public void run() throws ComponentRuntimeException {
		Row row = current();
		while (row != null)
			row = next();
	}

	protected abstract void cleanUp();

	public final void close() {
		if (!stopped) {
			ExecutionTimer.enter(getTimeAccount());
			try {
				closeTimed();
			} finally {
				ExecutionTimer.exit();
			}
		}
	}

	private void closeTimed() {
		// indicate that we are finished
		try {
			commit();
		} catch (ComponentRuntimeException e) {
			fail(log, "Unable to commit datastore backend for processor " + getName() + ": " + Errors.describe(e), null);
		}
		stopped = true;
		for (IProcessor p : getProcessorChain()) {
			if (!p.isClosed())
				p.close();
		}
		cleanUp();
	}

	public boolean isClosed() {
		return stopped == true;
	}

	public Views getFormat() {
		return Views.NONE;
	}

	public int getRowsAccepted() {
		return rowsAccepted;
	}

	public IColumn getRowCountColumn() {
		if (rowCountColumn == null) {
			rowCountColumn = new Column("#_#RowCount#_#");
			rowCountColumn.setValueType(Integer.class);
			rowCountColumn.setValue(rowsAccepted);
		}
		return rowCountColumn;
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return getRow().clone();
	}

	public void setOwner(IComponent owner) {
		this.owner = owner;
	}

	public IComponent getOwner() {
		return owner;
	}

	public void setFacet(Facets facet) {
		this.facet = facet;
	}

	protected void setLogInfo(boolean logInfo) {
		this.logInfo = logInfo;
	}

	public Facets getFacet() {
		return facet;
	}

	public String getLogDisplayType() {
		return owner != null ? owner.getLocator().getManager().substring(0, owner.getLocator().getManager().length() - 1) : "processor";
	}

	protected String getOwnerName() {
		return owner != null ? owner.getName() : getName();
	}

	public void setLogBlockSize(int logBlockSize) {
		this.logBlockSize = logBlockSize;
	}

	protected IProcessor initProcessor(IProcessor processor, Facets facet) throws ComponentRuntimeException {
		return getOwner().initProcessor(processor, facet);
	}

	protected Logger getLog() {
		return log;
	}

	public List<String> getColumnValues(int index) throws ComponentRuntimeException {
		List<String> result = new ArrayList<>();
		Row row = current();
		while (row != null) {
			row = next();
			if (row != null && index < row.size()) {
				IColumn c = row.getColumn(index);
				result.add(c.getValueAsString());
			}
		}
		return result;
	}

}
