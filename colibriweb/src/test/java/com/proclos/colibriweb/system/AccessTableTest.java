package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The stored table of every REST endpoint, MCP tool and page with its door and checks
 * ({@code src/test/resources/access-table.txt}) agrees with the sources ({@link AccessTable}). A difference is a question,
 * not a formality: may exactly the intended roles do this? Then write the table again with
 * {@code mvn test -pl colibriweb -Dtest='*AccessTableTest' -DargLine=-Daccess-table.write=true} and commit it with the change.
 */
public class AccessTableTest {

	private static final String HEADER = "# The path policies (DOOR), every REST endpoint (door | checks | method), MCP tool and page. Written by AccessTableTest, see there.";

	@Test
	void theStoredTableAgreesWithTheSources() throws Exception {
		check(Path.of("src/test/resources/access-table.txt"), AccessTable.rows(Path.of("src/main/java"), Path.of("src/main/resources/META-INF/resources"),
				List.of(Path.of("src/main/resources/application.properties"))), 250);
	}

	/** Compares, or writes the table with {@code -Daccess-table.write=true}. */
	public static void check(Path stored, List<String> rows, int atLeast) throws IOException {
		assertTrue(rows.size() >= atLeast, "only " + rows.size() + " rows found: does the scan still read the sources?");
		if (Boolean.getBoolean("access-table.write")) {
			List<String> lines = new ArrayList<>(List.of(HEADER));
			lines.addAll(rows);
			Files.createDirectories(stored.getParent());
			Files.write(stored, lines);
		}
		List<String> known = Files.readAllLines(stored).stream().filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
		List<String> added = rows.stream().filter(r -> !known.contains(r)).toList();
		List<String> gone = known.stream().filter(r -> !rows.contains(r)).toList();
		assertEquals("", String.join("\n", added), "new or changed: decide who may do this, then write the table again (see the class comment)");
		assertEquals("", String.join("\n", gone), "in the table, not in the sources any more");
	}
}
