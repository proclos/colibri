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

import com.proclos.etl.core.util.Errors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.proclos.etl.components.config.job.DefaultJobConfigurator;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ExecutionController.SyncModes;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.job.JobManager;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.load.LoadManager;
import com.proclos.etl.core.util.NamingUtil;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * 
 * @author Christian Schwarzinger
 *
 */
public class Default extends Component implements IJob {

	private static final Logger log = LogManager.getLogger(Default.class);

	protected List<IExecutable> executables = new ArrayList<IExecutable>();

	public Default() {
		setConfigurator(new DefaultJobConfigurator());
	}

	public DefaultJobConfigurator getConfigurator() {
		return (DefaultJobConfigurator) super.getConfigurator();
	}

	protected LoadManager getLoadManager() {
		return (LoadManager) getManager(ITypes.Loads);
	}

	protected JobManager getJobManager() {
		return (JobManager) getManager(ITypes.Jobs);
	}

	public void execute() {
		if (isExecutable()) {
			log.debug("Starting job: " + getName());
			Baggage baggage = Baggage.current();
			if (getConfigurator().getLogLevel() != null) {
				baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, getConfigurator().getLogLevel().toString()).build();
			}
			try (Scope scope = baggage.makeCurrent()) {
				// build executions for jobs now, unless we would suffer from config changes during long-running executions
				// by position, as the same job may be there more than once
				Map<Integer, Execution> executionLookup = new HashMap<>();
				for (int i = 0; i < executables.size(); i++) {
					IExecutable e = executables.get(i);
					if (e instanceof IJob) {
						// push Variables top down, except for default context variable values, which may be overwritten anywhere at deeper level.
						Properties subJobEnv = new Properties();
						subJobEnv.putAll(e.getContext().getExternalVariables());
						Properties ownVariables = e.getConfigurator().getOwnVariables();
						for (Object key : ownVariables.keySet()) {
							if (!subJobEnv.containsKey(key))
								subJobEnv.put(key, ownVariables.get(key));
						}
						Execution execution = null;
						subJobEnv.setProperty(NamingUtil.internal("syncMode"), SyncModes.SINGLE.toString());

						execution = Executor.getInstance().createSubExecution(e.getLocator(), subJobEnv, getContext().getState(), getContext());

						executionLookup.put(i, execution);
					}
				}
				// execute all executions / executables in given order
				for (int i = 0; i < executables.size(); i++) {

					int warnings = getContext().getState().getWarnings();
					IExecutable e = executables.get(i);
					if (e instanceof IJob) {
						if (isExecutable()) {
							Execution execution = executionLookup.remove(i);
							execution.execute();
						}
					} else { // execute loads directly in own environment
						if (isExecutable())
							e.execute();
					}
					if (!Execution.goesOnAfterStep(this, warnings))
						break;
				}
				if (!isExecutable()) {
					// free all resources of executions nor executed because some previous execution failed
					for (Execution e : executionLookup.values()) {
						e.abort();
					}
				}
			} catch (Exception e) {
				getContext().fail(log, Errors.describe(e), Errors.internal(e));
			} finally {
				log.debug("Finishing job " + getName() + ".");
			}
		}
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		for (ILoad load : getLoadManager().getAll()) {
			load.test();
		}
		for (IJob job : getJobManager().getAll()) {
			job.test();
		}
	}

	public void init() throws InitializationException {
		super.init();
		try {
			addManager(new LoadManager());
			addManager(new JobManager());
			LinkedList<Locator> locators = getConfigurator().getLocators();

			for (Locator loc : locators) {
				IExecutable e = (IExecutable) getContext().getComponent(loc);
				executables.add(e);
				if (e instanceof IJob) {
					getJobManager().add(e);
				} else if (e instanceof ILoad) {
					getLoadManager().add(e);
				}
			}
		} catch (Exception e) {
			throw new InitializationException(e);
		}

	}

	@Override
	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	public boolean isParallel() {
		return false;
	}

	@Override
	public boolean isExternal() {
		return false;
	}

}
