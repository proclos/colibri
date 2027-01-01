package com.proclos.etl.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.Properties;

import org.jdom2.Element;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.CreationException;
import com.proclos.etl.core.context.IContext;

/**
 * The built-in variables currentYear, currentMonth and currentDay are there whether the project declares them or not,
 * for a run as for a check of a component (a Count extract's start ${currentYear} failed the check as "not a valid
 * value for 'integer'", 2026-12-15); a value of the context wins.
 */
class BuiltInVariablesTest {

	private static IContext context(String name, Properties variables) {
		return (IContext) Proxy.newProxyInstance(IContext.class.getClassLoader(), new Class<?>[] { IContext.class }, (proxy, method, args) -> switch (method.getName()) {
		case "getVariables" -> variables;
		case "getName" -> name;
		default -> throw new UnsupportedOperationException(method.getName());
		});
	}

	private static String resolve(String text, IContext context) throws CreationException {
		Element start = new Element("start").setText(text);
		return new ConfigResolver().resolve(new Element("extract").addContent(start), context).getChildText("start");
	}

	@Test
	void calendar() {
		Properties p = DefaultVariables.calendar(LocalDate.of(2027, 3, 4));
		assertEquals("2027", p.getProperty("currentYear"));
		assertEquals("03", p.getProperty("currentMonth"));
		assertEquals("04", p.getProperty("currentDay"));
	}

	@Test
	void undeclaredInACheck() throws Exception {
		Properties today = DefaultVariables.getInstance().getDefaults();
		assertEquals(today.getProperty("currentMonth"), resolve("${currentMonth}", context(IContext.defaultName, new Properties())));
	}

	@Test
	void undeclaredInARun() throws Exception {
		Properties today = DefaultVariables.getInstance().getDefaults();
		assertEquals(today.getProperty("currentYear") + "-" + today.getProperty("currentDay"),
				resolve("${currentYear}-${currentDay}", context("run", new Properties())));
	}

	@Test
	void declaredEmptyTakesTheCalendar() throws Exception {
		Properties vars = new Properties();
		vars.setProperty("currentYear", "");
		assertEquals(DefaultVariables.getInstance().getDefaults().getProperty("currentYear"), resolve("${currentYear}", context("run", vars)));
	}

	@Test
	void callerWins() throws Exception {
		Properties vars = new Properties();
		vars.setProperty("currentYear", "2019");
		assertEquals("2019", resolve("${currentYear}", context("run", vars)));
	}

	@Test
	void otherVariablesStillRequiredInARun() {
		assertThrows(CreationException.class, () -> resolve("${unknown}", context("run", new Properties())));
	}
}
