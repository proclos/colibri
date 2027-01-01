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

package com.proclos.colibriweb.rest.etl;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.proclos.colibriweb.rest.etl.dto.EtlPayloads;

/**
 * The analysis of an execution's log for the ETL MCP server (plan ai-mcp-integration §6.5): messages grouped by pattern
 * (quoted values, numbers and ids replaced, so 1,284 "Element 'x' not found" become one group), per component the
 * counts by level beside its runtime and rows, the messages before each kind of error, and what is new against a
 * baseline run. Kept free of database calls: the caller reads the messages.
 */
public final class LogAnalysis {

	/** A log message. */
	public record Message(long id, Instant time, String level, String locator, String text) {
	}

	/** What a component did (from the execution's details). */
	record Step(String locator, Double runtimeMs, Long inputRows, Long outputRows) {
	}

	/** A group of messages with the same pattern. */
	static final class Group {
		final String level;
		final String pattern;
		long count;
		Instant first;
		Instant last;
		final Set<String> components = new LinkedHashSet<>();
		final List<Message> examples = new ArrayList<>();

		Group(String level, String pattern) {
			this.level = level;
			this.pattern = pattern;
		}

		String key() {
			return level + " " + pattern;
		}
	}

	private static final Pattern QUOTED = Pattern.compile("'[^']*'|\"[^\"]*\"|«[^»]*»");
	private static final Pattern IDS = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F-]{27,}\\b|\\b[0-9a-fA-F]{16,}\\b");
	private static final Pattern NUMBERS = Pattern.compile("[-+]?\\d+([.,:/-]\\d+)*");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.of("UTC"));
	private static final int MAX_GROUPS = 30;
	private static final int CONTEXT = 3;

	private LogAnalysis() {
	}

	/** The pattern of a message: quoted values, ids and numbers replaced, whitespace collapsed. */
	static String pattern(String text) {
		if (text == null) {
			return "";
		}
		String p = QUOTED.matcher(text).replaceAll("'…'");
		p = IDS.matcher(p).replaceAll("#");
		p = NUMBERS.matcher(p).replaceAll("#");
		p = p.replaceAll("\\s+", " ").trim();
		return p.length() > 200 ? p.substring(0, 200) + "…" : p;
	}

	public static int rank(String level) {
		return switch (level == null ? "" : level.toUpperCase(Locale.ROOT)) {
		case "FATAL" -> 0;
		case "ERROR" -> 1;
		case "WARN" -> 2;
		case "INFO" -> 3;
		case "DEBUG" -> 4;
		default -> 5;
		};
	}

	/** The groups of the messages at {@code level} and above, by key. */
	static Map<String, Group> groups(List<Message> messages, String level) {
		int max = rank(level);
		Map<String, Group> groups = new LinkedHashMap<>();
		for (Message m : messages) {
			if (rank(m.level()) > max) {
				continue;
			}
			String lvl = m.level() == null ? "?" : m.level().toUpperCase(Locale.ROOT);
			Group g = groups.computeIfAbsent(lvl + " " + pattern(m.text()), k -> new Group(lvl, pattern(m.text())));
			g.count++;
			g.first = g.first == null ? m.time() : g.first;
			g.last = m.time();
			if (m.locator() != null && g.components.size() < 4) {
				g.components.add(m.locator());
			}
			if (g.examples.size() < 2) {
				g.examples.add(m);
			}
		}
		return groups;
	}

	/**
	 * The report. {@code level}: the groups' lowest level (WARN by default); {@code baseline}: the groups of the run
	 * compared with (null: none), {@code baselineText} what that run is.
	 */
	static String report(List<Message> messages, boolean complete, List<Step> steps, String level, Map<String, Group> baseline, String baselineText) {
		StringBuilder out = new StringBuilder();
		Map<String, Long> byLevel = new LinkedHashMap<>();
		for (String l : List.of("ERROR", "WARN", "INFO", "DEBUG")) {
			byLevel.put(l, 0L);
		}
		for (Message m : messages) {
			byLevel.merge(m.level() == null ? "?" : m.level().toUpperCase(Locale.ROOT), 1L, Long::sum);
		}
		out.append(messages.size()).append(" messages").append(complete ? "" : " (the first ones only: the log is longer)").append(": ");
		out.append(String.join(", ", byLevel.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList())).append(".\n\n");

		// per component
		Map<String, long[]> perComponent = new HashMap<>();
		for (Message m : messages) {
			long[] c = perComponent.computeIfAbsent(m.locator() == null ? "" : m.locator(), k -> new long[3]);
			int r = rank(m.level());
			if (r <= 1) {
				c[0]++;
			} else if (r == 2) {
				c[1]++;
			} else if (r == 3) {
				c[2]++;
			}
		}
		if (!steps.isEmpty()) {
			out.append("## Steps (slowest first)\n\nstep | runtime | rows in → out | errors | warnings | infos\n");
			steps.stream().sorted(Comparator.comparing((Step s) -> s.runtimeMs() == null ? 0 : s.runtimeMs()).reversed()).limit(20).forEach(s -> {
				long[] c = perComponent.getOrDefault(s.locator(), new long[3]);
				out.append(s.locator()).append(" | ").append(duration(s.runtimeMs())).append(" | ").append(s.inputRows()).append(" → ").append(s.outputRows())
						.append(" | ").append(c[0]).append(" | ").append(c[1]).append(" | ").append(c[2]).append('\n');
			});
			if (steps.size() > 20) {
				out.append("… ").append(steps.size() - 20).append(" more steps\n");
			}
			out.append('\n');
		}

		// groups
		Map<String, Group> groups = groups(messages, level);
		List<Group> sorted = sorted(groups);
		out.append("## Messages by pattern (").append(level).append(" and above: ").append(groups.size()).append(" patterns; times UTC)\n\n");
		if (sorted.isEmpty()) {
			out.append("None.\n\n");
		}
		for (Group g : sorted.subList(0, Math.min(MAX_GROUPS, sorted.size()))) {
			out.append("- ").append(g.level).append(" ×").append(g.count).append(": ").append(g.pattern).append('\n');
			out.append("  ").append(time(g.first)).append(g.count > 1 ? "–" + time(g.last) : "").append(", in ")
					.append(String.join(", ", g.components)).append(g.components.size() >= 4 ? ", …" : "").append('\n');
			for (Message e : g.examples) {
				if (!pattern(e.text()).equals(oneLine(e.text()))) {
					out.append("  e.g. ").append(oneLine(e.text())).append('\n');
				}
			}
		}
		if (sorted.size() > MAX_GROUPS) {
			out.append("… ").append(sorted.size() - MAX_GROUPS).append(" more patterns (narrow with component or text)\n");
		}
		out.append('\n');

		// before each kind of error
		List<Group> errors = sorted.stream().filter(g -> rank(g.level) <= 1).limit(5).toList();
		if (!errors.isEmpty()) {
			out.append("## Before the errors (the first occurrence of each kind, with the messages of the same step before it)\n\n");
			for (Group g : errors) {
				Message first = g.examples.get(0);
				out.append("- ").append(oneLine(first.text())).append('\n');
				List<Message> before = new ArrayList<>();
				for (Message m : messages) {
					if (m.id() >= first.id()) {
						break;
					}
					if (java.util.Objects.equals(m.locator(), first.locator())) {
						before.add(m);
						if (before.size() > CONTEXT) {
							before.remove(0);
						}
					}
				}
				for (Message m : before) {
					out.append("  ").append(time(m.time())).append(' ').append(m.level()).append(' ').append(oneLine(m.text())).append('\n');
				}
			}
			out.append('\n');
		}

		// against the baseline
		if (baselineText != null) {
			out.append("## Against ").append(baselineText).append("\n\n");
			if (baseline != null) {
				List<Group> fresh = sorted.stream().filter(g -> !baseline.containsKey(g.key())).toList();
				List<String> changed = new ArrayList<>();
				for (Group g : sorted) {
					Group b = baseline.get(g.key());
					if (changed(g, b)) {
						changed.add(g.level + " " + g.pattern + ": " + b.count + " → " + g.count);
					}
				}
				List<Group> gone = baseline.values().stream().filter(b -> !groups.containsKey(b.key()))
						.sorted(Comparator.comparing((Group b) -> rank(b.level)).thenComparing(Comparator.comparing((Group b) -> b.count).reversed())).toList();
				if (fresh.isEmpty() && changed.isEmpty() && gone.isEmpty()) {
					out.append("The same patterns in about the same numbers.\n");
				}
				if (!fresh.isEmpty()) {
					out.append("New:\n");
					fresh.stream().limit(15).forEach(g -> out.append("- ").append(g.level).append(" ×").append(g.count).append(": ").append(g.pattern).append('\n'));
					if (fresh.size() > 15) {
						out.append("- … ").append(fresh.size() - 15).append(" more\n");
					}
				}
				if (!changed.isEmpty()) {
					out.append("Much more or fewer:\n");
					changed.stream().limit(15).forEach(c -> out.append("- ").append(c).append('\n'));
				}
				if (!gone.isEmpty()) {
					out.append("No longer there:\n");
					gone.stream().limit(10).forEach(g -> out.append("- ").append(g.level).append(" ×").append(g.count).append(": ").append(g.pattern).append('\n'));
				}
			}
			out.append('\n');
		}
		return out.toString();
	}

	public static String time(Instant t) {
		return t == null ? "?" : TIME.format(t);
	}

	public static String duration(Double ms) {
		if (ms == null) {
			return "?";
		}
		long s = Math.round(ms / 1000);
		if (s < 60) {
			return ms < 1000 ? Math.round(ms) + " ms" : s + " s";
		}
		return s / 3600 > 0 ? s / 3600 + " h " + (s % 3600) / 60 + " min" : s / 60 + " min " + s % 60 + " s";
	}

	static EtlPayloads.LogGroup dto(Group g) {
		EtlPayloads.LogGroup d = new EtlPayloads.LogGroup();
		d.level = g.level;
		d.pattern = g.pattern;
		d.count = g.count;
		d.first = g.first;
		d.last = g.last;
		d.components = List.copyOf(g.components);
		d.examples = g.examples.stream().map(Message::text).toList();
		return d;
	}

	/** Errors first, then the most frequent. */
	static List<Group> sorted(Map<String, Group> groups) {
		return groups.values().stream()
				.sorted(Comparator.comparing((Group g) -> rank(g.level)).thenComparing(Comparator.comparing((Group g) -> g.count).reversed())).toList();
	}

	/** Whether a pattern comes much more or less often than in the run compared with. */
	static boolean changed(Group g, Group b) {
		return b != null && (g.count >= 2 * b.count || 2 * g.count <= b.count) && Math.abs(g.count - b.count) >= 3;
	}

	private static String oneLine(String s) {
		String t = s == null ? "" : s.trim().replaceAll("\\s+", " ");
		return t.length() > 300 ? t.substring(0, 299) + "…" : t;
	}
}
