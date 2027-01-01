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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.proclos.etl.core.component.ComponentDescriptor;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.config.ConfigValidator;

/**
 * The outline of a component type's XML (read_reference, component_types): built from the schema, each option with its
 * meaning from the reference. Checks that the reference's option paths name options the schema has, and how many of the
 * schema's options the reference explains.
 */
class SchemaOutlineTest {

	private static final List<String> PAGES = List.of("connections", "extracts", "transforms", "functions", "loads", "jobs");

	@Test
	void optionCellsGiveTheirPaths() {
		assertEquals(List.of(List.of("sources", "source", "@nameref"), List.of("sources", "source", "@format")),
				OptionMeanings.keys("`sources/source/@nameref`, `@format`"));
		assertEquals(List.of(List.of("normalizer", "xmlelement"), List.of("xmlcontent"), List.of("etlelement")),
				OptionMeanings.keys("`normalizer/xmlelement`, `xmlcontent`, `etlelement`"));
		assertEquals(List.of(List.of("level", "attributes", "attribute", "@name"), List.of("level", "attributes", "attribute", "input")),
				OptionMeanings.keys("`level/attributes/attribute/@name` with `input`"));
		assertEquals(List.of(List.of("filters", "filter", "@name"), List.of("filters", "filter", "condition", "@operator"),
				List.of("filters", "filter", "condition", "@value")), OptionMeanings.keys("`filters/filter/@name` with `condition/@operator`, `@value`"));
		assertEquals(List.of(List.of("havingFilters", "filter"), List.of("havingFilters", "filter", "@aggregate"), List.of("havingFilterslogic")),
				OptionMeanings.keys("`havingFilters/filter` with `@aggregate`, `filterslogic` as `havingFilterslogic`"));
		assertEquals(List.of(List.of("location"), List.of("database")), OptionMeanings.keys("`location`, `database`"));
		assertEquals(List.of(List.of("join", "left", "key"), List.of("join", "right", "key"), List.of("join", "left", "key", "@nameref"),
				List.of("join", "right", "key", "@nameref"), List.of("join", "left", "key", "@constant"), List.of("join", "right", "key", "@constant")), OptionMeanings.keys("`join/left/key`, `join/right/key` with `@nameref` or `@constant`"));
	}

	@Test
	void theOptionsOfASectionGoToTheirPlacesInTheOutline() {
		OptionMeanings m = new OptionMeanings().add("""
				| Option | Type | Required | Default | Meaning |
				|---|---|---|---|---|
				| `target/levels/level/input` | column or constant | yes | | one `level` per hierarchy level |
				| `level/weight` | column or constant | no | `1` | the weight |
				""", 0).add("""
				| Option | Values | Meaning |
				|---|---|---|
				| `weight` | | something else, less specific |
				""", 1);
		assertEquals("one `level` per hierarchy level", m.find(List.of("target", "levels", "level", "input")).text());
		assertEquals("the weight", m.find(List.of("target", "levels", "level", "weight")).text());
		assertEquals("`1`", m.find(List.of("target", "levels", "level", "weight")).defaultValue());
	}

	@Test
	void everyDocumentedOptionIsInItsSchemaAndMostOptionsAreExplained() throws Exception {
		Map<String, EtlReference.TypeDoc> docs = new LinkedHashMap<>();
		String common = raw("common");
		for (String page : PAGES) {
			docs.putAll(EtlReference.typeDocs(page, raw(page)));
		}
		List<String> unknown = new ArrayList<>();
		int lines = 0;
		int explained = 0;
		StringBuilder report = new StringBuilder();
		for (Map.Entry<String, EtlReference.TypeDoc> d : docs.entrySet()) {
			String scope = d.getKey().substring(0, d.getKey().indexOf('/'));
			String type = d.getKey().substring(d.getKey().indexOf('/') + 1);
			if (scope.equals("projects") || scope.equals("scriptapis")) {
				continue;
			}
			ComponentDescriptor cd = ComponentFactory.getInstance().getComponentDescriptor(type, scope);
			if (cd == null) {
				continue; // a type of another build (the private part)
			}
			List<SchemaOutline.Line> outline = SchemaOutline.lines(ConfigValidator.getInstance().getSchemaDocument(Class.forName(cd.getClassName()), false));
			OptionMeanings own = new OptionMeanings().add(d.getValue().section(), 0);
			OptionMeanings all = new OptionMeanings().add(d.getValue().section(), 0).add(d.getValue().intro(), 1).add(common, 2);
			// every option path of the type's own section names something of its schema
			for (List<String> key : sectionKeys(d.getValue().section())) {
				// or below an element written as "content as" another one
				if (outline.stream().noneMatch(l -> endsWith(l.path(), key) || (l.sameAs() != null && !l.path().isEmpty()
						&& l.path().get(l.path().size() - 1).equals(key.get(0))))) {
					unknown.add(d.getKey() + ": " + String.join("/", key));
				}
			}
			int typeLines = 0;
			int typeExplained = 0;
			List<String> missing = new ArrayList<>();
			for (int i = 0; i < outline.size(); i++) {
				SchemaOutline.Line l = outline.get(i);
				boolean container = i + 1 < outline.size() && outline.get(i + 1).depth() > l.depth() && l.type() == null;
				if (l.path().isEmpty() || l.hidden() || container || l.sameAs() != null || l.path().get(l.path().size() - 1).matches("@?(name|type|comment)")) {
					continue; // a container is explained by its children
				}
				typeLines++;
				if (all.find(l.path()) != null) {
					typeExplained++;
				} else {
					missing.add(String.join("/", l.path()));
				}
			}
			lines += typeLines;
			explained += typeExplained;
			report.append(d.getKey()).append(' ').append(typeExplained).append('/').append(typeLines).append(missing.isEmpty() ? "" : " missing " + missing)
					.append('\n');
			own.isEmpty();
		}
		System.out.println(report);
		System.out.println("explained " + explained + " of " + lines);
		assertTrue(unknown.isEmpty(), "options of the reference that the schema doesn't have:\n" + String.join("\n", unknown));
		assertTrue(explained * 100 >= lines * 95, "the reference explains only " + explained + " of " + lines + " options:\n" + report);
	}

	private static List<List<String>> sectionKeys(String section) {
		List<List<String>> keys = new ArrayList<>();
		String[] lines = section.split("\\R");
		for (int i = 0; i + 1 < lines.length; i++) {
			if (lines[i].trim().matches("\\|\\s*Option\\s*\\|.*") && lines[i + 1].trim().startsWith("|---")) {
				for (i = i + 2; i < lines.length && lines[i].trim().startsWith("|"); i++) {
					String first = lines[i].trim().substring(1);
					first = first.substring(0, first.indexOf('|') >= 0 ? first.indexOf('|') : first.length());
					keys.addAll(OptionMeanings.keys(first));
				}
			}
		}
		return keys;
	}

	private static boolean endsWith(List<String> path, List<String> key) {
		if (key.size() > path.size()) {
			return false;
		}
		int offset = path.size() - key.size();
		for (int i = 0; i < key.size(); i++) {
			String k = key.get(i);
			if (!(k.startsWith("<") && k.endsWith(">")) && !k.equals(path.get(offset + i))) {
				return false;
			}
		}
		return true;
	}

	private static String raw(String page) throws Exception {
		try (InputStream in = SchemaOutlineTest.class.getClassLoader().getResourceAsStream(EtlReference.DIR + page + ".md")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
