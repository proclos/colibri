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

package com.proclos.etl.components.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.codehaus.groovy.control.CompilerConfiguration;
import org.codehaus.groovy.control.customizers.ASTTransformationCustomizer;
import org.codehaus.groovy.runtime.InvokerHelper;

import com.proclos.etl.core.util.LookupCachingClassLoader;

import groovy.lang.Binding;
import groovy.lang.GroovyShell;
import groovy.lang.Script;
import groovy.transform.ThreadInterrupt;

/**
 * Compiles the Groovy scripts of functions and jobs once per script text and hands out a new script instance (with
 * its own binding) per call. Every copy of a function compiled its script before (five copies per run of a parallel
 * transform), a job on every run (a Groovy job in a loop).
 * <p>
 * Compiled with the {@code ThreadInterrupt} transformation (a stop request interrupts the script) and
 * {@link GroovySecurity}'s customizer, below the {@link LookupCachingClassLoader} of the thread's context loader. The
 * cache keeps the 1,000 most recently used texts (a script holding a variable such as an invoice number is a new text
 * per loop iteration); an entry compiled below another context loader (a dev mode restart) is compiled again.
 */
public final class GroovyScripts {

	private static final int MAX_COMPILED_SCRIPTS = 1000;

	private record Compiled(ClassLoader parent, Class<? extends Script> scriptClass) {
	}

	private static final Map<String, Compiled> compiledScripts = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Compiled> eldest) {
			return size() > MAX_COMPILED_SCRIPTS;
		}
	});

	private GroovyScripts() {
	}

	/** A new instance of the script, compiled once per text. */
	public static Script create(String script) {
		GroovyOlapExtensions.register();
		ClassLoader parent = LookupCachingClassLoader.forContext();
		Compiled compiled = compiledScripts.get(script);
		if (compiled != null && compiled.parent() == parent) {
			return InvokerHelper.createScript(compiled.scriptClass(), new Binding());
		}
		CompilerConfiguration configuration = new CompilerConfiguration();
		configuration.addCompilationCustomizers(new ASTTransformationCustomizer(ThreadInterrupt.class), GroovySecurity.getSecureCustomizer());
		Script result = new GroovyShell(parent, configuration).parse(script);
		compiledScripts.put(script, new Compiled(parent, result.getClass()));
		return result;
	}
}
