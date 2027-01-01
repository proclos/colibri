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

package com.proclos.etl.components.connection;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.io.UnsupportedEncodingException;
import java.net.SocketAddress;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.graylog2.syslog4j.SyslogBackLogHandlerIF;
import org.graylog2.syslog4j.SyslogIF;
import org.graylog2.syslog4j.SyslogRuntimeException;
import org.graylog2.syslog4j.impl.net.tcp.TCPNetSyslogConfig;
import org.graylog2.syslog4j.server.SyslogServerSessionlessEventHandlerIF;
import org.graylog2.syslog4j.server.SyslogServerEventIF;
import org.graylog2.syslog4j.server.SyslogServerIF;
import org.graylog2.syslog4j.server.impl.net.tcp.TCPNetSyslogServerConfig;
import org.graylog2.syslog4j.util.SyslogUtility;

import com.proclos.etl.core.aliases.IAliasMap;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.connection.Connection;
import com.proclos.etl.core.connection.IStreamReadable;
import com.proclos.etl.core.connection.IStreamWritable;
import com.proclos.etl.core.connection.MetadataCriteria;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.node.Column;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.source.processor.IProcessor.Facets;
import com.proclos.etl.core.source.processor.Processor;
import com.proclos.etl.core.util.Recoder;
import com.proclos.etl.core.writer.IWriter;

import de.siegmar.fastcsv.reader.CloseableIterator;
import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvReader.CsvReaderBuilder;
import de.siegmar.fastcsv.reader.CsvRecord;
import de.siegmar.fastcsv.reader.CsvRecordHandler;
import io.opentelemetry.context.Context;

/**
 * 
 * @author Christian Schwarzinger License: GPLv2
 */

public class SyslogConnection extends Connection implements IStreamWritable, IStreamReadable {

	protected class StreamProcessor extends Processor {

		private Row row;
		private Row staticColumns;
		private CsvReader<CsvRecord> reader;
		private CloseableIterator<CsvRecord> readerIterator;
		private Recoder recoder = new Recoder();
		private SimpleDateFormat dateFormat = new SimpleDateFormat("EEE MMM dd HH:mm:ss z yyyy");
		private ExecutorService executor = Executor.getIoPool();
		private long timeout;

		public StreamProcessor(InputStream stream, Row staticColumns, long timeout) throws ComponentRuntimeException {
			this.reader = getReader(stream);
			this.readerIterator = this.reader.iterator();
			this.staticColumns = staticColumns;
			this.timeout = timeout;
		}

		private CsvReader<CsvRecord> getReader(InputStream stream) throws ComponentRuntimeException {
			CsvReader<CsvRecord> reader;
			try {
				char sep = delimiter.toCharArray()[0];
				if (delimiter.equals("\\t"))
					sep = '\t';
				String readingQuote = quote;
				if (quote.equals(""))
					readingQuote = " ";
				CsvRecordHandler handler = CsvRecordHandler.builder().maxFields(16_384).maxFieldSize(16_777_216).build();
				CsvReaderBuilder builder = CsvReader.builder().fieldSeparator(sep).quoteCharacter(readingQuote.toCharArray()[0]).allowExtraFields(true)
						.allowMissingFields(true);
				reader = builder.build(handler, new InputStreamReader(stream));
			} catch (Exception e) {
				throw new ComponentRuntimeException("Failed to read csv data from stream " + getName() + ": " + Errors.describe(e), e);
			}
			return reader;
		}

		private List<String> readNextWithTimeout(long timeout) {
			Callable<List<String>> readTask = new Callable<List<String>>() {
				@Override
				public List<String> call() throws Exception {
					return readerIterator.hasNext() ? readerIterator.next().getFields() : null;
				}
			};
			Future<List<String>> future = executor.submit(Context.current().wrap(readTask));
			try {
				return future.get(timeout, TimeUnit.SECONDS);
			} catch (Exception e) {
				return null;
			}
		}

		protected boolean fillRow(Row row) throws Exception {
			List<String> line = null;
			if (timeout == 0) {
				line = readerIterator.hasNext() ? readerIterator.next().getFields() : null;
			} else {
				line = readNextWithTimeout(timeout);
			}
			if (line == null || line.size() == staticColumns.size()) {
				try {
					if (timeout == 0)
						reader.close();
				} catch (Exception e) {
					// closing is best effort
				}
				;
				return false;
			}
			if (line.size() > 0) {
				for (int i = 0; i < line.size(); i++) {
					String value = recoder.recode(line.get(i));
					if (i < row.size()) {
						IColumn c = row.getColumn(i);
						if (c.getValueType().equals(Date.class))
							c.setValue(dateFormat.parse(value));
						else
							c.setValue(value);
					}
				}
				for (int i = Math.min(row.size(), line.size()); i < row.size(); i++) {
					row.getColumn(i).setValue(null);
				}
			}
			return true;
		}

