package com.proclos.etl.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;

import org.junit.jupiter.api.Test;

/**
 * ETL scripts get Groovy's modules one by one instead of groovy-all (maintenance-cleanup.md 19): what the scripts of dev
 * and stage use runs through the JSR-223 engine as in an ETL job, and a module left out is really gone.
 */
class GroovyModulesTest {

	private static Object eval(String script) throws Exception {
		ScriptEngine engine = new ScriptEngineManager().getEngineByName("groovy");
		assertNotNull(engine, "groovy-jsr223 missing");
		return engine.eval(script);
	}

	@Test
	void jsonAsTheJobScriptsUseIt() throws Exception {
		assertEquals("{\"system\":101,\"ok\":true}", eval("""
				import groovy.json.*
				def parsed = new JsonSlurper().parseText('{"system": 101}')
				JsonOutput.toJson([system: parsed.system, ok: true])
				"""));
	}

	@Test
	void dateExtensions() throws Exception {
		// groovy-dateutil: Date.format; groovy-datetime: arithmetic on java.time
		assertEquals("2026-11-25", eval("Date.parse('yyyy-MM-dd', '2026-11-25').format('yyyy-MM-dd')"));
		assertEquals("2026-11-26", eval("(java.time.LocalDate.of(2026, 11, 25) + 1).toString()"));
	}

	@Test
	void keptModulesLoad() throws Exception {
		assertEquals("1", eval("new groovy.xml.XmlSlurper().parseText('<a>1</a>').text()"));
		assertEquals("Hi x", eval("new groovy.text.SimpleTemplateEngine().createTemplate('Hi ${n}').make([n: 'x']).toString()"));
		assertNotNull(eval("groovy.sql.Sql"));
	}

	@Test
	void desktopModulesAreGone() {
		assertThrows(Exception.class, () -> eval("new groovy.swing.SwingBuilder()"));
	}
}
