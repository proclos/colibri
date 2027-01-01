package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class KjubHelpTest {

	@Test
	void helpPagesComeFromTheIndexLinks() {
		String index = "| [Home](navigation.md) | x |\n| [View](view.md#settings) | y |\n[again](view.md) [self](README.md) [site](https://x.org/a.md)";
		assertEquals(List.of("navigation", "view"), KjubHelp.linkedPages(index));
		assertEquals("View editor", KjubHelp.title("# View editor {#view}\n\ntext", "view"));
		assertEquals("view", KjubHelp.title("no heading", "view"));
	}
}
