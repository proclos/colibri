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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the options of a component type mean, from the option tables of the ETL component reference (a table whose first
 * column is "Option"): each row's option paths (`target/levels/level/input`, `cube/@name`) with its meaning and default.
 * A schema path is matched by the longest option path it ends with; a type's own section wins over its group's
 * introduction, which wins over the shared tables of common.md. The option cells are written as in the reference: paths,
 * siblings relative to the path before them (`sources/source/@nameref`, `@format`; `normalizer/xmlelement`, `xmlcontent`),
 * children after "with" (`level/attributes/attribute/@name` with `input`), `<level>` for any element.
 */
final class OptionMeanings {

	record Meaning(String text, String defaultValue) {
	}

	private record Entry(List<String> key, Meaning meaning, int priority) {
	}

	private static final Pattern TOKEN = Pattern.compile("`([^`]+)`");
	private static final Pattern NAME = Pattern.compile("[@<]?[A-Za-z_:][\\w:.>-]*(/[@<]?[A-Za-z_:][\\w:.>-]*)*");

	/** The priority from which tables are shared by all components (common.md). */
	static final int SHARED = 2;

	private final List<Entry> entries = new ArrayList<>();

	/** Adds the option tables of a markdown text; lower priorities win when two paths match equally long. */
	OptionMeanings add(String markdown, int priority) {
		if (markdown == null) {
			return this;
		}
		String[] lines = markdown.split("\\R");
		for (int i = 0; i < lines.length; i++) {
			List<String> header = cells(lines[i]);
			if (header.isEmpty() || !header.get(0).equalsIgnoreCase("Option") || i + 1 >= lines.length || !lines[i + 1].trim().startsWith("|---")) {
				continue;
			}
			int meaning = header.indexOf("Meaning");
			int dflt = header.indexOf("Default");
			for (i = i + 2; i < lines.length && lines[i].trim().startsWith("|"); i++) {
				List<String> row = cells(lines[i]);
				if (row.isEmpty() || meaning < 0 || meaning >= row.size()) {
					continue;
				}
				Meaning m = new Meaning(clean(row.get(meaning)), dflt >= 0 && dflt < row.size() ? clean(row.get(dflt)) : null);
				for (List<String> key : keys(row.get(0))) {
					entries.add(new Entry(key, m, priority));
				}
			}
		}
		return this;
	}

	/** The meaning of the option at this path below the component's root element, or null. */
	Meaning find(List<String> path) {
		Entry best = null;
		for (Entry e : entries) {
			if (e.meaning().text().isEmpty() || !endsWith(path, e.key())) {
				continue;
			}
			if (e.priority() >= SHARED && e.key().size() == 1 && e.key().get(0).startsWith("@") && path.size() > 1) {
				continue; // "@name" of the shared tables is the component's own, not a nested element's
			}
			if (path.size() == 1 && (path.get(0).equals("@name") || path.get(0).equals("@type")) && e.priority() < SHARED) {
				continue; // the component's own name and type: only the shared table's meaning
			}
			if (best == null || e.key().size() > best.key().size() || (e.key().size() == best.key().size() && e.priority() < best.priority())) {
				best = e;
			}
		}
		return best != null ? best.meaning() : null;
	}

	boolean isEmpty() {
		return entries.isEmpty();
	}

	/** The option paths of a table's first cell. */
	static List<List<String>> keys(String cell) {
		List<List<String>> result = new ArrayList<>();
		Matcher m = TOKEN.matcher(cell);
		List<String> previous = null;
		List<List<String>> withParents = null;
		int last = 0;
		while (m.find()) {
			String between = cell.substring(last, m.start());
			last = m.end();
			String token = m.group(1).trim();
			if (!NAME.matcher(token).matches()) {
				continue;
			}
			List<String> segments = Arrays.asList(token.split("/"));
			if (between.matches("(?s).*\\bas\\b.*") && !result.isEmpty()) {
				// "`filterslogic` as `havingFilterslogic`": the option is the second one
				result.remove(result.size() - 1);
				result.add(segments);
				previous = segments;
				continue;
			}
			List<String> key;
			if (previous == null) {
				key = segments;
			} else if (between.matches("(?s).*\\bwith\\b.*") || (withParents != null && between.matches("(?s).*\\bor\\b.*"))) {
				// children of every option before "with" (`join/left/key`, `join/right/key` with `@nameref` or `@constant`)
				if (withParents == null) {
					withParents = new ArrayList<>(result);
				}
				for (List<String> parent : withParents) {
					if (parent != withParents.get(withParents.size() - 1)) {
						result.add(concat(element(parent), segments));
					}
				}
				key = concat(element(withParents.get(withParents.size() - 1)), segments);
			} else if (token.startsWith("@")) {
				key = concat(element(previous), segments); // another attribute of the same element
			} else {
				key = segments; // a path or name of its own, matched by its end
			}
			result.add(key);
			previous = key;
		}
		return result;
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

	/** The element a path names: without a trailing attribute. */
	private static List<String> element(List<String> path) {
		return !path.isEmpty() && path.get(path.size() - 1).startsWith("@") ? path.subList(0, path.size() - 1) : path;
	}

	private static List<String> concat(List<String> a, List<String> b) {
		List<String> r = new ArrayList<>(a);
		r.addAll(b);
		return List.copyOf(r);
	}

	private static List<String> cells(String line) {
		String t = line.trim();
		if (!t.startsWith("|")) {
			return List.of();
		}
		t = t.substring(1, t.endsWith("|") ? t.length() - 1 : t.length());
		List<String> out = new ArrayList<>();
		for (String c : t.split("(?<!\\\\)\\|", -1)) {
			out.add(c.trim());
		}
		return out;
	}

	/** A cell's text without links' targets and markup that means nothing outside the page. */
	private static String clean(String cell) {
		return cell.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1").replace("<br>", "; ").trim();
	}
}
