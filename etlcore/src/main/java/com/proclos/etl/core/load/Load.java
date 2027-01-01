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

package com.proclos.etl.core.load;

import com.proclos.etl.core.util.Errors;

import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.config.load.LoadConfigurator;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.execution.ExecutionTimer;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.node.RelationalNode.UpdateModes;
import com.proclos.etl.core.source.IView;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.IView.Views;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.RecodingProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.util.PersistenceUtil;
import com.proclos.etl.core.util.Recoder;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

/**
 * Abstract Implementation class for {@link ILoad} Interface. All Loads should inherit from this class.
 * 
 * @author Christian Schwarzinger
 *
 */
public abstract class Load extends Component implements ILoad {

	private static final Logger log = LogManager.getLogger(Load.class);
	private Modes mode;
	private IConnection connection;
	private int startLine;
	private int lastLine;
	private int logBlockSize;

	public abstract void executeLoad();

	public void execute() {
		if (isExecutable()) {
			Baggage baggage = Baggage.current();
			baggage = baggage.toBuilder().put(Executor.LOCATOR, getLocator().toString()).build();
			ExecutionTimer.enter(getTimeAccount());
			try (Scope _ = baggage.makeCurrent()) {
				getContext().registerLoad(this); // register as processable
				executeLoad();
			} finally {
				ExecutionTimer.exit();
			}
		}
	}

	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	public LoadConfigurator getConfigurator() {
		return (LoadConfigurator) super.getConfigurator();
	}

	protected SourceManager getSourceManager() {
		return (SourceManager) getManager(ITypes.Sources);
	}

	public Modes getMode() {
		return mode;
	}

	/**
	 * sets the load mode externally
	 * 
	 * @param mode the load mode
	 */
	public void setMode(Modes mode) {
		this.mode = mode;
	}

	protected String getEncoding() throws ComponentRuntimeException {
		if (hasConnection()) {
			return getConnection().getEncoding();
		}
		return StandardCharsets.UTF_8.name();
	}

	public IConnection getConnection() throws ComponentRuntimeException {
		return connection;
	}

	public boolean hasConnection() {
		return connection != null;
	}

	protected void setConnection(IConnection connection) {
		this.connection = connection;
	}

	protected IView getView() throws ComponentRuntimeException {
		IComponent view = getSourceManager().getFirst();
		if (view instanceof IView) {
			return ((IView) view);
		} else
			throw new ComponentRuntimeException("Load needs to have set a view as source.");
	}

	// This setting will get obsolete //
	protected int getFirstRow() throws ComponentRuntimeException {
		try {
			startLine = Math.max(Integer.parseInt(getParameter("start", "1")) - 1, 0);
			if (startLine != 0)
				log.info("Parameter start line in load " + getName() + " is obsolete, use transform TableView for this setting.");
			return startLine;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to parse number of start line: " + Errors.describe(e), e);
		}
	}

	// This setting will get obsolete //
	protected int getLastRow() throws ComponentRuntimeException {
		try {
			lastLine = Math.min(Integer.parseInt(getParameter("end", String.valueOf(Integer.MAX_VALUE - 1))), Integer.MAX_VALUE - 1);
			if (lastLine - 1 < startLine) {
				throw new ConfigurationException("Failure in load " + getName() + ", parameter end can not be smaller than start parameter");
			}
			if (lastLine != Integer.MAX_VALUE - 1)
				log.info("Parameter end line in load " + getName() + " is obsolete, use transform TableView for this setting.");
			return lastLine;
		} catch (Exception e) {
			throw new ComponentRuntimeException("Failed to parse number of end line: " + Errors.describe(e), e);
		}
	}

	private IProcessor getProcessorInternal(IProcessor processor) throws ComponentRuntimeException {
		int lastRow = getLastRow();
		if (lastRow >= Integer.MAX_VALUE - 1)
			processor.setLastRow(processor.getLastRow());
		else
			processor.setLastRow(Math.min(processor.getLastRow(), processor.getFirstRow() + lastRow));
		processor.setFirstRow(processor.getFirstRow() + getFirstRow());
		return initProcessor(new RecodingProcessor(processor, Recoder.internalCoding, getEncoding()), Facets.INPUT);
	}

	protected IProcessor getProcessor() throws ComponentRuntimeException {
		IProcessor rows = getView().getProcessor();
		return getProcessorInternal(rows);
	}

	protected IProcessor getProcessor(IView.Views view) throws ComponentRuntimeException {
		IProcessor rows = getView().getProcessor(view);
		return getProcessorInternal(rows);
	}

	public Row getOutputDescription() throws ComponentRuntimeException {
		return getSourceManager().getFirst().getOutputDescription();
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		if (hasConnection())
			getConnection().open();
		try (IProcessor processor = getView().isTreeBased() ? getProcessor(Views.PCWA) : getProcessor();) {
			processor.setLastRow(10);
			processor.run();
		}
	}

	protected UpdateModes getDataPersistenceMode() {
		return PersistenceUtil.getDataPersistenceMode(getMode());
	}

	protected int getLogBlockSize() {
		return logBlockSize;
	}

	public void init() throws InitializationException {
		try {
			super.init();
			if (getConfigurator().hasSource()) {
				addManager(new SourceManager());
				getSourceManager().add(getConfigurator().getSource());
			}
			mode = getConfigurator().getMode();
			connection = getConfigurator().getConnection();
			logBlockSize = Integer.parseInt(getParameter().getProperty("logBlockSize", "0"));
			if (connection != null) {
				ConnectionManager manager = new ConnectionManager();
				manager.add(connection);
				addManager(manager);
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}
}
