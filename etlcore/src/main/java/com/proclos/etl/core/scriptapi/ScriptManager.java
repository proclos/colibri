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

package com.proclos.etl.core.scriptapi;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.script.Compilable;
import javax.script.CompiledScript;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.util.LookupCachingClassLoader;

/**
 * @author khaddadin
 *
 */
public class ScriptManager {

	// Used from parallel execution threads (filter scripts of extracts running side by side): the instance is created
	// once, the engines are kept in a concurrent map, the compiled scripts in a synchronized LRU map.
	private static final ScriptManager manager = new ScriptManager();
	private final Map<String, CompiledScript> csm;
	private final ConcurrentHashMap<String, ScriptEngine> engines = new ConcurrentHashMap<>();
	private static Logger log = LogManager.getLogger(ScriptManager.class);

	private ScriptManager() {
		csm = Collections.synchronizedMap(new LinkedHashMap<String, CompiledScript>() {

			private static final long serialVersionUID = 1L;

			protected boolean removeEldestEntry(Map.Entry<String, CompiledScript> eldest) {
				return size() > Settings.getInstance().getCompiledScriptMaxCache();
			}
		});
	}

	public static ScriptManager getInstance() {
		return manager;
	}

	/** The engine of that name, created once; null if there is none. */
	public ScriptEngine getEngine(String enginename) {
		return engines.computeIfAbsent(enginename, name -> {
			// The Groovy engine takes the context class loader as its compiler's parent when it is created; the caching
			// loader spares the compiler the slow misses of the packaged application's class loader.
			try {
				return LookupCachingClassLoader.callWithContext(() -> {
					ScriptEngineManager factory = new ScriptEngineManager();
					log.debug("Script factory " + name + ": " + factory.hashCode());
					return factory.getEngineByName(name);
				});
			} catch (Exception e) {
				throw new IllegalStateException("Script engine " + name + " could not be created", e);
			}
		});
	}

	/**
	 * The compiled script, compiled once per engine and text. Two threads asking for the same new script may both
	 * compile it; both results are equivalent and the later one stays.
	 */
	public CompiledScript getCompiledScript(ScriptEngine engine, String script) throws ScriptException {
		String key = "E: " + engine.getFactory().getEngineName() + "S: " + script;
		CompiledScript compiledScript = csm.get(key);
		if (compiledScript == null) {
			compiledScript = ((Compilable) engine).compile(script);
			csm.put(key, compiledScript);
		}
		return compiledScript;
	}

	public void close() {
		csm.clear();
		engines.clear();
	}

}
