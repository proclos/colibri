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

package com.proclos.etl.core.scriptapi;

import com.proclos.etl.core.util.Errors;

import java.util.HashMap;
import java.util.Map;

import javax.script.Bindings;
import javax.script.CompiledScript;
import javax.script.ScriptEngine;
import javax.script.ScriptException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.IComponent;
import com.proclos.etl.core.component.ComponentRuntimeException;

public class ScriptExecutor {

	public static final String GROOVY = "groovy";

	private ScriptEngine engine;
	private String script;
	private Bindings bindings = null;
	private Map<String, IScriptAPI> apis;
	private Map<String, Object> apiProperties = new HashMap<String, Object>();
	private CompiledScript compiledScript = null;

	private static Logger log = LogManager.getLogger(ScriptExecutor.class);

	public ScriptExecutor(IComponent component, String script, String engineName) throws ConfigurationException {
		this.script = script;
		apis = APIExtender.getInstance().getAPIExtensions(component);
		engine = ScriptManager.getInstance().getEngine(engineName);
		if (engine == null) {
			throw new ConfigurationException("No script engine " + engineName + " on this server");
		}
		bindings = engine.createBindings();
		bindings.put("LOG", log);
		for (IScriptAPI api : apis.values()) {
			api.setProperties(apiProperties);
			bindings.put(api.getExtensionPoint(), api);
			String[] defaultImports = api.getDefaultImports();
			for (String defaultImport : defaultImports) {
				if (!defaultImport.isEmpty()) {
					String importsStr = "";
					if (GROOVY.equals(engineName))
						importsStr = "import " + defaultImport + ";" + System.getProperty("line.separator");
					this.script = importsStr + this.script;
				}
			}
		}
	}

	public Bindings getBindings() {
		return bindings;
	}

	public Object execute() throws ComponentRuntimeException {
		try {
			try {
				if (compiledScript == null) {
					compiledScript = ScriptManager.getInstance().getCompiledScript(engine, script);
				}
			} catch (ScriptException e) {
				throw new ComponentRuntimeException("Error while compiling the script:" + Errors.describe(e), e);
			}

			return compiledScript.eval(bindings);
		} catch (ScriptException e) {
			throw new ComponentRuntimeException(e);
		}
	}

	public void close() {
		for (IScriptAPI api : apis.values()) {
			api.close();
		}
		apis.clear();
		bindings.clear();
		engine = null;
		script = null;
	}

}