		protected Row getRow() {
			return row;
		}

		@Override
		protected void init() throws ComponentRuntimeException {
			this.row = new Row();
			row.addColumns(staticColumns);
		}

		@Override
		protected void cleanUp() {
		}
	}

	protected class BacklogHandler implements SyslogBackLogHandlerIF {

		private String errorMessage;

		@Override
		public void initialize() throws SyslogRuntimeException {

		}

		@Override
		public void down(SyslogIF syslog, String reason) {
			log(syslog, SyslogIF.LEVEL_ERROR, "Syslog server is down", reason);
		}

		@Override
		public void up(SyslogIF syslog) {
		}

		@Override
		public void log(SyslogIF syslog, int level, String message, String reason) throws SyslogRuntimeException {
			if (level <= SyslogIF.LEVEL_ERROR) {
				errorMessage = message + ": " + reason;
			}

		}

		public boolean hasError() {
			return errorMessage != null;
		}

		public String getErrorMessage() {
			return errorMessage;
		}

	}

	protected class SyslogWriter implements IWriter {
		private int lines;
		private SyslogIF client;
		private BacklogHandler handler;

		public SyslogWriter(SyslogIF client, BacklogHandler handler) throws Exception {
			this.client = client;
			this.handler = handler;
		}

		public int getLinesOut() {
			return lines;
		}

		public void write(IProcessor rows) throws ComponentRuntimeException {
			Row row = rows.next();
			while (row != null) {
				List<String> values = row.getColumnValues();
				StringBuffer buf = new StringBuffer();
				for (int i = 0; i < values.size() - 1; i++) {
					buf.append(quote + values.get(i) + quote + delimiter);
				}
				buf.append(quote + values.get(values.size() - 1) + quote);
				// fix for problem in special character encoding.
				try {
					int padding = buf.toString().getBytes(getEncoding()).length - buf.length();
					for (int i = 0; i < padding; i++)
						buf.append(" ");
				} catch (UnsupportedEncodingException e) {
					log.warn("Unknown encoding " + getEncoding() + " of syslog connection " + getName() + ": lines not padded");
				}
				client.log(SyslogIF.LEVEL_INFO, buf.toString());
				if (handler.hasError()) {
					throw new ComponentRuntimeException(handler.getErrorMessage());
				}
				lines++;
				row = rows.next();
			}
			log.info(lines + " written to syslog.");
			client.info("");
			client.flush();
			client.shutdown();
		}

	}

	protected class MySyslogEventHandler implements SyslogServerSessionlessEventHandlerIF {
		private static final long serialVersionUID = 3372362811689210674L;
		protected PrintStream stream = null;

		public MySyslogEventHandler(PrintStream stream) {
			this.stream = stream;
		}

		private String quote(String s, boolean withDelimiter) {
			StringBuffer buf = new StringBuffer();
			buf.append(quote);
			buf.append(s);
			buf.append(quote);
			if (withDelimiter)
				buf.append(delimiter);
			return buf.toString();
		}

		@Override
		public void initialize(SyslogServerIF syslogServer) {
			// Initialization logic if needed
		}

		@Override
		public void destroy(SyslogServerIF syslogServer) {
			// Cleanup logic if needed
		}

		@Override
		public void exception(SyslogServerIF syslogServer, SocketAddress address, Exception e) {
			log.warn("Reading from syslog connection " + getName() + " failed: " + Errors.describe(e), Errors.internal(e));
		}

		@Override
		public synchronized void event(SyslogServerIF syslogServer, SocketAddress address, SyslogServerEventIF event) {
			String date = (event.getDate() == null ? new Date() : event.getDate()).toString();
			String facility = SyslogUtility.getFacilityString(event.getFacility() << 3);
			String level = SyslogUtility.getLevelString(event.getLevel());
			String host = event.getHost();
			String message = event.getMessage() == null ? "" : event.getMessage().strip(); // a space may follow the last quote
			if (host != null && (message.equals(host) || message.startsWith(host + " "))) { // the library leaves it there
				message = message.substring(host.length()).strip();
			}
			StringBuffer buf = new StringBuffer();
			buf.append(quote(host, true));
			buf.append(quote(facility, true));
			buf.append(quote(date, true));
			buf.append(quote(level, !message.isEmpty())); // an empty message is the end
			buf.append(message);
			// if (message.startsWith(quote) && !message.endsWith(quote))
			// buf.append(quote);
			stream.println(buf.toString());
		}
	}

