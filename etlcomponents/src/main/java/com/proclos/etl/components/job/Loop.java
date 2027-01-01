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

import java.util.Arrays;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.config.job.LoopJobConfigurator;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.context.ContextManager;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.context.IContext.CacheReuse;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.Execution.FailStatus;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.IExecutable;
import com.proclos.etl.core.execution.ParallelExecutor;
import com.proclos.etl.core.execution.ExecutionController.SyncModes;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.node.IColumn;
import com.proclos.etl.core.node.Row;
import com.proclos.etl.core.source.ISource;
import com.proclos.etl.core.source.SourceManager;
import com.proclos.etl.core.source.processor.IProcessor;
import com.proclos.etl.core.util.NamingUtil;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

/**
 * 
 * @author Kais Haddadin.
 *
 */
public class Loop extends Default implements IJob {

	private static final Logger log = LogManager.getLogger(Loop.class);
	private ISource loopsource;
	private int bulkSize = 0;

	public Loop() {
		setConfigurator(new LoopJobConfigurator());
	}

	public LoopJobConfigurator getConfigurator() {
		return (LoopJobConfigurator) super.getConfigurator();
	}

	public void execute() {
		if (isExecutable()) {
			ParallelExecutor executor = new ParallelExecutor(getContext(), FailStatus.of(this) == FailStatus.NONE);
			Baggage baggage = Baggage.current();
			if (getConfigurator().getLogLevel() != null) {
				baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, getConfigurator().getLogLevel().toString()).build();
			}
			try (Scope scope = baggage.makeCurrent()) {
				IProcessor loopprocessor = loopsource.getProcessor();
				Row row = loopprocessor.next();
				if (row == null) {
					log.info("The source " + loopsource.getName() + " is empty.");
					return;
				}
				for (int i = 0; i < row.getColumns().size(); i++) {
					IColumn col = row.getColumn(i);
					String var = col.getName();
					if (!getContext().getVariables().containsKey(var)) {
						throw new ComponentRuntimeException("Source contains column " + var + "  that does not have a corresponding variable.");
					}
					if (getContext().getExternalVariables().containsKey(var)) {
						log.warn("Context variable " + var + " with value " + getContext().getExternalVariables().getProperty(var)
								+ " will be ignored. It can not be used in the job loop because it is given by the loop source.");
					}
				}

				Properties jobEnv = new Properties();

				while (row != null) {
					int colNum = row.getColumnNames().size();
					for (int i = 0; i < colNum; i++) {
						IColumn col = row.getColumn(i);
						String var = col.getName();
						String varValue = col.getValueAsString();
						jobEnv.put(var, varValue);
					}

					// first run all executables
					IExecutable e = executables.get(0);
					e.getContext().addVariables(jobEnv); // only loop variables have to be added
					int warnings = getContext().getState().getWarnings();
					if (getConfigurator().isParallel(e) || e instanceof IJob) {
						if (isExecutable()) {
							// push Variables top down, except for default context variable values, which may be overwritten anywhere at deeper level.
							Properties subJobEnv = new Properties();
							subJobEnv.putAll(e.getContext().getExternalVariables());
							Properties ownVariables = e.getConfigurator().getOwnVariables();
							for (Object key : ownVariables.keySet()) {
								if (!subJobEnv.containsKey(key))
									subJobEnv.put(key, ownVariables.get(key));
							}
							if (!getConfigurator().enableCrossContextCaching()) {
								subJobEnv.setProperty(NamingUtil.internal("cacheReuse"), CacheReuse.NONE.toString()); // no cache reuse on loops by default
							}
							if (!getConfigurator().isParallel(e)) {
								subJobEnv.setProperty(NamingUtil.internal("syncMode"), SyncModes.SINGLE.toString());
								Execution execution = Executor.getInstance().createSubExecution(e.getLocator(), subJobEnv, getContext().getState(),
										getContext());
								execution.execute();
							} else {
								executor.waitFor(bulkSize - 1); // wait until there is at least one free place for execution in parallel bulk
								subJobEnv.setProperty(NamingUtil.internal("syncMode"), SyncModes.PARALLEL.toString());
								Execution execution = Executor.getInstance().createExecution(e.getLocator(), subJobEnv, getContext(),
										getContext().getState().getUserName());
								executor.execute(Arrays.asList(execution));
							}
						}
					} else { // execute loads directly in own environment
						e.getContext().getState().logSettings("Loop variables", jobEnv, false); // Logging changed variables is done for subjob automatically
						IContext context = ContextManager.getInstance().provide(e.getContext(), getLocator().getRootName(), e.getContext().getState());
						if (!getConfigurator().enableCrossContextCaching()) {
							context.getParameter().setProperty(NamingUtil.internal("cacheReuse"), CacheReuse.NONE.toString()); // no cache reuse on loops by default
						}
						e = (IExecutable) context.getComponent(e.getLocator());
						if (isExecutable())
							e.execute();
						context.clear();
					}

					if (!Execution.goesOnAfterStep(this, warnings))
						break;
					row = loopprocessor.next();
				}

			} catch (Exception e) {
				getContext().fail(log, Errors.describe(e), e);
			} finally {
				executor.shutdown();
				log.debug("Finishing job " + getName() + ".");
			}
		}
	}

	public void test() throws ComponentRuntimeException {
		super.test();
		loopsource.test();
	}

	public void init() throws InitializationException {
		super.init();
		try {
			if (executables.size() != 1) {
				throw new InitializationException("Only one Job or one Load can be used in Loop Job.");
			}
			addManager(new SourceManager());
			loopsource = getConfigurator().getLoopSource();
			getManager(ITypes.Sources).add(loopsource);
			bulkSize = getConfigurator().getBulkSize();
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

}
