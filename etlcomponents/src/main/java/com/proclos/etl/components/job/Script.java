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

import java.util.List;

import com.proclos.etl.components.config.job.ScriptJobConfigurator;
import com.proclos.etl.core.component.Component;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.IManager;
import com.proclos.etl.core.component.InitializationException;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.scriptapi.ScriptExecutor;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

public abstract class Script extends Component implements IJob {

	private static final Logger log = LogManager.getLogger(Script.class);

	public Script() {
		setConfigurator(new ScriptJobConfigurator());
	}

	public ScriptJobConfigurator getConfigurator() {
		return (ScriptJobConfigurator) super.getConfigurator();
	}

	protected abstract String getScriptingName();

	protected String getMessageText(Exception e) {
		Throwable cause = e;
		while (cause.getCause() != null)
			cause = cause.getCause();
		String msg = cause.getMessage();
		if (msg == null)
			return "NULL-Exception";
		else
			return msg.replaceFirst("org.codehaus.groovy.control.MultipleCompilationErrorsException: startup failed:", "");
	}

	protected List<String> getScripts() {
		return getConfigurator().getScripts();
	}

	public void execute() {
		if (isExecutable()) {
			log.debug("Starting job: " + getName());
			Baggage baggage = Baggage.current();
			if (getConfigurator().getLogLevel() != null) {
				baggage = baggage.toBuilder().put(Executor.EXECUTION_LOG_THRESHOLD, getConfigurator().getLogLevel().toString()).build();
			}
			try (Scope scope = baggage.makeCurrent()) {
				// run all defined scripts
				for (String s : getScripts()) {
					ScriptExecutor e = new ScriptExecutor(this, s, getScriptingName());
					e.execute();
					e.close();
				}
			} catch (Exception e) {
				getContext().fail(log, "Unable to execute " + getScriptingName() + " job: " + getMessageText(e), null);
			} finally {
				log.debug("Finishing job " + getName() + ".");
			}
		}
	}

	/*
	 * to be done for scripts public void test() throws RuntimeException { super.test(); }
	 */

	public void init() throws InitializationException {
		super.init();
		try {
			IManager manager = getConfigurator().getDeclaredDependencies();
			for (IComponent c : APIExtender.getInstance().getGuessedDependencies(this, getScripts()).manager.getAll()) {
				manager.add(c);
			}
			addManager(manager);
		} catch (Exception e) {
			throw new InitializationException(e);
		}
	}

	public boolean isExecutable() {
		return getContext().isExecutable();
	}

	public boolean isParallel() {
		return false;
	}

	public boolean isExternal() {
		return false;
	}
}
