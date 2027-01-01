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

package com.proclos.etl.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;

import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionException;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes.Codes;

import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvRecord;

/**
 * An ETL project from XML, run by the real engine without the application: the registry and the XSDs are colibri's, the
 * engine's own tables are in H2 (test resource connections.xml). Every test takes a project of its own name.
 */
public final class TestProject {

	private static final Path DATA = Path.of("etl-tests").toAbsolutePath(); // below target, surefire's working directory
	private static final long TIMEOUT_SECONDS = 60;
	private static final List<String> GROUPS = List.of("connections", "extracts", "transforms", "loads", "jobs");
	private static boolean started = false;

	private final String name;

	/** @param components each component's XML ({@code <extract …>}, {@code <load …>}), {@code <variable>} included, in any order */
	public TestProject(String name, String... components) throws Exception {
		start();
		this.name = name;
		Element project = new Element("project").setAttribute("name", name);
		project.addContent(new Element("variables"));
		GROUPS.forEach(g -> project.addContent(new Element(g)));
		for (String xml : components) {
			Element component = new SAXBuilder().build(new StringReader(xml)).detachRootElement();
			Element group = project.getChild(component.getName() + "s");
			assertTrue(group != null, "not a component: " + xml);
			group.addContent(component);
		}
		ConfigManager.getInstance().add(Locator.parse(name), project);
	}

	private static synchronized void start() throws IOException {
		if (started) {
			return;
		}
		Files.createDirectories(DATA);
		Settings.initDirectories(DATA.toString(), DATA.toString(), null);
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return ""; // InternalConnectionManager takes no null
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				return defaultValue;
			}
		});
		started = true;
	}

	/** An extract of constant rows; the first one holds the columns' names, values are separated by "|". */
	public static String table(String name, String... rows) {
		StringBuilder xml = new StringBuilder("<extract name=\"" + name + "\" type=\"ConstantTable\"><data>");
		for (int i = 0; i < rows.length; i++) {
			String tag = i == 0 ? "header" : "row";
			xml.append("<" + tag + ">");
			for (String value : rows[i].split("\\|", -1)) {
				xml.append("<value>").append(value.replace("&", "&amp;").replace("<", "&lt;")).append("</value>");
			}
			xml.append("</" + tag + ">");
		}
		return xml.append("</data></extract>").toString();
	}

	/** A connection to an H2 database in memory that lives as long as the tests. */
	public static String h2(String name, String database) {
		return "<connection name=\"" + name + "\" type=\"H2Memory\"><database>" + database + ";DB_CLOSE_DELAY=-1</database><mode>Memory</mode></connection>";
	}

	/** Writes a file into the data directory; the path a file connection takes. */
	public static String file(String path, String content) throws IOException {
		start();
		Path file = DATA.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content, StandardCharsets.UTF_8);
		return path;
	}

	/** Reads a file of the data directory. */
	public static String read(String path) throws IOException {
		return Files.readString(DATA.resolve(path), StandardCharsets.UTF_8);
	}

	/** The rows of an extract or transform, each as its values joined with "|", the columns' names first. */
	public List<String> rows(String component) throws Exception {
		ExecutionState state = succeeded(component, execute(component, true, Map.of()));
		List<String> result = new ArrayList<>();
		try (CsvReader<CsvRecord> csv = CsvReader.builder().fieldSeparator(';').ofCsvRecord(state.getData())) {
			csv.forEach(r -> result.add(String.join("|", r.getFields())));
		}
		return result;
	}

	/** Checks columns and rows of an extract or transform, in their order. */
	public void assertRows(String component, String... expected) throws Exception {
		assertEquals(String.join("\n", expected), String.join("\n", rows(component)), component);
	}

	/** The warnings of an extract, transform, load or job that ends without errors. */
	public List<String> warnings(String component) throws Exception {
		boolean data = !component.startsWith("loads.") && !component.startsWith("jobs.");
		ExecutionState state = succeeded(component, execute(component, data, Map.of()));
		return ExecutionLog.of(state.getId()).stream().filter(l -> l.startsWith("WARN")).toList();
	}

	/** Runs a load or job; it must end without errors. */
	public ExecutionState run(String component) throws Exception {
		return run(component, Map.of());
	}

	/** As {@link #run(String)}, with values for the project's variables. */
	public ExecutionState run(String component, Map<String, String> variables) throws Exception {
		return succeeded(component, execute(component, false, variables));
	}

	/** Runs a component that must fail; the reason. */
	public String fails(String component) throws Exception {
		ExecutionState state;
		try {
			state = execute(component, !component.startsWith("loads.") && !component.startsWith("jobs."), Map.of());
		} catch (ExecutionException e) {
			return e.getMessage(); // refused before it started, e.g. by the XSD
		}
		assertEquals(Codes.statusFailed, state.getStatus(), () -> component + ": " + describe(state));
		return state.getFirstErrorMessage();
	}

	private ExecutionState succeeded(String component, ExecutionState state) {
		if (state.isFailed() || state.getErrors() > 0 || !(Codes.statusOK.equals(state.getStatus()) || Codes.statusWarnings.equals(state.getStatus()))) {
			fail(component + ": " + describe(state));
		}
		return state;
	}

	private static String describe(ExecutionState state) {
		return state.getStatus() + ", " + state.getErrors() + " errors, " + state.getWarnings() + " warnings\n" + String.join("\n", ExecutionLog.of(state.getId()));
	}

	private ExecutionState execute(String component, boolean data, Map<String, String> variables) throws Exception {
		Properties properties = new Properties();
		properties.putAll(variables);
		Executor executor = Executor.getInstance();
		Locator locator = Locator.parse(name + "." + component);
		Execution execution = data ? executor.createData(locator, properties, null, null, "test") : executor.createExecution(locator, properties, null, "test");
		executor.addExecution(execution);
		return executor.runExecution(execution.getKey()).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
	}
}