	SyslogServerIF server;
	private String delimiter = ";";
	private String quote = "\"";
	private PipedInputStream stream;
	private String protocol = "udp";
	private static final Logger log = LogManager.getLogger(SyslogConnection.class);

	@Override
	public void close() {
		if (stream != null) {
			try {
				server.shutdown();
				stream.close();
			} catch (Exception e) {
				log.warn(Errors.describe(e), Errors.internal(e));
			}
		}
	}

	@Override
	public synchronized InputStream open() throws ComponentRuntimeException {
		if (stream == null) {
			try {
				// to consider
				stream = new PipedInputStream();
				PipedOutputStream pipeOut = new PipedOutputStream();
				stream.connect(pipeOut);
				PrintStream logStream = new PrintStream(pipeOut);
				TCPNetSyslogServerConfig config = new TCPNetSyslogServerConfig();
				config.addEventHandler(new MySyslogEventHandler(logStream));
				if (getPort() != null) {
					config.setPort(Integer.parseInt(getPort()));
				} else {
					config.setPort(5556);
				}
				config.setCharSet(getEncoding());
				Class<?> syslogClass = config.getSyslogServerClass();
				server = (SyslogServerIF) syslogClass.getDeclaredConstructor().newInstance();
				server.initialize(protocol, config);
				Thread thread = new Thread(server);
				thread.setName("SyslogServer: " + getName());
				server.setThread(thread);
				thread.start();
				return stream;
			} catch (Exception e) {
				throw new ComponentRuntimeException(Errors.describe(e), e);
			}
		} else
			return stream;
	}

	public synchronized IProcessor getProcessor(IAliasMap map, int size, long timeout) throws ComponentRuntimeException {
		// IAliasMap processorMap = map.clone();
		// shift aliases to make room for logger generated info.
		// processorMap.shift(4);
		// define static colums
		Row staticColumns = new Row();
		Column host = new Column("_host");
		Column facility = new Column("_facility");
		Column date = new Column("_date");
		date.setValueType(Date.class);
		Column level = new Column("_level");
		staticColumns.addColumn(host);
		staticColumns.addColumn(facility);
		staticColumns.addColumn(date);
		staticColumns.addColumn(level);
		IProcessor processor = initProcessor(new StreamProcessor(open(), staticColumns, timeout), Facets.CONNECTION);
		return initProcessor(processor, Facets.CONNECTION);
	}

	public void init() throws InitializationException {
		try {
			super.init();
			delimiter = getConfigurator().getParameter("delimiter", delimiter);
			quote = getConfigurator().getParameter("quote", quote);
		} catch (ConfigurationException e) {
			throw new InitializationException(e);
		}
	}

	@SuppressWarnings("unchecked")
	public IWriter getWriter(boolean append, int bufferSizeInKB) throws ComponentRuntimeException {
		try {
			TCPNetSyslogConfig config = new TCPNetSyslogConfig();
			if (getPort() != null)
				config.setPort(Integer.parseInt(getPort()));
			if (getHost() != null)
				config.setHost(getHost());
			config.setIdent("");
			config.setSendLocalName(true); // part of the format: a reader takes the first word for the host
			config.setFacility(SyslogIF.FACILITY_USER);
			config.setMaxMessageLength(4096);
			config.setTruncateMessage(false);
			config.setCharSet(getEncoding());
			config.setWriteRetries(10);
			config.setThreaded(false); // else lines that can't be sent are lost without an error
			config.getBackLogHandlers().clear();
			BacklogHandler handler = new BacklogHandler();
			config.getBackLogHandlers().add(handler);
			Class<?> syslogClass = config.getSyslogClass();
			SyslogIF client = (SyslogIF) syslogClass.getDeclaredConstructor().newInstance();
			client.initialize(protocol, config);
			IWriter writer = new SyslogWriter(client, handler);
			return writer;
		} catch (Exception e) {
			throw new ComponentRuntimeException(Errors.describe(e), e);
		}
	}

	public void setWritable(boolean isWriteable) {
		// compatibility reasons. Nothing to to
	}

	public IProcessor getMetadata(Properties properties) throws ComponentRuntimeException {
		throw new ComponentRuntimeException("Not implemented in " + this.getClass().getCanonicalName());
	}

	@Override
	public MetadataCriteria[] getMetadataCriterias() {
		return new MetadataCriteria[0];
	}

	@Override
	public boolean isWriteable() {
		return true;
	}
}
