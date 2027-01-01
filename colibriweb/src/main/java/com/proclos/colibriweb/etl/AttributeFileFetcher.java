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

package com.proclos.colibriweb.etl;

import com.proclos.etl.core.util.Errors;

import java.io.InputStream;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.colibriweb.entity.ExportException;
import com.proclos.colibriweb.entity.etl.ExecutionInfo;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionController.SyncModes;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.execution.StreamManager;
import com.proclos.etl.core.util.NamingUtil;

import io.smallrye.config.SmallRyeConfig;

public class AttributeFileFetcher {

	private static final Logger log = LogManager.getLogger(AttributeFileFetcher.class);
	private static AtomicLong counter = new AtomicLong(0);

	private Properties globals;
	private ColibriUser user;
	private String locator;

	public AttributeFileFetcher(Properties globals, ColibriUser user) {
		this.globals = globals;
		this.user = user;
		SmallRyeConfig config = org.eclipse.microprofile.config.ConfigProvider.getConfig().unwrap(SmallRyeConfig.class);
		Optional<String> reportLocator = config.getOptionalValue("colibri.report.locator", String.class);
		if (reportLocator.isPresent()) {
			this.locator = reportLocator.get();
		} else {
			this.locator = "Reports.jobs.Report";
		}
	}

	private void doExecute(Locator loc, Properties vars) throws ExportException {
		ExecutionInfo state = null;
		Execution e = null;
		try {
			vars.put(NamingUtil.internal("syncMode"), SyncModes.PARALLEL.toString()); // ensure parallel execution - no wait
			e = Executor.getInstance().createExecution(loc, vars, null, user.getUsername());
			Executor.getInstance().addExecution(e);
			Executor.getInstance().runExecution(e.getKey());
			state = (ExecutionInfo) Executor.getInstance().getExecutionState(e.getKey(), 30);
			if (state == null || state.getErrors() > 0) {
				throw new ExportException("Failed to execute " + loc.toString() + ": " + (state != null ? state.getFirstErrorMessage() : "Timeout"));
			}
		} catch (Exception ex) {
			throw new ExportException("Failed to execute " + loc.toString() + ": " + ex.getMessage());
		} finally {
			try {
				if (state == null && e != null) {
					state = (ExecutionInfo) Executor.getInstance().forceStop(e.getKey());
				}
				if (state != null) { // do delayed cleanup of StateInfo and remove it from persistence
					state.doCleanUp();
					StateManager.getInstance().remove(state);
				}
			} catch (Exception ex1) {
				log.warn("Failed to cleanup Data Execution Processor: " + Errors.describe(ex1), Errors.internal(ex1));
			}
		}
	}

	public InputStream fetch(String elementName, String reportName) throws ExportException {
		String pipeId = Long.toString(counter.incrementAndGet());
		Properties properties = new Properties();
		properties.setProperty("ReportElementName", elementName);
		properties.setProperty("ReportNumber", reportName);
		properties.setProperty("ReportPipe", pipeId);
		properties.putAll(globals);

		InputStream result = StreamManager.getInstance().getConsumerStream(pipeId);

		try {
			doExecute(Locator.parse(locator), properties);
		} catch (ExportException e) {
			try {
				result.close();
			} catch (Exception e1) {
				log.warn("Failed to close stream: " + e1.getMessage());
			}
			throw e;
		}
		return result;
	}

}
