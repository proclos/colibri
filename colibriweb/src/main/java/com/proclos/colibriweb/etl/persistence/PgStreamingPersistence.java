/*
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

package com.proclos.colibriweb.etl.persistence;

import com.proclos.colibriweb.system.ExecutionLogInterceptor;
import com.proclos.etl.core.util.Errors;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.ConnectionManager;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.persistence.IPersistence;
import com.proclos.etl.core.persistence.IStoreBackend;
import com.proclos.etl.core.persistence.PersistorDefinition;
import com.proclos.etl.core.persistence.generic.PersistenceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;
import com.proclos.etl.core.util.TypeConversionUtil;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

public class PgStreamingPersistence implements IStoreBackend {

	private static final Tracer TRACER = GlobalOpenTelemetry.getTracer("etl.persistence");
	private static final Logger log = LogManager.getLogger(PgStreamingPersistence.class);

	private static final int PIPESIZE = 4 * 1024 * 1024; // 4 MB

	private PersistorDefinition definition;
	private IPersistence persistence;
	private int rowCount = 0;
	private String seperator = CSVFormat.POSTGRESQL_CSV.getDelimiterString();
	private Character quote = CSVFormat.POSTGRESQL_CSV.getQuoteCharacter();
	private Character escape = CSVFormat.POSTGRESQL_CSV.getEscapeCharacter();
	private ExecutorService executor;
	private Future<Long> streamerResult;
	private Locator temporaryLocator;
	private Object[] values;
	private CSVPrinter csvPrinter;

	private volatile String failure;

	/** Logs why rows are missing and keeps the first reason, for the run that commits this store. */
	private void rowsLost(String reason, Exception e) {
		if (failure == null) {
			failure = reason;
		}
		log.error(reason, Errors.internal(e));
	}

	@Override
	public String getFailure() {
		return failure;
	}

	private class DataStreamer implements Callable<Long> {

		private PipedInputStream in;
		private long lines = -1l;

		public DataStreamer(PipedInputStream in) {
			this.in = in;
		}

		@Override
		public Long call() {
			BaseConnection connection = null;
			ConnectionManager manager = new ConnectionManager();
			Span span = TRACER.spanBuilder("db.copy").setSpanKind(SpanKind.CLIENT).startSpan();
			try (Scope scope = span.makeCurrent()) {
				IConnection asyncConnection = manager.add(getDefinition().getConnection().getConfigurator().getXML());
				asyncConnection.keep(false);
				connection = (BaseConnection) asyncConnection.open();
				CopyManager cm = new CopyManager(connection);
				String columnDefinition = String.join("\",\"", getDefinition().getColumnDefinition().getColumnNames());
				String targetTable = getTargetLocator().getPersistentName();
				span.setAttribute("db.sql.table", targetTable);
				String copyCommand = "COPY " + targetTable + "(\"" + columnDefinition + "\") FROM STDIN DELIMITER '" + seperator
						+ "' QUOTE '" + quote + "' ESCAPE '" + escape + "' CSV ";
				lines = cm.copyIn(copyCommand, in, PIPESIZE);
				span.setAttribute("db.rows", lines);
			} catch (Exception e) {
				span.recordException(e);
				try {
					in.close();
				} catch (IOException e2) {
				}
				rowsLost("Failed to stream data to postgres connection: " + Errors.describe(e), e);
				lines = -1l;
				if (connection != null) {
					try {
						connection.rollback();
					} catch (SQLException e1) {
					}
				}
			} finally {
				if (connection != null) {
					if (lines > 0) {
						try {
							connection.commit();
							connection.close();
						} catch (Exception e) {
							lines = -1l; // nothing was stored: a fail-safe load must keep the former table
							rowsLost("Failed to commit streamed data: " + Errors.describe(e), e);
						}
					} else {
						try {
							connection.rollback();
						} catch (SQLException e1) {
						}
					}
				}
				manager.disconnect();
				span.end();
			}
			return lines;
		}
	}

	private Locator getTargetLocator() throws ComponentRuntimeException {
		return getDefinition().isFailSave() ? getTemporaryLocator() : getDefinition().getLocator();
	}

	private Locator getTemporaryLocator() throws ComponentRuntimeException {
		if (temporaryLocator == null) {
			temporaryLocator = getDefinition().getLocator().clone().reduce().add(getDefinition().getLocator().getName() + NamingUtil.internal("temporary"));
			temporaryLocator.setPersistentTable(getDefinition().getLocator().getPersistentTable() + NamingUtil.internal("temporary"));
			temporaryLocator.setPersistentSchema(getDefinition().getLocator().getPersistentSchema());
		}
		return temporaryLocator;
	}

	@Override
	public void write() throws ComponentRuntimeException {
		if (streamerResult != null && !streamerResult.isDone()) { // stream is active
			Row row = getDefinition().getColumnDefinition();
			for (int i = 0; i < values.length; i++) {
				values[i] = TypeConversionUtil.convert(row.getColumn(i));
			}
			try {
				csvPrinter.printRecord(values); // no intermediate string
			} catch (IOException e) {
				throw new ComponentRuntimeException(e);
			}
			rowCount++;
		} else {
			throw new ComponentRuntimeException("Failed to stream to backend. Backend is closed.");
		}
	}

	@Override
	public void commit() throws ComponentRuntimeException {
		if (streamerResult != null) {
			try {
				csvPrinter.flush();
				csvPrinter.close();
				Long linesWritten = streamerResult.get();
				log.info("Records loaded to persistence " + getTargetLocator().getPersistentName() + ": " + linesWritten);
				if (getDefinition().isFailSave()) {
					ExecutionLogInterceptor.flush(); // errors reach the execution's state with its log, which is written in batches
					if (linesWritten >= 0 && getDefinition().isComplete() && getDefinition().getConnection().getContext().isExecutable()) {
						getPersistence().renameTable( // drops the former table in the same transaction
								getTemporaryLocator(), getDefinition().getLocator(), getDefinition().getColumnDefinition(), false);
					} else {
						getPersistence().dropTable(getTemporaryLocator());
					}
				}
			} catch (Exception e) {
				throw new ComponentRuntimeException(e);
			} finally {
				streamerResult = null;
				csvPrinter = null;
				getPersistence().close(); // free persistence modules not needed any more for disconnect on close.
				if (executor != null) {
					executor.shutdownNow();
					executor = null;
				}
			}
		}
	}

	@Override
	public long getCurrentRowCount() throws ComponentRuntimeException {
		return rowCount;
	}

	@Override
	public void close() throws ComponentRuntimeException {
		try {
			if (csvPrinter != null) {
				csvPrinter.flush();
				csvPrinter.close();
				csvPrinter = null;
			}
			if (streamerResult != null) {
				streamerResult.get();
				streamerResult = null;
			}
			switch (getDefinition().getMode()) {
			case TEMPORARY: {
				// delete all used schemas. this may also delete other (temp) tables in there, but we do not care.
				getPersistence().disconnect();
				break; // do not close internal connection, which is shared for multiple stores of same state and will be closed by state itself.
			}
			default: {
				getDefinition().getConnection().keep(false);
				getDefinition().getConnection().close();
				break;
			}
			}
			if (executor != null) {
				executor.shutdownNow();
				executor = null;
			}
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	public String getKey() {
		return definition.getLocator().toString();
	}

	@Override
	public void setDefinition(PersistorDefinition definition) throws ComponentRuntimeException {
		this.definition = definition;
		setWriteable();
	}

	@Override
	public PersistorDefinition getDefinition() throws ComponentRuntimeException {
		return definition;
	}

	@Override
	public void setWriteable() throws ComponentRuntimeException {
		try {
			getPersistence().getPersistentName(getTargetLocator()); // TODO ensure schema is created first.
			switch (getDefinition().getMode()) {
			case CREATE: { // create new backend table
				getPersistence().createTable(getTargetLocator(), getDefinition().getColumnDefinition(), false);
				break;
			}
			case TEMPORARY: { // create new backend table
				// drop if not already in use
				getPersistence().dropTable(getTargetLocator());
				// get it - create it new if drop succeeded
				getPersistence().getTable(getTargetLocator(), getDefinition().getColumnDefinition());
				break;
			}
			case UPDATE: {// create backend table if needed and delete all data from existing table
				getPersistence().getTable(getTargetLocator(), getDefinition().getColumnDefinition());
				getPersistence().clear(getTargetLocator());
				break;
			}
			default: { // ensure that there is a table
				getPersistence().getTable(getTargetLocator(), getDefinition().getColumnDefinition());
			}
			}
			if (getDefinition().getColumnDefinition().size() == 0) {
				throw new ComponentRuntimeException("Empty column defintion set. Aborting.");
			}
			executor = Executors.newSingleThreadExecutor();
			values = new Object[getDefinition().getColumnDefinition().size()];
			PipedInputStream in = new PipedInputStream(PIPESIZE);
			PipedOutputStream out = new PipedOutputStream(in);
			String encoding = getDefinition().getConnection().getEncoding();
			csvPrinter = new CSVPrinter(new BufferedWriter(new OutputStreamWriter(out, encoding), PIPESIZE), CSVFormat.POSTGRESQL_CSV);
			DataStreamer streamer = new DataStreamer(in);
			streamerResult = executor.submit(Context.current().wrap(streamer));
		} catch (Exception e) {
			throw new ComponentRuntimeException(e);
		}
	}

	@Override
	public void populate(IProcessor processor) throws ComponentRuntimeException {
		processor.run();
	}

	public synchronized IPersistence getPersistence() throws ComponentRuntimeException {
		if (persistence == null) {
			persistence = PersistenceManager.getPersistence(getDefinition().getConnection());
			persistence.setPlainNames(getDefinition().isPlain());
			persistence.setBulkSize(getDefinition().getBulkSize());
			persistence.setLogging(getDefinition().isLogging());
		}
		return persistence;
	}

}
