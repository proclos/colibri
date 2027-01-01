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

package com.proclos.etl.components;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.message.Message;
import org.apache.logging.log4j.message.MessageFactory;
import org.apache.logging.log4j.simple.SimpleLogger;
import org.apache.logging.log4j.spi.ExtendedLogger;
import org.apache.logging.log4j.spi.LoggerContext;
import org.apache.logging.log4j.spi.LoggerContextFactory;
import org.apache.logging.log4j.spi.Provider;
import org.apache.logging.log4j.util.PropertiesUtil;

import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;

import io.opentelemetry.api.baggage.Baggage;

/**
 * The log of the runs in the tests. It counts errors and warnings for the run they belong to, and an error fails it, as
 * colibri's ExecutionLogRecordExporter does. {@link #counting} switches that off (plan etl-audit.md, E1).
 */
public final class ExecutionLog {

	private static final Map<Long, List<String>> LINES = new ConcurrentHashMap<>();

	/** Off for tests of the engine's own decision: then only what calls fail ends a run as failed. */
	static volatile boolean counting = true;

	private ExecutionLog() {
	}

	/** The messages of a run from INFO on, each with its level in front. */
	static List<String> of(long execution) {
		return LINES.getOrDefault(execution, List.of());
	}

	private static void add(Level level, String text) {
		String id = Baggage.current().getEntryValue(Executor.EXECUTION_ID);
		if (id == null) {
			return; // not from a run
		}
		long execution = Long.parseLong(id);
		LINES.computeIfAbsent(execution, k -> new CopyOnWriteArrayList<>()).add(level + " " + text);
		if (!counting || !level.isMoreSpecificThan(Level.WARN)) {
			return;
		}
		try {
			ExecutionState state = Executor.getInstance().getExecutionState(execution, false);
			if (level.isMoreSpecificThan(Level.ERROR)) {
				state.addErrors(1);
				if (Baggage.current().getEntryValue(Executor.FAILURE_HANDLED) == null) {
					state.setFailed(true);
				}
				if (state.getFirstErrorMessage() == null || state.getFirstErrorMessage().isBlank()) {
					state.setFirstErrorMessage(text);
				}
			} else {
				state.addWarnings(1);
			}
		} catch (ExecutionException e) {
			// logged after the end of its run: nothing left to count for
		}
	}

	private static final class RunLogger extends SimpleLogger {

		private static final long serialVersionUID = 1L;

		RunLogger(String name, MessageFactory factory) {
			super(name, Level.INFO, true, true, false, false, "", factory, new PropertiesUtil("no-log4j.properties"), System.err);
		}

		@Override
		public void logMessage(String fqcn, Level level, Marker marker, Message message, Throwable throwable) {
			add(level, message.getFormattedMessage());
		}
	}

	private static final class RunContext implements LoggerContext {

		private final Map<String, ExtendedLogger> loggers = new ConcurrentHashMap<>();

		@Override
		public Object getExternalContext() {
			return null;
		}

		@Override
		public ExtendedLogger getLogger(String name) {
			return getLogger(name, null);
		}

		@Override
		public ExtendedLogger getLogger(String name, MessageFactory factory) {
			return loggers.computeIfAbsent(name, n -> new RunLogger(n, factory));
		}

		@Override
		public boolean hasLogger(String name) {
			return loggers.containsKey(name);
		}

		@Override
		public boolean hasLogger(String name, MessageFactory factory) {
			return hasLogger(name);
		}

		@Override
		public boolean hasLogger(String name, Class<? extends MessageFactory> factory) {
			return hasLogger(name);
		}
	}

	public static final class Factory implements LoggerContextFactory {

		private static final LoggerContext CONTEXT = new RunContext();

		@Override
		public LoggerContext getContext(String fqcn, ClassLoader loader, Object external, boolean current) {
			return CONTEXT;
		}

		@Override
		public LoggerContext getContext(String fqcn, ClassLoader loader, Object external, boolean current, URI location, String name) {
			return CONTEXT;
		}

		@Override
		public void removeContext(LoggerContext context) {
			// there is only this one
		}
	}

	/** Found by Log4j through META-INF/services. */
	public static final class TestProvider extends Provider {

		public TestProvider() {
			super(100, CURRENT_VERSION, Factory.class);
		}
	}
}
