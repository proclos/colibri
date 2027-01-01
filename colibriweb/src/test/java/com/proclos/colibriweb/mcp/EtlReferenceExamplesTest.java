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

package com.proclos.colibriweb.mcp;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jdom2.Element;
import org.jdom2.filter.Filters;
import org.jdom2.input.SAXBuilder;
import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.config.ConfigValidator;

/**
 * Every component type of the ETL component reference (resource/doc/etl-components, as packaged for the MCP server) has an
 * XML example, and every example of a type is valid against that type's schema: a model (and a person) writes components
 * by these examples (read_reference), so a wrong one would be copied. A build without the private part has neither its
 * components nor its pages (src/ticketing/doc/etl-components): every type the public pages document must be registered there.
 */
class EtlReferenceExamplesTest {

	private static final List<String> PAGES = List.of("connections", "extracts", "transforms", "functions", "loads", "jobs");
	private static final Pattern MARKER = Pattern.compile("<!-- component: ([a-z]+)/([A-Za-z0-9_]+)(?: \\(([a-z]+)\\))? -->");
	private static final Pattern XML_BLOCK = Pattern.compile("(?s)```xml\\R(.*?)```");

	@Test
	void everyTypeHasAnExampleThatMatchesItsSchema() throws Exception {
		List<String> problems = new ArrayList<>();
		java.util.Set<String> seen = new java.util.HashSet<>();
		int checked = 0;
		List<String> pages = new ArrayList<>(PAGES);
		String extension = readIfPackaged(EtlReference.INDEX_EXTENSION); // a build with the private part adds its pages
		if (extension != null) {
			pages.addAll(KjubHelp.linkedPages(extension));
		}
		for (String page : pages) {
			String text = read(page);
			Matcher m = MARKER.matcher(text);
			List<int[]> starts = new ArrayList<>();
			List<String[]> types = new ArrayList<>();
			while (m.find()) {
				starts.add(new int[] { m.start() });
				types.add(new String[] { m.group(1), m.group(2), m.group(3) });
			}
			for (int i = 0; i < starts.size(); i++) {
				String scope = types.get(i)[0];
				String type = types.get(i)[1];
				if (scope.equals("projects") || scope.equals("scriptapis")) {
					continue; // no components of their own in a project's XML
				}
				if (!seen.add(scope + "/" + type)) {
					continue; // a second registration of a type, documented in the section of the first
				}
				// markers directly above each other share the section below the last of them
				int next = i + 1;
				while (next < starts.size() && text.substring(starts.get(next - 1)[0], starts.get(next)[0]).replaceAll(MARKER.pattern(), "").isBlank()) {
					next++;
				}
				String section = text.substring(starts.get(i)[0], next < starts.size() ? starts.get(next)[0] : text.length());
				ComponentDescriptor d = ComponentFactory.getInstance().getComponentDescriptor(type, scope);
				if (d == null) {
					problems.add(scope + "/" + type + ": not in the component registry");
					continue;
				}
				ComponentDescriptor fallback = ComponentFactory.getInstance().getComponentDescriptor(null, scope);
				boolean isDefault = fallback != null && fallback.getName().equals(d.getName());
				List<Element> examples = examples(section, singular(scope), type, isDefault, scope + "/" + type, problems);
				if (examples.isEmpty()) {
					problems.add(scope + "/" + type + ": no XML example");
				}
				for (Element e : examples) {
					try {
						ConfigValidator.getInstance().validateAgainstSchema(Class.forName(d.getClassName()), e.clone().detach());
						checked++;
					} catch (Exception ex) {
						problems.add(scope + "/" + type + ": example not valid: " + ex.getMessage());
					}
				}
			}
		}
		assertTrue(problems.isEmpty(), checked + " examples valid; problems:\n" + String.join("\n", problems));
	}

	/** The elements of the section's XML blocks that are components of this type (a function inside a transform, too). */
	private static List<Element> examples(String section, String element, String type, boolean isDefault, String what, List<String> problems) {
		List<Element> result = new ArrayList<>();
		Matcher b = XML_BLOCK.matcher(section);
		while (b.find()) {
			Element root;
			try {
				root = new SAXBuilder().build(new StringReader("<examples>" + b.group(1) + "</examples>")).getRootElement();
			} catch (Exception e) {
				problems.add(what + ": XML block not well-formed: " + e.getMessage());
				continue;
			}
			for (Element e : root.getDescendants(Filters.element(element))) {
				String t = e.getAttributeValue("type");
				if (type.equals(t) || (t == null && isDefault)) {
					result.add(e);
				}
			}
		}
		return result;
	}

	private static String singular(String scope) {
		return switch (scope) {
			case "connections" -> "connection";
			case "extracts" -> "extract";
			case "transforms" -> "transform";
			case "functions" -> "function";
			case "loads" -> "load";
			case "jobs" -> "job";
			default -> scope;
		};
	}

	private static String read(String page) throws IOException {
		try (InputStream in = EtlReferenceExamplesTest.class.getClassLoader().getResourceAsStream(EtlReference.DIR + page + ".md")) {
			if (in == null) {
				throw new IOException("reference page " + page + " not packaged");
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String readIfPackaged(String page) throws IOException {
		try (InputStream in = EtlReferenceExamplesTest.class.getClassLoader().getResourceAsStream(EtlReference.DIR + page + ".md")) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
