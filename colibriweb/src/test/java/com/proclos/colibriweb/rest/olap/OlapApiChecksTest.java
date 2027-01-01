package com.proclos.colibriweb.rest.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Every endpoint of the OLAP REST API checks the caller itself (2026-12-03). The door (application.properties) admits every
 * KJUB role, a plain viewer too, so an endpoint that relied on the door alone would be open to all of them: until then the
 * door was the admin-like role olapadmin, and two endpoints (the reads monitor, the layout conversion state) had no check
 * of their own. A method passes when its body calls one of the checks below, directly or through a helper of its class that
 * does; {@link #OPEN} names the endpoints open to every caller on purpose.
 */
class OlapApiChecksTest {

	/** Calls that check permission or object access (OlapRestSupport, OlapAccess, and the resources' own checking helpers). */
	private static final Pattern CHECK = Pattern.compile("\\b(require\\w*|canRead|readable|isAdmin|access\\.\\w+|olapConnection|activeConnection)\\(");
	private static final Pattern ENDPOINT = Pattern.compile("@(GET|POST|PUT|PATCH|DELETE)\\b");
	private static final Pattern METHOD = Pattern.compile("public\\s+[\\w<>\\[\\], .?]+\\s+(\\w+)\\s*\\(");
	/**
	 * Open to every caller with a KJUB role on purpose: the caller's own status, and the cell formats (display formats every
	 * KJUB user sees in KJUB's format lists).
	 */
	private static final Set<String> OPEN = Set.of("OlapStatusResource.status", "CellFormatResource.list", "CellFormatResource.get");

	@Test
	void everyEndpointChecksTheCaller() throws Exception {
		List<String> unchecked = new ArrayList<>();
		int endpoints = 0;
		try (Stream<Path> files = Files.list(Path.of("src/main/java/com/proclos/colibriweb/rest/olap"))) {
			for (Path file : files.filter(f -> f.getFileName().toString().endsWith("Resource.java")).sorted().toList()) {
				String source = Files.readString(file);
				String cls = file.getFileName().toString().replace(".java", "");
				Matcher e = ENDPOINT.matcher(source);
				while (e.find()) {
					Matcher m = METHOD.matcher(source);
					if (!m.find(e.end())) {
						continue;
					}
					int open = source.indexOf('{', m.end());
					String body = body(source, open);
					endpoints++;
					String name = cls + "." + m.group(1);
					if (!OPEN.contains(name) && !CHECK.matcher(body).find()) {
						unchecked.add(name);
					}
				}
			}
		}
		System.out.println("OLAP API endpoints checked: " + endpoints);
		assertEquals(List.of(), unchecked, "endpoints without a permission or access check of their own");
	}

	/** The method body from its opening brace to the matching closing one. */
	private static String body(String source, int open) {
		int depth = 0;
		for (int i = open; i < source.length(); i++) {
			char c = source.charAt(i);
			if (c == '{') {
				depth++;
			} else if (c == '}' && --depth == 0) {
				return source.substring(open, i + 1);
			}
		}
		return source.substring(open);
	}
}
