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

import java.util.HashMap;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.components.common.GroovyScripts;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.scriptapi.APIExtender;
import com.proclos.etl.core.scriptapi.IScriptAPI;
import com.proclos.etl.core.scriptapi.ScriptExecutor;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;

/**
 * 
 * @author Andreas Fröhlich
 * 
 */
public class Groovy extends Script {

	private static final Logger log = LogManager.getLogger(Groovy.class);

	protected String getScriptingName() {
		return ScriptExecutor.GROOVY;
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
				for (String script : getScripts()) {
					script = "@groovy.transform.ThreadInterrupt\nimport groovy.transform.ThreadInterrupt\n" + script; // make interruptable
					Map<String, IScriptAPI> apis = APIExtender.getInstance().getAPIExtensions(this);
					try {
						Map<String, Object> bindings = new HashMap<>();
						bindings.put("LOG", log);
						for (IScriptAPI api : apis.values()) {
							bindings.put(api.getExtensionPoint(), api);
							String[] defaultImports = api.getDefaultImports();
							for (String defaultImport : defaultImports) {
								if (!defaultImport.isEmpty()) {
									String importsStr = "import " + defaultImport + ";" + System.getProperty("line.separator");
									script = importsStr + script;
								}
							}
						}
						groovy.lang.Script gcs = GroovyScripts.create(script);
						for (String key : bindings.keySet()) {
							gcs.setProperty(key, bindings.get(key));
						}
						gcs.run();
					} finally { // after an error too: this waits for what the script has started in parallel, whose contexts end with this one's
						for (IScriptAPI api : apis.values()) {
							api.close();
						}
					}
				}
			} catch (Exception e) {
				// @ThreadInterrupt (added above) throws a plain InterruptedException when the job is stopped and
				// escalated to a forced interrupt. That is an intentional, successful stop, not a script failure,
				// so it should not be logged as one.
				if (e instanceof InterruptedException) {
					log.info("Job " + getName() + " was interrupted (stop requested).");
				} else {
					getContext().fail(log, "Unable to execute " + getScriptingName() + " job: " + getMessageText(e), null);
				}
			} finally {
				log.debug("Finishing job " + getName() + ".");
			}
		}
	}
}