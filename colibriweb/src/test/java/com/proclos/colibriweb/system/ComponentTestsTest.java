package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jdom2.Element;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

/**
 * Every registered ETL component type has a line in {@code src/test/resources/component-tests.txt}: the tests that run it, or
 * the reason why none does. A type without one broke unnoticed more than once. A test counts when its source names the type in
 * quotes (as a component's XML does) or its class, a script API when it is called.
 */
public class ComponentTestsTest {

	private static final Pattern LINE = Pattern.compile("(\\w+/\\w+) ([=-]) (\\S.*)");

	/** A registered type: the class behind it and, for a script API, the name scripts call it by. */
	private record Type(List<String> classes, String variable) {

		private boolean isIn(String source, String name) {
			if (variable != null) {
				return Pattern.compile("\\b" + variable + "\\.\\w+\\(").matcher(source).find();
			}
			String classNames = String.join("|", classes);
			return Pattern.compile("\"" + name + "\\\\?\"|\\b" + name + "\\(\"|\\b(" + classNames + ")\\b").matcher(source).find();
		}
	}

	@Test
	void everyTypeHasATestOrAReason() throws Exception {
		check(Path.of("src/test/resources/component-tests.txt"), Path.of("src/main/resources"), 120, Path.of("src/test/java"), Path.of("../etlcomponents/src/test/java"));
	}

	/** Compares a list with the registries below a resources folder and the tests in the source folders. */
	public static void check(Path list, Path resources, int atLeast, Path... sources) throws Exception {
		Map<String, Type> types = types(resources);
		assertTrue(types.size() >= atLeast, "only " + types.size() + " types found: does the test still read the registries?");
		Map<String, String> tests = tests(sources);
		List<String> problems = new ArrayList<>();
		List<String> listed = new ArrayList<>();
		for (String line : Files.readAllLines(list)) {
			if (line.isBlank() || line.startsWith("#")) {
				continue;
			}
			Matcher m = LINE.matcher(line);
			if (!m.matches()) {
				problems.add(line + ": neither \"type = tests\" nor \"type - reason\"");
				continue;
			}
			String type = m.group(1);
			if (listed.contains(type)) {
				problems.add(type + ": listed twice");
			}
			listed.add(type);
			if (!types.containsKey(type)) {
				problems.add(type + ": no such type is registered");
			} else if (m.group(2).equals("=")) {
				for (String test : m.group(3).split("\\s*,\\s*")) {
					String source = tests.get(test);
					if (source == null) {
						problems.add(type + ": there is no test class " + test);
					} else if (!types.get(type).isIn(source, type.substring(type.indexOf('/') + 1))) {
						problems.add(type + ": " + test + " doesn't use it");
					}
				}
			}
		}
		types.keySet().stream().filter(t -> !listed.contains(t)).forEach(t -> problems.add(t + ": write a test for it and name it in " + list.getFileName() + ", or the reason why there is none"));
		assertEquals("", String.join("\n", problems));
	}

	private static Map<String, Type> types(Path resources) throws Exception {
		Map<String, Type> types = new LinkedHashMap<>();
		List<Path> registries;
		try (Stream<Path> files = Files.walk(resources.resolve("META-INF/resources/WEB-INF/config"))) {
			registries = files.filter(f -> f.endsWith("component.xml")).sorted().toList();
		}
		for (Path registry : registries) {
			for (Element scope : new SAXBuilder().build(registry.toFile()).getRootElement().getChildren()) {
				for (Element component : scope.getChildren()) {
					String variable = component.getChildren().stream().filter(p -> "extensionPoint".equals(p.getAttributeValue("name"))).map(Element::getTextTrim).findFirst().orElse(null);
					String className = component.getAttributeValue("class");
					Type type = types.computeIfAbsent(scope.getName() + "/" + component.getAttributeValue("name"), k -> new Type(new ArrayList<>(), variable));
					type.classes().add(className.substring(className.lastIndexOf('.') + 1)); // a type can be registered again by another part
				}
			}
		}
		return types;
	}

	/** The sources of the test classes by name, and of the helper that all component tests use. */
	private static Map<String, String> tests(Path... folders) throws IOException {
		Map<String, String> tests = new LinkedHashMap<>();
		for (Path folder : folders) {
			List<Path> files;
			try (Stream<Path> all = Files.walk(folder)) {
				files = all.filter(f -> f.toString().endsWith("Test.java") || f.endsWith("TestProject.java")).toList();
			}
			for (Path file : files) {
				String source = Files.readString(file);
				if (file.endsWith("TestProject.java") || source.contains("@Test") || source.contains("@ParameterizedTest")) {
					tests.put(file.getFileName().toString().replace(".java", ""), source);
				}
			}
		}
		return tests;
	}
}
