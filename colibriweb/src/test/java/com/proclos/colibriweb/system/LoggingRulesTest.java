package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Application code writes through the logger: {@code printStackTrace()} and {@code System.out/err} go to stdout only, never
 * reach an execution log and carry no time or level (error-handling-and-messages.md §3, rule 3; removed 2026-11-25 from the
 * ETL modules and all of colibriweb).
 */
class LoggingRulesTest {

	private static final List<Path> ETL_SOURCES = List.of(Path.of("../etlcore/src/main/java"), Path.of("../etlcomponents/src/main/java"),
			Path.of("src/main/java"));

	/** Deliberate: a fatal JVM error, where logging may no longer work; command-line mains for developers. */
	private static final Set<String> ALLOWED = Set.of("Execution.java:System.err", "GraphUtilNG.java:System.out", "GraphUtilNG.java:System.err",
			"UIComponentModel.java:System.out");

	private static final Pattern FORBIDDEN = Pattern.compile("\\.printStackTrace\\(\\)|System\\.(out|err)\\.print");

	@Test
	void applicationCodeWritesThroughTheLogger() throws IOException {
		List<String> found = new ArrayList<>();
		for (Path root : ETL_SOURCES) {
			assertTrue(Files.isDirectory(root), root + " missing");
			try (Stream<Path> files = Files.walk(root)) {
				for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
					List<String> lines = Files.readAllLines(file);
					for (int i = 0; i < lines.size(); i++) {
						String code = lines.get(i).replaceAll("//.*$", "").strip();
						if (code.startsWith("*") || code.startsWith("/*")) {
							continue; // comment block
						}
						var m = FORBIDDEN.matcher(code);
						if (m.find()) {
							String kind = m.group().startsWith(".") ? "printStackTrace" : "System." + m.group(1);
							if (!ALLOWED.contains(file.getFileName() + ":" + kind)) {
								found.add(file + ":" + (i + 1) + ": " + code);
							}
						}
					}
				}
			}
		}
		assertTrue(found.isEmpty(), "use the logger (with the exception) instead:\n" + String.join("\n", found));
	}
}
