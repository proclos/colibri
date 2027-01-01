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

package com.proclos.etl.components.job;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.common.ExternalRunner;
import com.proclos.etl.components.config.job.ExternalJobConfigurator;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.job.IJob;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

public class ExternalJob extends Component implements IJob {

	private static final Logger log = LogManager.getLogger(ExternalJob.class);

	public ExternalJob() {
		setConfigurator(new ExternalJobConfigurator());
	}

	public ExternalJobConfigurator getConfigurator() {
		return (ExternalJobConfigurator) super.getConfigurator();
	}

	private Locator getExternalLocator() {
		return getConfigurator().getLocators().get(0);
	}

	public void init() throws InitializationException {
		super.init();
		try {
			Locator externalLocator = getExternalLocator();
			if (externalLocator.toString().equals(getLocator().toString()))
				throw new ConfigurationException("External job " + getName() + " must not reference to itself.");
		} catch (ConfigurationException e) {
			throw new InitializationException(e);
		}
	}

	@Override
	public void execute() {
		if (getContext().isExecutable()) {
			Baggage baggage = Baggage.current();
			if (getConfigurator().getLogLevel() != null) {
				baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, getConfigurator().getLogLevel().toString()).build();
			}
			try (Scope _ = baggage.makeCurrent()) {
				ExternalRunner runner = new ExternalRunner(getExternalLocator(), getContext());
				log.info("External job " + getLocator().getName() + " switches to project " + getExternalLocator().getRootName());
				Execution execution = runner.getExecution(getConfigurator().getExternalVariables(), getConfigurator().getOwnVariables());
				execution.execute();
			} catch (Exception e) {
				getContext().fail(log, "Error executing external job " + getName() + ": " + e.getMessage(), e);
			} finally {
			}
		}
	}

	@Override
	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	@Override
	public boolean isParallel() {
		return false;
	}

	@Override
	public boolean isExternal() {
		return true;
	}

}
