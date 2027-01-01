package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Facelet paths in the pages are absolute ("/KJUB/view/…"). MyFaces checks that a relative include stays below the
 * application base, the first resource root; dev mode with the private part (src/ticketing, its own resource root)
 * has two roots, and a relative include crossing them fails with "Path escapes application base" (2026-11-26). Absolute
 * paths are resolved over all roots. Checked: the src/template of ui:include, ui:decorate and ui:composition, and
 * every quoted path ending in .xhtml in them and in ui:param (also inside EL).
 */
class FaceletPathsTest {

	private static final Pattern TAG = Pattern.compile("<ui:(?:include|decorate|composition|param)\\b[^>]*>", Pattern.DOTALL);
	private static final Pattern PATH = Pattern.compile("(?:\"|')([^\"'#{}]*\\.xhtml)(?:\"|')");

	@Test
	void faceletPathsAreAbsolute() throws IOException {
		List<String> relative = new ArrayList<>();
		for (String root : List.of("src/main/resources/META-INF/resources", "src/ticketing/resources/META-INF/resources")) {
			Path dir = Path.of(root);
			if (!Files.isDirectory(dir)) {
				continue;
			}
			try (Stream<Path> files = Files.walk(dir)) {
				for (Path f : files.filter(p -> p.toString().endsWith(".xhtml")).toList()) {
					Matcher tag = TAG.matcher(Files.readString(f));
					while (tag.find()) {
						Matcher path = PATH.matcher(tag.group());
						while (path.find()) {
							String value = path.group(1);
							if (!value.startsWith("/") && !value.contains("#{")) {
								relative.add(f + ": " + value);
							}
						}
					}
				}
			}
		}
		assertTrue(relative.isEmpty(), "relative facelet paths (write them from the web root): " + relative);
	}
}
