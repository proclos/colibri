package com.proclos.colibriweb.rest.etl;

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
 * Every endpoint of the ETL REST API names the permission its action needs (2026-12-03): the door (application.properties)
 * admits every ETL role but the guest's, a plain etluser too, so an endpoint without its own check would be open to all of
 * them. Until then the door was etladmin, and no endpoint checked a permission. Project access comes on top, through
 * EtlRestSupport.project. {@link #OPEN} names the endpoints open on purpose.
 */
class EtlApiChecksTest {

	private static final Pattern CHECK = Pattern.compile("support\\.requirePermission\\(");
	private static final Pattern ENDPOINT = Pattern.compile("@(GET|POST|PUT|PATCH|DELETE)\\b");
	private static final Pattern METHOD = Pattern.compile("public\\s+[\\w<>\\[\\], .?]+\\s+(\\w+)\\s*\\(");
	/** The liveness answer, public (no login) for monitoring. */
	private static final Set<String> OPEN = Set.of("EtlStatusResource.status");

	@Test
	void everyEndpointNamesItsPermission() throws Exception {
		List<String> unchecked = new ArrayList<>();
		int endpoints = 0;
		try (Stream<Path> files = Files.list(Path.of("src/main/java/com/proclos/colibriweb/rest/etl"))) {
			for (Path file : files.filter(f -> f.getFileName().toString().endsWith("Resource.java")).sorted().toList()) {
				String source = Files.readString(file);
				String cls = file.getFileName().toString().replace(".java", "");
				Matcher e = ENDPOINT.matcher(source);
				while (e.find()) {
					Matcher m = METHOD.matcher(source);
					if (!m.find(e.end())) {
						continue;
					}
					endpoints++;
					String name = cls + "." + m.group(1);
					if (!OPEN.contains(name) && !CHECK.matcher(body(source, source.indexOf('{', m.end()))).find()) {
						unchecked.add(name);
					}
				}
			}
		}
		System.out.println("ETL API endpoints checked: " + endpoints);
		assertEquals(List.of(), unchecked, "endpoints without a permission check of their own");
	}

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
