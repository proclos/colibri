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

package com.proclos.colibriweb.undo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.proclos.colibriweb.etl.documentation.DocumentationBuilder;
import com.proclos.colibriweb.etl.documentation.EtlSecrets;
import com.proclos.etl.core.util.NamingUtil;

/** What a change did to one object: the fields that differ, and for its XML (a component, a layout) the lines. Without secrets. */
@Schema(name = "ChangeComparison")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Comparison(@Schema(description = "The object, as in the list of changes") String object,
		@Schema(description = "created, changed or deleted") String action, List<Field> fields,
		@Schema(description = "The changed lines of its XML as a unified diff, - before, + after") String xmlDiff,
		@Schema(description = "Why there is no comparison") String note) {

	private static final int MAX_DIFF = 20000;
	private static final int MAX_VALUE = 500;
	/** More changed lines are counted, not compared: the time grows with their square (20,000 take 8 seconds). */
	private static final int MAX_CHANGED_LINES = 10000;
	private static final String XML = "xml_native";

	/** Column names a user would not recognize. */
	private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("label", "tags"), Map.entry("ismanual", "manual"), Map.entry("isservice", "service"),
			Map.entry("interval_id", "schedule"), Map.entry("zerosupmode", "zero suppression"), Map.entry("numberformat", "number format"),
			Map.entry("maxrows", "maximum rows"), Map.entry("breaklines", "break lines"), Map.entry("drillthroughenabled", "drillthrough"),
			Map.entry("appendrowsum", "row sum"), Map.entry("exporttemplateid", "export template"), Map.entry("producerpage", "portal page"),
			Map.entry("stakeholderfilter", "group resolver"), Map.entry("sortorder", "position"), Map.entry("charttype", "type"),
			Map.entry("chartviewtype", "widget type"), Map.entry("contactperson", "contact person"), Map.entry("contactonerror", "contact on error"),
			Map.entry("multicolumn", "one column per piece"), Map.entry("orderproperty", "sorted by"), Map.entry("levelopen", "open levels"),
			Map.entry("nodatatitle", "no-data title"), Map.entry("nodatatext", "no-data text"), Map.entry("bottomtitle", "bottom title"),
			Map.entry("bottomdescription", "bottom text"), Map.entry("group_id", "group"));

	/** Not worth a line: ids of the rows and of what they belong to. */
	private static final Set<String> TECHNICAL = Set.of("id", "dtype", "view_id", "element_id", "dimension_id", "project_id", "connection_id", "dashboard_id", XML);

	@Schema(name = "ChangedField")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Field(@Schema(description = "The part of the object, null for the object itself") String part, String field, String before, String after) {
	}

	/** @param groupName the name of a user group by its id */
	static Comparison of(ObjectChangeItem item, Rows before, Rows after, Function<Long, String> groupName) {
		List<Field> fields = new ArrayList<>();
		StringBuilder diff = new StringBuilder();
		for (ObjectType.Table table : item.getObjectType().tables) {
			Map<String, ObjectNode> a = Rows.comparable(before, table.name()), b = Rows.comparable(after, table.name());
			Set<String> keys = new LinkedHashSet<>(a.keySet());
			keys.addAll(b.keySet());
			for (String key : keys) {
				ObjectNode from = a.get(key), to = b.get(key);
				if (Objects.equals(from, to)) {
					continue;
				}
				if (table.join()) {
					JsonNode group = (from != null ? from : to).get("viewergroups_id");
					if (group != null) {
						String name = groupName.apply(group.asLong());
						fields.add(new Field(null, "seen by", from == null ? null : name, to == null ? null : name));
					}
					continue;
				}
				boolean own = table.name().equals(item.getObjectType().root) && key.equals(String.valueOf(item.getObjectId()));
				String part = own ? null : part(table.name(), from != null ? from : to);
				if (!own && (from == null || to == null)) {
					fields.add(new Field(part, from == null ? "added" : "removed", null, null));
					continue;
				}
				compare(item, part, from, to, fields, diff);
			}
		}
		return new Comparison(item.getLabel(), item.getAction().getWord(), fields, diff.isEmpty() ? null : diff.toString(), null);
	}

	private static String part(String table, ObjectNode row) {
		String name = row.path("name").asText("");
		return switch (table) {
		case "component" -> "View " + name;
		case "dynamicelement" -> "element " + name;
		case "elementaccess" -> "rule " + (row.path("sortorder").asInt() + 1);
		case "chartviewsetting" -> {
			String title = row.path("title").asText("");
			yield "widget" + (title.isBlank() ? row.path("label").asText("").isBlank() ? "" : " " + row.path("label").asText() : " " + title);
		}
		default -> table;
		};
	}

	private static void compare(ObjectChangeItem item, String part, ObjectNode from, ObjectNode to, List<Field> fields, StringBuilder diff) {
		Set<String> names = new LinkedHashSet<>();
		if (from != null) {
			from.fieldNames().forEachRemaining(names::add);
		}
		if (to != null) {
			to.fieldNames().forEachRemaining(names::add);
		}
		boolean secret = item.getObjectType() == ObjectType.VARIABLE && isSecret(item.getName());
		for (String name : names) {
			String a = text(from, name), b = text(to, name);
			if (Objects.equals(a, b)) {
				continue;
			}
			if (name.equals(XML)) {
				if (part != null) {
					diff.append("# ").append(part).append('\n');
				}
				diff.append(unifiedDiff(hide(a), hide(b), MAX_DIFF));
			} else if (!TECHNICAL.contains(name)) {
				boolean hidden = secret && name.equals("value");
				fields.add(new Field(part, NAMES.getOrDefault(name, name), hidden ? hiddenIf(a) : cut(a), hidden ? hiddenIf(b) : cut(b)));
			}
		}
	}

	static boolean isSecret(String variable) {
		return variable != null && (variable.startsWith(NamingUtil.hiddenInternalPrefix()) || DocumentationBuilder.isSecretName(variable));
	}

	private static String hiddenIf(String value) {
		return value == null || value.isEmpty() ? value : EtlSecrets.HIDDEN;
	}

	private static String hide(String xml) {
		return xml == null ? "" : EtlSecrets.hide(xml);
	}

	private static String text(ObjectNode row, String column) {
		JsonNode v = row == null ? null : row.get(column);
		return v == null || v.isNull() ? null : v.asText();
	}

	private static String cut(String s) {
		return s != null && s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) + "…" : s;
	}

	/** The comparison as text (Markdown) for an answer; "" when there is nothing to show. */
	String report() {
		StringBuilder out = new StringBuilder();
		Map<String, List<Field>> parts = new LinkedHashMap<>();
		fields.forEach(f -> parts.computeIfAbsent(f.part() == null ? "" : f.part(), k -> new ArrayList<>()).add(f));
		parts.forEach((part, list) -> list.forEach(f -> {
			out.append("- ").append(part).append(part.isEmpty() ? "" : ": ").append(f.field());
			if (f.before() != null || f.after() != null) {
				out.append(": ").append(quoted(f.before())).append(" → ").append(quoted(f.after()));
			}
			out.append('\n');
		}));
		if (xmlDiff != null) {
			out.append("```diff\n").append(xmlDiff).append("```\n");
		}
		return out.toString();
	}

	private static String quoted(String s) {
		return s == null || s.isBlank() ? "(none)" : "\"" + s + "\"";
	}

	/** The lines that differ between two texts, as a unified diff with two lines of context; cut at {@code max} characters. */
	static String unifiedDiff(String from, String to, int max) {
		List<String> a = List.of(from.split("\\r?\\n"));
		List<String> b = List.of(to.split("\\r?\\n"));
		long removed = extra(a, b), added = extra(b, a);
		if (removed + added > MAX_CHANGED_LINES) {
			return "(too many changes to show: " + removed + " lines removed, " + added + " added)\n";
		}
		List<String> lines = UnifiedDiffUtils.generateUnifiedDiff("before", "after", a, DiffUtils.diff(a, b), 2);
		StringBuilder out = new StringBuilder();
		for (String line : lines.size() > 2 ? lines.subList(2, lines.size()) : List.<String>of()) {
			if (out.length() + line.length() > max) {
				out.append("… (").append(lines.size()).append(" lines in all, cut)\n");
				break;
			}
			out.append(line).append('\n');
		}
		return out.length() == 0 ? "(no difference)\n" : out.toString();
	}

	/** How many lines of {@code a} are not in {@code b}, each as often as it occurs. */
	private static long extra(List<String> a, List<String> b) {
		Map<String, Integer> left = new HashMap<>();
		b.forEach(line -> left.merge(line, 1, Integer::sum));
		return a.stream().filter(line -> left.merge(line, -1, Integer::sum) < 0).count();
	}
}
